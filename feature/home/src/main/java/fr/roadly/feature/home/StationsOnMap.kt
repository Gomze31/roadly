package fr.roadly.feature.home

import fr.roadly.core.model.FuelStation
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos

/** Étiquette de prix d'une station posée sur la carte de l'accueil. [cheapest] : la moins chère de celles affichées. */
data class StationTag(val station: FuelStation, val eurPerLitre: Double, val cheapest: Boolean) {
    /** « 1,789 » : trois décimales, comme sur les totems des stations. */
    val priceText: String get() = String.format(Locale.FRANCE, "%.3f", eurPerLitre)
}

/** Rectangle d'une étiquette à l'écran (px), pour écarter celles qui se chevauchent. */
data class TagBox(val centerX: Float, val centerY: Float, val width: Float, val height: Float) {
    fun overlaps(o: TagBox): Boolean = abs(centerX - o.centerX) < (width + o.width) / 2f && abs(centerY - o.centerY) < (height + o.height) / 2f
}

/**
 * Stations-service sur la carte : quelles stations étiqueter, quand recharger, lesquelles garder quand elles se chevauchent.
 * Aucun prix n'est inventé : une station qui ne publie pas le carburant demandé n'a pas d'étiquette.
 */
object StationsOnMap {
    /** En dessous de ce zoom (vue d'une agglomération entière), les étiquettes couvriraient la carte : rien n'est affiché. */
    const val MIN_ZOOM = 11.0
    const val RADIUS_KM = 8
    const val LIMIT = 40
    /** Nombre de stations, parmi les plus proches, que le cadrage d'activation fait entrer dans l'écran. */
    const val FRAME_COUNT = 4
    /** La carte doit avoir glissé de cette part du rayon chargé pour qu'une nouvelle requête parte. */
    private const val RELOAD_SHARE = 0.4
    private const val KM_PER_DEG = 111.32

    /** Carburant des étiquettes : celui du véhicule ; gazole si aucun véhicule ou un véhicule électrique (pas de prix au litre). */
    fun fuelFor(vehicleFuel: FuelType?): FuelType = vehicleFuel?.takeIf { it != FuelType.ELECTRIC } ?: FuelType.DIESEL

    /** Étiquettes des stations qui publient [fuel], dans l'ordre reçu (du plus proche au plus loin) ; la moins chère est marquée. */
    fun tags(stations: List<FuelStation>, fuel: FuelType): List<StationTag> {
        val priced = stations.mapNotNull { s -> s.price(fuel)?.let { s to it.eurPerLitre } }
        val min = priced.minOfOrNull { it.second } ?: return emptyList()
        // Une seule étiquette « moins chère », même si deux stations affichent le même prix : la plus proche.
        val cheapestId = priced.first { it.second == min }.first.id
        return priced.map { (s, price) -> StationTag(s, price, cheapest = s.id == cheapestId) }
    }

    /** Faut-il interroger la source ? Oui au premier affichage, puis quand le centre de la carte a quitté le cœur de la zone chargée. */
    fun shouldReload(loadedAround: GeoPoint?, center: GeoPoint): Boolean {
        if (loadedAround == null) return true
        val dLatKm = (center.lat - loadedAround.lat) * KM_PER_DEG
        val dLonKm = (center.lon - loadedAround.lon) * KM_PER_DEG * cos(Math.toRadians(center.lat))
        return dLatKm * dLatKm + dLonKm * dLonKm > (RADIUS_KM * RELOAD_SHARE) * (RADIUS_KM * RELOAD_SHARE)
    }

    /**
     * Étiquettes réellement lisibles : centre dans l'écran ([width] × [height] px) et hors des panneaux ([blocked]). Une étiquette
     * qui glisse sous un panneau transparaissait à travers le verre ; elle n'est plus dessinée, et ne peut plus être « la moins chère ».
     */
    fun <T> visible(placed: List<Pair<T, TagBox>>, width: Float, height: Float, blocked: List<TagBox>): List<Pair<T, TagBox>> =
        placed.filter { (_, box) -> box.centerX in 0f..width && box.centerY in 0f..height && blocked.none { it.overlaps(box) } }

    /**
     * Étiquettes à dessiner parmi celles placées à l'écran : la moins chère d'abord, puis par prix croissant ; une étiquette qui en
     * recouvrirait une déjà retenue est écartée. Le résultat garde l'ordre de priorité.
     */
    fun <T> declutter(placed: List<Pair<T, TagBox>>, cheapest: (T) -> Boolean, price: (T) -> Double): List<Pair<T, TagBox>> {
        val kept = mutableListOf<Pair<T, TagBox>>()
        for (candidate in placed.sortedWith(compareByDescending<Pair<T, TagBox>> { cheapest(it.first) }.thenBy { price(it.first) })) {
            if (kept.none { it.second.overlaps(candidate.second) }) kept += candidate
        }
        return kept
    }
}
