package fr.roadly.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.location.LocationManager
import android.location.Location
import android.location.LocationListener
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.ConnectionResult
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.emitAll
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.roadly.core.data.di.ApplicationScope
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FusedLocationRepository internal constructor(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val prefs: UserPreferencesRepository,
    /** Outil de test : positions rejouées à la place du GPS tant qu'un rejeu est actif. */
    private val replay: LocationReplay,
    /** Client de localisation ; passé explicitement par les tests (TST-3), sinon celui des services Google Play. */
    private val fused: FusedLocationProviderClient?,
) : LocationRepository {
    @Inject constructor(
        @ApplicationContext ctx: Context,
        @ApplicationScope scope: CoroutineScope,
        prefs: UserPreferencesRepository,
        replay: LocationReplay,
    ) : this(ctx, scope, prefs, replay,
        if (GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS)
            LocationServices.getFusedLocationProviderClient(ctx) else null,
    )

    private val mode = MutableStateFlow(LocationMode.OFF)
    private val guidance = MutableStateFlow(false)
    private val car = MutableStateFlow(false)
    // Doit être déclaré AVANT _permission : les initialiseurs s'exécutent dans l'ordre de déclaration.
    private var _permissionInitialized = false
    private val _permission = MutableStateFlow(readPermission())
    override val permissionState: StateFlow<LocationPermissionState> = _permission

    init {
        // Le refus définitif survit à la mort du processus : on le restaure tant que la permission n'est pas accordée.
        scope.launch {
            prefs.locationDeniedForever.collect { denied ->
                if (denied && _permission.value != LocationPermissionState.GRANTED) _permission.value = LocationPermissionState.DENIED_FOREVER
            }
        }
    }

    @Volatile override var lastKnown: LocationFix? = null
        private set

    override val fixes: Flow<LocationFix> = combine(mode, guidance, car, _permission, replay.active) { m, g, c, p, replaying -> if (replaying) null else effectiveMode(m, g, p, c) }
        .flatMapLatest { m -> if (m == null) replay.fixes else if (m == LocationMode.OFF) emptyFlow() else updates(m).filter { fix ->
            // Le cache Fused peut arriver après le premier point direct, y compris au retour USB.
            val stamp = fix.elapsedRealtimeMs
            stamp == null || (!guidance.value && !car.value) || freshLocation(stamp, android.os.SystemClock.elapsedRealtime(), lastKnown?.elapsedRealtimeMs)
        } }
        .onEach { lastKnown = it }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 1)

    private fun updates(m: LocationMode): Flow<LocationFix> {
        val client = fused ?: return platformUpdates(m)
        return googleUpdates(m, client).catch { failure ->
            if (failure !is Exception) throw failure
            if (failure is SecurityException) refreshPermission()
            else emitAll(platformUpdates(m))
        }
    }

    /** Android sans Play Services ou échec d’inscription. Même durée de vie et cadence que le flux principal. */
    @SuppressLint("MissingPermission")
    private fun platformUpdates(m: LocationMode): Flow<LocationFix> = callbackFlow {
        val manager = ctx.getSystemService(LocationManager::class.java) ?: run { close(); return@callbackFlow }
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = if (fine && LocationManager.GPS_PROVIDER in manager.allProviders)
            LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { trySend(location.toFix()) }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            @Deprecated("API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
        }
        try {
            manager.requestLocationUpdates(provider, m.intervalMs, 0f, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            refreshPermission()
            close()
            return@callbackFlow
        } catch (_: IllegalArgumentException) {
            close()
            return@callbackFlow
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    @SuppressLint("MissingPermission")
    private fun googleUpdates(m: LocationMode, fused: FusedLocationProviderClient): Flow<LocationFix> = callbackFlow {
        fused.lastLocation.addOnSuccessListener { loc -> if (loc != null) trySend(loc.toFix()) }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, m.intervalMs)
            .setMinUpdateIntervalMillis(m.intervalMs / 2)
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) { result.lastLocation?.let { trySend(it.toFix()) } }
        }
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper()).addOnFailureListener { close(it) }
        awaitClose { fused.removeLocationUpdates(callback) }
    }

    override fun setMode(mode: LocationMode) { this.mode.value = mode }

    override fun setGuidanceActive(active: Boolean) { guidance.value = active }

    override fun setCarDisplayActive(active: Boolean) { car.value = active }

    override fun refreshPermission() {
        val fresh = readPermission()
        if (fresh == LocationPermissionState.GRANTED) scope.launch { prefs.setLocationDeniedForever(false) }
        _permission.value = nextPermissionState(_permission.value, fresh)
    }

    override fun markDeniedForever() {
        _permission.value = LocationPermissionState.DENIED_FOREVER
        scope.launch { prefs.setLocationDeniedForever(true) }
    }

    private fun readPermission(): LocationPermissionState {
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return when {
            fine || coarse -> LocationPermissionState.GRANTED
            _permissionInitialized -> LocationPermissionState.DENIED
            else -> LocationPermissionState.UNKNOWN
        }.also { _permissionInitialized = true }
    }

    private fun android.location.Location.toFix() = LocationFix(
        point = GeoPoint(latitude, longitude),
        bearingDeg = if (hasBearing()) bearing else null,
        speedMps = if (hasSpeed()) speed else null,
        accuracyM = if (hasAccuracy()) accuracy else 50f,
        timestampMs = time,
        // NAV-2 : instant monotone du fix, seule base comparable à `SystemClock.elapsedRealtime()` (0 = non renseigné par la source).
        elapsedRealtimeMs = (elapsedRealtimeNanos / 1_000_000L).takeIf { it > 0L },
        // Ordinateur de bord : altitude au-dessus du niveau de la mer si le téléphone la calcule (Android 14+), sinon WGS 84.
        altitudeM = altitudeAndAccuracy().first,
        verticalAccuracyM = altitudeAndAccuracy().second,
        speedAccuracyMps = if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond else null,
    )

    private fun android.location.Location.altitudeAndAccuracy(): Pair<Double?, Float?> {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasMslAltitude()) {
            return mslAltitudeMeters to (if (hasMslAltitudeAccuracy()) mslAltitudeAccuracyMeters else null)
        }
        return (if (hasAltitude()) altitude else null) to (if (hasVerticalAccuracy()) verticalAccuracyMeters else null)
    }
}

/** Mode réellement demandé au GPS : rien sans permission ; le guidage l'emporte sur l'écran ; la carte Android Auto garde au moins MAP. */
internal fun effectiveMode(
    requested: LocationMode,
    guidanceActive: Boolean,
    permission: LocationPermissionState,
    carDisplayActive: Boolean = false,
): LocationMode = when {
    permission != LocationPermissionState.GRANTED -> LocationMode.OFF
    guidanceActive -> LocationMode.GUIDANCE
    carDisplayActive && requested == LocationMode.OFF -> LocationMode.MAP
    else -> requested
}

/** DENIED_FOREVER ne se dégrade jamais, sauf vers GRANTED (l'utilisateur a accordé la permission dans les réglages). */
internal fun nextPermissionState(current: LocationPermissionState, fresh: LocationPermissionState): LocationPermissionState = when {
    fresh == LocationPermissionState.GRANTED -> fresh
    current == LocationPermissionState.DENIED_FOREVER -> current
    else -> fresh
}

internal fun freshLocation(stamp: Long, now: Long, previous: Long?): Boolean =
    stamp > 0 && stamp <= now && now - stamp <= 15_000 && (previous == null || stamp > previous || previous > now)
