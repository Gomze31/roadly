package fr.roadly.core.routing

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.model.CostEstimate
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.VehicleProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject

/** Un itinéraire proposé à l'utilisateur, avec son libellé, son heure d'arrivée estimée et son coût (si estimable). */
data class RouteOption(
    val route: Route,
    val label: String,
    val arrivalEpochMs: Long,
    val cost: CostEstimate?,
    val sameAsFastest: Boolean,
    /** Mode trottinette : analyse des voies, autonomie et classement ; null pour un itinéraire motorisé. */
    val scooter: ScooterOptionInfo? = null,
    /** Variante la plus économe (≠ la plus rapide) : économie de carburant estimée (%) par rapport à la plus rapide ; null sinon. */
    val ecoSavingPct: Int? = null,
    /** Litres économisés par rapport à la plus rapide, si le profil véhicule donne la consommation. */
    val ecoSavedLitres: Double? = null,
)

/**
 * Calcule en parallèle les variantes (rapide, court, sans péage) et ne garde que des tracés distincts : une variante qui reprend
 * le tracé d'une précédente est retirée. « Sans péage » n'est pas calculée quand les péages sont déjà évités (elle doublerait
 * « Le plus rapide »).
 */
class RouteAlternativesUseCase @Inject constructor(private val routing: RoutingProvider) {
    private fun order(preferences: RoutePreferences) =
        if (preferences.avoidTolls) listOf(RouteCosting.FASTEST, RouteCosting.SHORTEST)
        else listOf(RouteCosting.FASTEST, RouteCosting.SHORTEST, RouteCosting.NO_TOLL)

    /** Échec qui vaut pour toutes les variantes : pas de réseau, délai dépassé, serveur indisponible ou qui demande d'attendre. */
    private fun serverDown(e: AppError?): Boolean =
        e == AppError.Network || e == AppError.Timeout || e == AppError.RateLimited || e is AppError.ProviderUnavailable

    suspend operator fun invoke(
        origin: GeoPoint,
        destination: GeoPoint,
        vehicle: VehicleProfile?,
        departAtEpochMs: Long,
        preferences: RoutePreferences = RoutePreferences(),
        waypoints: List<GeoPoint> = emptyList(),
    ): Outcome<List<RouteOption>> = compute(order(preferences), origin, destination, vehicle, departAtEpochMs, preferences, waypoints, alternatives = EXTRA_ROUTES)

    /**
     * Démarrage direct (voix, Android Auto, « y aller ») : seul l'itinéraire le plus rapide sert, il est donc le seul demandé.
     * Une requête `/route` au lieu de trois (deux quand les péages sont évités). L'écran de choix garde [invoke].
     */
    suspend fun fastest(
        origin: GeoPoint,
        destination: GeoPoint,
        vehicle: VehicleProfile?,
        departAtEpochMs: Long,
        preferences: RoutePreferences = RoutePreferences(),
        waypoints: List<GeoPoint> = emptyList(),
    ): Outcome<RouteOption> = when (val r = compute(listOf(RouteCosting.FASTEST), origin, destination, vehicle, departAtEpochMs, preferences, waypoints)) {
        is Outcome.Success -> Outcome.Success(r.value.first())
        is Outcome.Failure -> r
    }

