package fr.roadly.feature.car

import androidx.car.app.CarContext
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.CarDirections
import java.util.TimeZone

/** La session reste active même quand la carte de guidage est fermée. */
internal class CarTripPublisher(
    private val carContext: CarContext,
    private val deps: CarDependencies,
    private val navigationManager: NavigationManager,
) {
    private var sentTripKey: Any? = null

    private var lastSentAt: Long? = null

    /** Résumé pour le combiné et les notifications de l’hôte. */
    fun update(g: NavigationState.Guiding, force: Boolean = false) {
        val model = CarGuidanceMapper.map(g)
        // Même étape, mêmes textes, même minute d'arrivée : l'hôte a déjà ce résumé (l'état est émis à chaque position).
        val key = CarGuidanceMapper.tripKey(g.route.id, g.progress.nextManeuverIndex, model, deps.guidance.destinationName)
        val now = deps.clock.nowMs()
        // Rafraîchir les longues lignes droites même si la distance arrondie reste identique.
        if (!force && key == sentTripKey && lastSentAt?.let { now - it in 0L until 10_000L } == true) return
        val trip = if (model == null || model.rerouting || model.gpsLost) {
            Trip.Builder().setLoading(true).build()
        } else {
            val speedMps = ((g.speedKmh ?: 0.0) / 3.6).coerceAtLeast(MIN_STEP_SPEED_MPS)
            val stepEta = now + (model.distanceToCurrentM / speedMps * 1000).toLong()
            val stepEstimate = TravelEstimate.Builder(distance(CarDistances.maneuver(model.distanceToCurrentM)), DateTimeWithZone.create(stepEta, TimeZone.getDefault()))
                .setRemainingTimeSeconds((stepEta - now) / 1000)
                .build()
            val destination = Destination.Builder().setName(deps.guidance.destinationName ?: carContext.getString(R.string.car_destination)).build()
            Trip.Builder()
                .addStep(step(model.current, model.lanes), stepEstimate)
                .addDestination(destination, destinationEstimate(model))
                .apply { model.currentRoad?.let { setCurrentRoad(it) } }
                .build()
        }
        try {
            navigationManager.updateTrip(trip)
            lastSentAt = now
            sentTripKey = key
            deps.carScreen.report(if (trip.isLoading) CarDirections.WAITING else CarDirections.SENT)
        } catch (e: IllegalStateException) {
            // Une reconnexion peut invalider la session entre deux positions.
            sentTripKey = null
            deps.carScreen.report(CarDirections.INTERRUPTED)
        } catch (e: androidx.car.app.HostException) {
            sentTripKey = null
            deps.carScreen.report(CarDirections.INTERRUPTED)
        }
    }

    private companion object {
        const val MIN_STEP_SPEED_MPS = 5.0
    }
}

/** [lanes] : voies à l'approche (étape courante seulement) — la bibliothèque exige les voies et leur image ensemble. */
internal fun step(s: CarStep, lanes: List<fr.roadly.core.model.Lane> = emptyList()): Step {
    // Numéro de sortie posé seulement sur un type qui l'accepte (sinon la bibliothèque lève une exception).
    val maneuver = CarGuidanceMapper.maneuverBuilder(s).setIcon(CarIcons.maneuver(s.type)).build()
    val cue = s.cue.ifBlank { s.road.orEmpty() }
    // Une voie sans direction connue : pas de bloc de voies du tout (ni voies, ni image).
    val carLanes = CarLanes.toCar(lanes)
    return Step.Builder(cue).setManeuver(maneuver).apply {
        s.road?.let { setRoad(it) }
        if (carLanes.isNotEmpty()) {
            carLanes.forEach(::addLane)
            setLanesImage(CarVisuals.lanes(lanes))
        }
    }.build()
}

internal fun distance(v: CarDistanceValue): Distance = Distance.create(v.value, v.unit)

internal fun destinationEstimate(model: CarGuidanceModel): TravelEstimate =
    TravelEstimate.Builder(distance(CarDistances.remaining(model.remainingDistanceM)), DateTimeWithZone.create(model.etaEpochMs, TimeZone.getDefault()))
        .setRemainingTimeSeconds(model.remainingDurationS.toLong())
        .build()
