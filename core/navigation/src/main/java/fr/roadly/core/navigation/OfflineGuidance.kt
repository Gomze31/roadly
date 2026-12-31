package fr.roadly.core.navigation

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.roadly.core.data.repository.LastGuidance
import fr.roadly.core.model.*
import fr.roadly.core.routing.RouteOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
internal data class SavedDrive(val route: Route, val prefs: RoutePreferences, val vehicle: VehicleProfile?, val stamp: Long, val requestedEnd: GeoPoint? = null)

/** Une seule course privée, exclue des sauvegardes Android. */
@Singleton
class OfflineGuidance @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("active-roadly.json"))
    private val mutex = Mutex()

    internal suspend fun save(drive: SavedDrive?) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (drive == null) file.delete() else {
                val bytes = Json.encodeToString(drive).toByteArray()
                val stream = file.startWrite()
                try {
                    stream.write(bytes)
                    file.finishWrite(stream)
                } catch (e: Exception) {
                    file.failWrite(stream)
                    throw e
                }
            }
        }
    }

    suspend fun recover(last: LastGuidance, origin: GeoPoint, prefs: RoutePreferences, vehicle: VehicleProfile?, now: Long): RouteOption? =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val drive = runCatching { Json.decodeFromString<SavedDrive>(file.readFully().decodeToString()) }.getOrNull()
                    ?: return@withContext null
                if (drive.stamp != last.startedAtEpochMs || drive.route.id != last.routeId || drive.vehicle != vehicle ||
                    drive.prefs != prefs || now - drive.stamp !in 0..GuidanceRestorer.MAX_AGE_MS ||
                    drive.route.geometry.last().distanceTo(last.destination) > 25) return@withContext null
                val route = remainingRoute(drive.route, origin) ?: return@withContext null
                RouteOption(route, "Reprise hors connexion", now + (route.durationSeconds * 1000).toLong(), null, false)
            }
        }
}

/** Redémarrer au segment actuel, sans annoncer le départ de l’ancien trajet. */
internal fun remainingRoute(route: Route, origin: GeoPoint): Route? {
    val tracker = RouteTracker(route)
    val progress = tracker.update(LocationFix(origin, null, null, 5f, 0L))
    if (progress.offRouteM > 35 || progress.remainingDistanceM < 100 || tracker.hasArrived) return null
    val cut = progress.segmentIndex
    val points = listOf(progress.snapped) + route.geometry.drop(cut + 1)
    val next = route.maneuvers.drop(progress.nextManeuverIndex).filter { it.beginShapeIndex > cut }
    if (next.isEmpty()) return null
    val start = Maneuver(ManeuverType.DEPART, "Reprise du trajet hors connexion.", null,
        progress.distanceToNextManeuverM, (progress.remainingDurationS - next.sumOf { it.durationSeconds }).coerceAtLeast(0.0), 0, null)
    val maneuvers = listOf(start) + next.map { it.copy(beginShapeIndex = it.beginShapeIndex - cut, endShapeIndex = it.endShapeIndex?.minus(cut)) }
    return route.copy(id = "offline-" + route.id.removePrefix("offline-"), geometry = points, maneuvers = maneuvers,
        distanceMeters = progress.remainingDistanceM, durationSeconds = progress.remainingDurationS, elevationM = null, elevationIntervalM = null)
}

/** Un itinéraire choisi explicitement, distinct de la sauvegarde de la session en cours. */
class PreparedRoute @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("prepared-route.json"))
    private companion object { val lock = Mutex() }

    suspend fun forget() = withContext(Dispatchers.IO) { lock.withLock {
        file.delete()
        !file.baseFile.exists()
    } }

    suspend fun store(route: Route, preferences: RoutePreferences, vehicle: VehicleProfile?, requestedEnd: GeoPoint = route.geometry.last()): Boolean =
        withContext(Dispatchers.IO) { lock.withLock {
            runCatching {
                val bytes = Json.encodeToString(SavedDrive(route, preferences, vehicle, System.currentTimeMillis(), requestedEnd)).toByteArray()
                require(bytes.size <= 12_000_000)
                // AtomicFile.finishWrite peut échouer silencieusement lors du remplacement.
                val target = file.baseFile.toPath()
                val tmp = target.resolveSibling("prepared-route.tmp")
                try {
                    java.nio.file.Files.write(tmp, bytes)
                    java.nio.file.Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                } finally { java.nio.file.Files.deleteIfExists(tmp) }
            }.isSuccess
        } }

    suspend fun find(origin: GeoPoint, destination: GeoPoint, preferences: RoutePreferences, vehicle: VehicleProfile?): RouteOption? =
        withContext(Dispatchers.IO) { lock.withLock {
            val now = System.currentTimeMillis()
            runCatching {
                val saved = Json.decodeFromString<SavedDrive>(file.readFully().decodeToString())
                if (now - saved.stamp !in 0L..172_800_000L) { file.delete(); return@runCatching null }
                if (preferences != saved.prefs || vehicle != saved.vehicle ||
                    (saved.requestedEnd ?: saved.route.geometry.last()).distanceTo(destination) > 25) return@runCatching null
                val route = remainingRoute(saved.route, origin) ?: return@runCatching null
                RouteOption(route, "Hors connexion · tracé enregistré", now + (route.durationSeconds * 1000).toLong(), null, false)
            }.getOrNull()
        } }
}
