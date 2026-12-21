package fr.roadly.core.map

import android.content.Context
import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.maplibre.android.offline.OfflineGeometryRegionDefinition
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import kotlin.coroutines.resume

sealed interface OfflineDownloadState {
    data object Idle : OfflineDownloadState
    data class Downloading(val completed: Long, val required: Long) : OfflineDownloadState
    data class Done(val bytes: Long) : OfflineDownloadState
    data class Failed(val reason: String) : OfflineDownloadState
}

/**
 * Téléchargement des tuiles de carte d'un trajet, tous modes : le corridor du tracé ([OfflineCorridor], 500 m de chaque
 * côté, zooms 6 à 14 au plus) via le cache hors connexion de MapLibre. Seule la carte est disponible hors connexion : le
 * calcul et le recalcul d'itinéraire restent faits par le serveur Valhalla et demandent une connexion.
 */
class OfflineMapDownloader(private val context: Context) {
    private val _state = MutableStateFlow<OfflineDownloadState>(OfflineDownloadState.Idle)
    val state: StateFlow<OfflineDownloadState> = _state.asStateFlow()

    fun download(styleUrl: String, route: List<GeoPoint>, name: String) {
        if (_state.value is OfflineDownloadState.Downloading) return
        val plan = OfflineCorridor.plan(route)
        if (plan == null) {
            _state.value = OfflineDownloadState.Failed(if (route.size < 2) "pas de tracé" else "trajet trop long pour une carte hors connexion")
            return
        }
        val geometry = MultiPolygon.fromLngLats(OfflineCorridor.quads(route).map { ring -> listOf(ring.map { Point.fromLngLat(it.lon, it.lat) }) })
        val definition = OfflineGeometryRegionDefinition(OfflineStyle.downloadUrl(styleUrl), geometry, plan.minZoom.toDouble(), plan.maxZoom.toDouble(), context.resources.displayMetrics.density)
        _state.value = OfflineDownloadState.Downloading(0, 0)
        OfflineManager.getInstance(context).createOfflineRegion(definition, name.toByteArray(Charsets.UTF_8), object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        if (status.isComplete) {
                            _state.value = OfflineDownloadState.Done(status.completedResourceSize)
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        } else {
                            _state.value = OfflineDownloadState.Downloading(status.completedResourceCount, status.requiredResourceCount)
                        }
                    }
                    override fun onError(error: OfflineRegionError) { _state.value = OfflineDownloadState.Failed(error.message) }
                    override fun mapboxTileCountLimitExceeded(limit: Long) { _state.value = OfflineDownloadState.Failed("Limite de $limit tuiles atteinte") }
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }
            override fun onError(error: String) { _state.value = OfflineDownloadState.Failed(error) }
        })
    }
}

/** Cartes hors connexion enregistrées : [bytes] additionne les régions (une tuile commune à deux trajets compte deux fois). */
data class OfflineMapEntry(val id: Long, val name: String, val bytes: Long?, val complete: Boolean?)
data class OfflineMapsSummary(val entries: List<OfflineMapEntry>) {
    val count get() = entries.size
    val bytes get() = entries.sumOf { it.bytes ?: 0L }
}

/**
 * Inventaire et suppression des cartes hors connexion (Réglages › Données). À appeler sur le fil principal, comme
 * [OfflineManager]. Supprimer une région libère ses tuiles ; le cache ordinaire de la carte n'est pas touché.
 */
class OfflineMapStore(private val context: Context) {
    /** Null si le cache hors connexion ne peut pas être lu. */
    suspend fun summary(): OfflineMapsSummary? {
        val regions = regions() ?: return null
        return OfflineMapsSummary(regions.map { region ->
            val status = status(region)
            val name = region.metadata?.decodeToString()?.take(120)?.trim().orEmpty()
            OfflineMapEntry(region.id, name.ifBlank { "Carte n°${region.id}" },
                status?.completedResourceSize, status?.isComplete)
        })
    }

    suspend fun deleteOne(entry: OfflineMapEntry): Boolean {
        val region = regions()?.singleOrNull { it.id == entry.id } ?: return false
        if (status(region)?.downloadState != OfflineRegion.STATE_INACTIVE) return false
        return delete(region)
    }

    /** Vrai si toutes les régions ont été supprimées. */
    suspend fun deleteAll(): Boolean {
        val regions = regions() ?: return false
        var ok = true
        for (r in regions) {
            if (status(r)?.downloadState != OfflineRegion.STATE_INACTIVE || !delete(r)) ok = false
        }
        return ok
    }

    private suspend fun regions(): List<OfflineRegion>? = suspendCancellableCoroutine { cont ->
        OfflineManager.getInstance(context).listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) { if (cont.isActive) cont.resume(offlineRegions?.toList().orEmpty()) }
            override fun onError(error: String) { if (cont.isActive) cont.resume(null) }
        })
    }

    private suspend fun status(region: OfflineRegion): OfflineRegionStatus? = suspendCancellableCoroutine { cont ->
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) { if (cont.isActive) cont.resume(status) }
            override fun onError(error: String?) { if (cont.isActive) cont.resume(null) }
        })
    }

    private suspend fun delete(region: OfflineRegion): Boolean = suspendCancellableCoroutine { cont ->
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() { if (cont.isActive) cont.resume(true) }
            override fun onError(error: String) { if (cont.isActive) cont.resume(false) }
        })
    }
}
