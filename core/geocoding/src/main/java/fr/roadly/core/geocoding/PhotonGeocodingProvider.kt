package fr.roadly.core.geocoding

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.common.flatMap
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Photon (komoot) — https://photon.komoot.io ; données © contributeurs OpenStreetMap (ODbL). Fair-use, pas de garantie de production. */
@Singleton
class PhotonGeocodingProvider @Inject constructor(
    private val api: ApiClient,
    private val config: ProviderConfigRepository,
    private val json: Json,
) : GeocodingProvider, CityScopedSearch {
    override val id = "photon"

    override suspend fun search(query: String, near: GeoPoint?, limit: Int): Outcome<List<Place>> =
        searchSized(query, near, limit).flatMap { sized -> Outcome.Success(sized.map { it.place }) }

    override suspend fun searchSized(query: String, near: GeoPoint?, limit: Int): Outcome<List<SizedPlace>> = query(query, near, limit)

    override suspend fun cities(name: String, near: GeoPoint?): Outcome<List<CityCandidate>> =
        query(name, near, limit = CITY_CANDIDATES) { addQueryParameter("layer", "city") }
            .flatMap { found -> Outcome.Success(found.filter { it.place.kind == PlaceKind.CITY }.map { CityCandidate(it.place, it.majorCity) }) }

    override suspend fun searchAround(query: String, center: GeoPoint, radiusKm: Double, limit: Int): Outcome<List<SizedPlace>> {
        val dLat = radiusKm / KM_PER_DEG
        val dLon = radiusKm / (KM_PER_DEG * kotlin.math.cos(Math.toRadians(center.lat)))
        // bbox Photon : longitude min, latitude min, longitude max, latitude max.
        val bbox = listOf(center.lon - dLon, center.lat - dLat, center.lon + dLon, center.lat + dLat).joinToString(",") { it.toQueryString() }
        return query(query, center, limit) { addQueryParameter("bbox", bbox) }
    }

    private suspend fun query(text: String, near: GeoPoint?, limit: Int, extra: okhttp3.HttpUrl.Builder.() -> Unit = {}): Outcome<List<SizedPlace>> {
        val base = config.config.first().photonBaseUrl
        val url = "$base/api/".toHttpUrlOrNull()?.newBuilder()
            ?: return Outcome.Failure(AppError.ProviderUnavailable(id))
        val request = url
            .addFormQueryParameter("q", text)
            .addQueryParameter("lang", "fr")
            .addQueryParameter("limit", limit.toString())
            .apply { if (near != null) { addQueryParameter("lat", near.lat.toQueryString()); addQueryParameter("lon", near.lon.toQueryString()) } }
            .apply(extra)
            .build()
        return api.get(request).flatMap { parseSized(it) }
    }

    override suspend fun reverse(point: GeoPoint): Outcome<Place?> {
        val base = config.config.first().photonBaseUrl
        val url = "$base/reverse".toHttpUrlOrNull()?.newBuilder()
            ?: return Outcome.Failure(AppError.ProviderUnavailable(id))
        val request = url
            .addQueryParameter("lat", point.lat.toQueryString()).addQueryParameter("lon", point.lon.toQueryString()).addQueryParameter("lang", "fr").build()
        return when (val r = api.get(request).flatMap { parseSized(it) }) { is Outcome.Success -> Outcome.Success(r.value.firstOrNull()?.place); is Outcome.Failure -> r }
    }

    /** Convertit le GeoJSON Photon en lieux ; le type (ville, rue, adresse, POI) est déduit des clés OSM. */
    private fun parseSized(body: String): Outcome<List<SizedPlace>> = try {
        val fc = json.decodeFromString(PhotonFeatureCollection.serializer(), body)
        val found = fc.features.mapNotNull { f ->
            val c = f.geometry?.coordinates ?: return@mapNotNull null
            if (c.size < 2) return@mapNotNull null
            val p = f.properties
            val kind = when {
                p.osmKey == "place" && p.osmValue in setOf("city", "town", "village", "hamlet", "municipality") -> PlaceKind.CITY
                p.osmKey == "highway" -> PlaceKind.STREET
                // Un commerce nommé qui a un numéro de rue reste un lieu : l'IKEA de Roques (« 9 Allée de Fraixinet ») n'est pas une adresse.
                p.houseNumber != null && p.name == null -> PlaceKind.ADDRESS
                else -> PlaceKind.POI
            }
            val name = p.name ?: listOfNotNull(p.houseNumber, p.street).joinToString(" ").ifBlank { p.city ?: "Lieu" }
            val where = listOfNotNull(
                if (p.name != null) listOfNotNull(p.houseNumber, p.street).joinToString(" ").ifBlank { null } else null,
                listOfNotNull(p.postcode, p.city).joinToString(" ").ifBlank { null },
                p.country,
            ).joinToString(", ").ifBlank { null }
            // Nature du lieu en tête (« Supermarché · 31670 Labège ») : deux « Carrefour » voisins se distinguent dans la liste.
            val category = if (kind == PlaceKind.POI) PlaceCategory.label(p.osmKey, p.osmValue) else null
            val address = listOfNotNull(category, where).joinToString(" · ").ifBlank { null }
            val place = Place(id = "photon:${p.osmType ?: "x"}${p.osmId ?: "${c[1]},${c[0]}"}", name = name, address = address, point = GeoPoint(c[1], c[0]), kind = kind, source = id)
            SizedPlace(place, areaM2(p.extent, c[1]), annex = PlaceCategory.isAnnex(p.osmKey, p.osmValue), majorCity = p.osmKey == "place" && p.osmValue == "city", neighbourhood = listOfNotNull(p.district, p.locality).joinToString(" "))
        }
        Outcome.Success(PlaceCategory.mainFirst(found, name = { it.place.name }, annex = { it.annex }))
    } catch (e: Exception) {
        Outcome.Failure(AppError.Parse(e.message ?: "photon"))
    }
}

private const val KM_PER_DEG = 111.32
private const val CITY_CANDIDATES = 5

/** Surface (m²) de l'emprise Photon `[lon min, lat max, lon max, lat min]` ; 0 quand le lieu est un point. */
internal fun areaM2(extent: List<Double>?, lat: Double): Double {
    if (extent == null || extent.size < 4) return 0.0
    val widthM = kotlin.math.abs(extent[2] - extent[0]) * KM_PER_DEG * 1000.0 * kotlin.math.cos(Math.toRadians(lat))
    val heightM = kotlin.math.abs(extent[1] - extent[3]) * KM_PER_DEG * 1000.0
    return widthM * heightM
}

@Serializable internal data class PhotonFeatureCollection(val features: List<PhotonFeature> = emptyList())
@Serializable internal data class PhotonFeature(val geometry: PhotonGeometry? = null, val properties: PhotonProperties = PhotonProperties())
@Serializable internal data class PhotonGeometry(val coordinates: List<Double> = emptyList())
@Serializable internal data class PhotonProperties(
    val name: String? = null,
    val street: String? = null,
    @SerialName("housenumber") val houseNumber: String? = null,
    val postcode: String? = null,
    val city: String? = null,
    val country: String? = null,
    @SerialName("osm_key") val osmKey: String? = null,
    @SerialName("osm_value") val osmValue: String? = null,
    @SerialName("osm_id") val osmId: Long? = null,
    @SerialName("osm_type") val osmType: String? = null,
    val extent: List<Double>? = null,
    val district: String? = null,
    val locality: String? = null,
)
