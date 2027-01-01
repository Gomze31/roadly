package fr.roadly.core.geocoding

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.common.flatMap
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

/** BAN (adresses France) et Photon (POI, villes, Europe). Fusion, déduplication, tri par pertinence ([SearchRanking]), repli. Pas de troncature à `limit` après fusion : à l'appelant de couper. */
@Singleton
class CompositeGeocoder @Inject constructor(
    @param:BanGeocoder private val ban: GeocodingProvider,
    @param:PhotonGeocoder private val photon: GeocodingProvider,
    private val local: fr.roadly.core.data.OfflineAddresses? = null,
) : GeocodingProvider {
    override val id = "composite"
    override suspend fun offline(query: String, near: GeoPoint?, limit: Int) = local?.find(query, near, limit).orEmpty()

    override suspend fun search(query: String, near: GeoPoint?, limit: Int): Outcome<List<Place>> {
        // Une saisie de coordonnées court-circuite les fournisseurs réseau.
        val coord = CoordinateParser.parse(query)
        if (coord != null) {
            return Outcome.Success(listOf(Place("coord:${coord.lat},${coord.lon}", "Coordonnées GPS", "%.5f, %.5f".format(java.util.Locale.ROOT, coord.lat, coord.lon), coord, PlaceKind.COORDINATES, "local")))
        }
        val scoped = photon as? CityScopedSearch
        val areas = mutableMapOf<String, Double>()
        val annexes = mutableSetOf<String>()
        val neighbourhoods = mutableMapOf<String, String>()
        fun note(sized: List<SizedPlace>) = sized.forEach {
            areas[it.place.id] = it.areaM2
            if (it.annex) annexes += it.place.id
            if (it.neighbourhood.isNotBlank()) neighbourhoods[it.place.id] = it.neighbourhood
        }
        val (plain, around) = coroutineScope {
            val a = async { safely { ban.search(query, near, limit) } }
            val b = async {
                safely {
                    if (scoped == null) photon.search(query, near, limit)
                    else scoped.searchSized(query, near, limit).flatMap { sized -> note(sized); Outcome.Success(sized.map { it.place }) }
                }
            }
            val c = async { if (scoped == null) null else runCatching { aroundCity(scoped, query, near, limit) }.getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e; null } }
            (a.await() to b.await()) to c.await()
        }
        val (banR, photonR) = plain
        val merged = mutableListOf<Place>()
        fun addAll(r: Outcome<List<Place>>) {
            if (r is Outcome.Success) r.value.forEach { p -> if (merged.none { it.isSameAs(p) }) merged += p }
        }
        addAll(banR); addAll(photonR)
        if (merged.isEmpty()) merged += offline(query, near, limit)
        var scope: CityScope? = null
        if (around != null) {
            note(around.found)
            addAll(Outcome.Success(around.found.map { it.place }))
            scope = CityScope(around.city.place, around.establishment, around.found.map { it.place.id }.toSet(), areas, annexes, around.city.major, around.cityTyped, neighbourhoods)
        }
        return when {
            merged.isNotEmpty() -> Outcome.Success(scope?.let { SearchRanking.rankAround(query, merged, it) } ?: SearchRanking.rank(query, merged, neighbourhoods))
            banR is Outcome.Failure && photonR is Outcome.Failure -> Outcome.Failure(AppError.ProviderUnavailable("géocodage"))
            else -> Outcome.Success(emptyList())
        }
    }

    /**
     * « établissement + ville » : cherche la commune nommée en fin de saisie, puis l'établissement autour d'elle. `null` si la saisie
     * ne se termine pas par une commune ou si rien n'est trouvé autour. Les communes déjà cherchées (trouvées ou non) sont gardées
     * en mémoire : pendant la frappe, la même fin de saisie revient à chaque lettre du début.
     */
    private suspend fun aroundCity(scoped: CityScopedSearch, query: String, near: GeoPoint?, limit: Int): AroundCity? {
        for ((establishment, cityName) in SearchRanking.citySplits(query)) {
            // La commune retenue dépend d'où l'on est (homonymes) : la clé garde la position, à 0,1° près.
            val key = cityName + "@" + (near?.let { "%.1f,%.1f".format(java.util.Locale.ROOT, it.lat, it.lon) } ?: "")
            val city = (cities[key] ?: run {
                val answer = scoped.cities(cityName, near)
                val found = (answer as? Outcome.Success)?.value?.let { SearchRanking.pickCity(it, cityName, near) }
                if (cities.size >= CITY_CACHE_SIZE) cities.clear()
                java.util.Optional.ofNullable(found).also { if (answer is Outcome.Success) cities[key] = it } // une panne n'est pas retenue comme « pas de commune »
            }).orElse(null) ?: continue
            val found = (scoped.searchAround(establishment, city.place.point, AROUND_CITY_KM, limit) as? Outcome.Success)?.value.orEmpty()
            if (found.isNotEmpty()) return AroundCity(city, cityName, establishment, found)
        }
        return null
    }

    private class AroundCity(val city: CityCandidate, val cityTyped: String, val establishment: String, val found: List<SizedPlace>)

    private val cities = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<CityCandidate>>()

    override suspend fun reverse(point: GeoPoint): Outcome<Place?> {
        val r = ban.reverse(point)
        if (r is Outcome.Success && r.value != null) return r
        return photon.reverse(point)
    }

    /**
     * Doublon : même nom une fois normalisé (casse, accents, ponctuation), et soit à moins de 30 m, soit à moins de 250 m avec la même
     * adresse affichée. Un grand magasin est souvent saisi deux fois dans OpenStreetMap (le bâtiment et un point) : les deux lignes
     * seraient identiques à l'écran. Un supermarché et sa station-service gardent chacun la leur, leur nature diffère.
     */
    private fun Place.isSameAs(o: Place): Boolean {
        if (SearchRanking.normalize(name) != SearchRanking.normalize(o.name)) return false
        val d = point.distanceTo(o.point)
        return d < 30.0 || (d < 250.0 && address != null && address == o.address)
    }
}

/** Rayon de recherche d'un établissement autour de la ville saisie : l'agglomération, pas le département. */
private const val AROUND_CITY_KM = 20.0
private const val CITY_CACHE_SIZE = 64

/** Isole un fournisseur : toute exception (hors annulation) devient un échec, pour ne pas annuler le fournisseur frère. */
private suspend fun safely(block: suspend () -> Outcome<List<Place>>): Outcome<List<Place>> =
    runCatching { block() }.getOrElse { e ->
        if (e is kotlinx.coroutines.CancellationException) throw e
        Outcome.Failure(AppError.Unknown(e.message))
    }