    private suspend fun compute(
        costings: List<RouteCosting>,
        origin: GeoPoint,
        destination: GeoPoint,
        vehicle: VehicleProfile?,
        departAtEpochMs: Long,
        preferences: RoutePreferences,
        waypoints: List<GeoPoint>,
        alternatives: Int = 0,
    ): Outcome<List<RouteOption>> {
        val results = coroutineScope {
            costings.map { c ->
                // Les tracés de rechange ne sont demandés qu'avec « le plus rapide » : même nombre de requêtes qu'avant.
                val extra = if (c == RouteCosting.FASTEST) alternatives else 0
                async { c to safely { routing.route(RouteRequest(origin, destination, waypoints = waypoints, costing = c, vehicle = vehicle, departAtEpochMs = departAtEpochMs, preferences = preferences, alternatives = extra)) } }
            }.let { pending ->
                // Serveur injoignable ou muet : inutile d'attendre les variantes suivantes, chacune irait jusqu'à son propre délai
                // (3 × 15 s sur l'instance publique). Elles sont annulées (celle qui venait de prendre le créneau du limiteur l'est aussitôt partie) ; le résultat est rendu sans attendre.
                val done = ArrayList<Pair<RouteCosting, Outcome<List<Route>>>>(pending.size)
                for (job in pending) {
                    val r = job.await()
                    done += r
                    if (serverDown((r.second as? Outcome.Failure)?.error)) { pending.forEach { it.cancel() }; break }
                }
                done
            }
        }
        val named = results.mapNotNull { (c, r) -> (r as? Outcome.Success)?.value?.firstOrNull()?.copy(costing = c) }
        // Tracés de rechange du serveur (« Autre itinéraire ») : après les variantes nommées, qui gardent la priorité à tracé égal.
        val extras = if (alternatives <= 0) emptyList() else results.firstOrNull { it.first == RouteCosting.FASTEST }
            ?.let { (it.second as? Outcome.Success)?.value }.orEmpty().drop(1).take(alternatives).map { it.copy(costing = RouteCosting.FASTEST) }
        val routes = (named + extras).distinctBy { it.geometry }
        if (routes.isEmpty()) {
            val firstError = results.firstNotNullOfOrNull { (_, r) -> (r as? Outcome.Failure)?.error } ?: AppError.NoResult
            return Outcome.Failure(firstError)
        }
        val fastest = routes.firstOrNull { it.costing == RouteCosting.FASTEST }
        // Le plus économe : consommation estimée selon la vitesse des tronçons ; signalé s'il économise ≥ 5 % sur le plus rapide.
        val fuel = vehicle?.fuel
        // Par tracé (et non par variante) : plusieurs tracés portent « le plus rapide » quand le serveur en propose de rechange.
        val use = routes.associate { it.id to FuelSpeedModel.equivalentMeters(it, fuel) }
        val eco = routes.filter { it.id != fastest?.id }.minByOrNull { use.getValue(it.id) }
        val ecoPct = if (fastest == null || eco == null) null else {
            val f = use.getValue(fastest.id); val e = use.getValue(eco.id)
            if (f <= 0.0 || e > f * (1 - ECO_MIN_SAVING)) null else ((f - e) / f * 100).toInt()
        }
        val ecoLitres = if (ecoPct == null || vehicle == null || vehicle.consumptionPer100 <= 0.0) null
            else (use.getValue(fastest!!.id) - use.getValue(eco!!.id)) / 100_000.0 * vehicle.consumptionPer100
        return Outcome.Success(routes.map { r ->
            val isEco = ecoPct != null && r.id == eco?.id
            RouteOption(
                route = r,
                label = if (r.costing == RouteCosting.FASTEST && r.id != fastest?.id) "Autre itinéraire" else r.costing.label(),
                arrivalEpochMs = departAtEpochMs + (r.durationSeconds * 1000).toLong(),
                cost = vehicle?.let { FuelCostCalculator.estimate(r, it) },
                sameAsFastest = fastest != null && r.costing != RouteCosting.FASTEST && r.geometry == fastest.geometry,
                ecoSavingPct = if (isEco) ecoPct else null,
                ecoSavedLitres = if (isEco) ecoLitres else null,
            )
        })
    }

    /** Une exception d'un fournisseur devient un échec : elle ne doit pas annuler les autres variantes. */
    private suspend inline fun safely(block: () -> Outcome<List<Route>>): Outcome<List<Route>> =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Outcome.Failure(AppError.Unknown(e.message))
        }

    private companion object {
        const val ECO_MIN_SAVING = 0.05
        /** Tracés de rechange demandés au serveur pour l'écran de choix (maximum accepté par l'instance publique : 2). */
        const val EXTRA_ROUTES = 2
    }

    private fun RouteCosting.label() = when (this) {
        RouteCosting.FASTEST -> "Le plus rapide"
        RouteCosting.SHORTEST -> "Le plus court"
        RouteCosting.NO_TOLL -> "Sans péage"
    }
}
