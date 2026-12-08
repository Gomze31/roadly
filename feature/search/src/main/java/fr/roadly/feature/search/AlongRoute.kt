package fr.roadly.feature.search

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fr.roadly.core.common.Outcome
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.RouteGeometry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Tracé suivi en ce moment et abscisse de la position le long de ce tracé. */
data class ActiveRoute(val geometry: List<GeoPoint>, val alongM: Double)

/** Trajet en cours vu par la recherche : sert à « Sur mon trajet » et à « Ajouter un arrêt ». */
interface ActiveRouteSource {
    /** Vrai tant qu'un guidage est en cours. */
    val active: Flow<Boolean>

    /** Tracé et position à l'instant de l'appel ; null hors guidage. */
    fun current(): ActiveRoute?

    /** Ajoute [place] aux arrêts du guidage en cours et recalcule l'itinéraire. */
    suspend fun addStop(place: Place): Outcome<Unit>
}

/** Lieu devant soi : [aheadM] le long du tracé, [offsetM] d'écart au tracé. */
data class PlaceAhead(val place: Place, val aheadM: Double, val offsetM: Double) {
    /** Détour aller-retour estimé à vol d'oiseau (même estimation que les stations « sur le trajet » du guidage). */
    val detourM: Double get() = 2 * offsetM
}

/**
 * Recherche d'une catégorie « sur mon trajet » : lieux à moins de [MAX_OFFSET_M] du tracé restant, devant la position, sur
 * les [RANGE_M] prochains mètres, dans l'ordre où on les rencontre. Logique pure ; les lieux viennent d'un cercle de
 * [SAMPLE_RADIUS_KM] km tous les [SAMPLE_STEP_M] m (ces cercles couvrent tout le couloir), soit dix requêtes au plus.
 */
object AlongRoute {
    /** Écart maximal au tracé. */
    const val MAX_OFFSET_M = 1_500.0
    const val RANGE_M = 60_000.0
    const val SAMPLE_STEP_M = 6_000.0
    const val SAMPLE_RADIUS_KM = 4
    const val PER_SAMPLE = 40
    const val MAX_RESULTS = 40

    /** Centres des cercles à interroger, de la position vers la fin du tracé. */
    fun samples(geometry: List<GeoPoint>, fromAlongM: Double, rangeM: Double = RANGE_M): List<GeoPoint> {
        if (geometry.size < 2) return emptyList()
        val geo = RouteGeometry(geometry)
        val from = fromAlongM.coerceIn(0.0, geo.totalM)
        val end = minOf(geo.totalM, from + rangeM)
        return generateSequence(from + SAMPLE_STEP_M / 2) { it + SAMPLE_STEP_M }.takeWhile { it < end + SAMPLE_STEP_M / 2 }
            .map { geo.pointAt(minOf(it, end)) }.toList().ifEmpty { listOf(geo.pointAt(end)) }
    }

    /** Lieux de [places] devant soi et proches du tracé, sans doublon, du plus proche au plus lointain le long du tracé. */
    fun ahead(
        geometry: List<GeoPoint>,
        fromAlongM: Double,
        places: List<Place>,
        rangeM: Double = RANGE_M,
        maxOffsetM: Double = MAX_OFFSET_M,
    ): List<PlaceAhead> {
        if (geometry.size < 2) return emptyList()
        val geo = RouteGeometry(geometry)
        return places.distinctBy { it.id }.mapNotNull { p ->
            val proj = geo.project(p.point) ?: return@mapNotNull null
            val ahead = proj.alongM - fromAlongM
            if (proj.offsetM > maxOffsetM || ahead < 0.0 || ahead > rangeM) null else PlaceAhead(p, ahead, proj.offsetM)
        }.sortedBy { it.aheadM }.take(MAX_RESULTS)
    }
}

/** Le guidage en cours, lu dans la session de navigation ; l'ajout d'arrêt passe par les actions de guidage communes. */
class GuidanceRouteSource @Inject constructor(
    private val session: NavigationSession,
    private val actions: GuidanceActions,
) : ActiveRouteSource {
    override val active: Flow<Boolean> = session.state.map { it is NavigationState.Guiding }.distinctUntilChanged()

    override fun current(): ActiveRoute? =
        (session.state.value as? NavigationState.Guiding)?.let { ActiveRoute(it.route.geometry, it.progress.distanceAlongM) }

    override suspend fun addStop(place: Place): Outcome<Unit> = when (val r = actions.addStop(place)) {
        is Outcome.Success -> Outcome.Success(Unit)
        is Outcome.Failure -> r
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SearchRouteModule {
    @Binds abstract fun activeRoute(impl: GuidanceRouteSource): ActiveRouteSource
}
