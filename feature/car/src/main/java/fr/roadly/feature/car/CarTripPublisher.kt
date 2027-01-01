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
import androidx.car.app.navigation.model.Maneuver as HostTurn
import kotlin.math.roundToInt
import fr.roadly.core.model.ManeuverType

/** La session reste active même quand la carte de guidage est fermée. */
internal class CarTripPublisher(
    private val carContext: CarContext,
    private val deps: CarDependencies,
    private val navigationManager: NavigationManager,
) {
    private var compact = false
    private var requestedMode = -1
    private var needsStart = false
    private var sentTripKey: Any? = null

    private var lastSentAt: Long? = null

    /** Résumé pour le combiné et les notifications de l’hôte. */
    fun update(g: NavigationState.Guiding, force: Boolean = false, simple: Boolean = false, legacy: Boolean = false, arrow: Boolean = false, sequence: Boolean = false) {
        val mode = when { sequence -> 4; legacy -> 2; arrow -> 3; simple -> 1; else -> 0 }
        if (mode != requestedMode) {
            requestedMode = mode
            compact = false
            sentTripKey = null
        }
        val model = if (simple || arrow) fordDirection(g) else CarGuidanceMapper.map(g)
        // Même étape, mêmes textes, même minute d'arrivée : l'hôte a déjà ce résumé (l'état est émis à chaque position).
        val summary = CarGuidanceMapper.tripKey(g.route.id, g.progress.nextManeuverIndex, model, deps.guidance.destinationName)
        val minimalPacket = compact || simple || legacy || arrow
        // SYNC peut ne pas restituer les unités à décimales. Donner directement les mètres.
        val meters = model?.distanceToCurrentM?.toLong()
        val key = if ((minimalPacket || sequence) && meters != null)
            summary to (meters / if (meters <= 100) 2 else 10) else summary
        val now = deps.clock.nowMs()
        // Rafraîchir les longues lignes droites même si la distance arrondie reste identique.
        if (!force && key == sentTripKey && lastSentAt?.let { now - it in 0L until 10_000L } == true) return
        fun buildTrip(minimal: Boolean, withIcon: Boolean = false): Trip { return if (model == null || model.rerouting || model.gpsLost) {
            Trip.Builder().setLoading(true).build()
        } else {
            val speedMps = ((g.speedKmh ?: 0.0) / 3.6).coerceAtLeast(MIN_STEP_SPEED_MPS)
            val seconds = (model.distanceToCurrentM / speedMps).coerceAtMost(model.remainingDurationS)
            val stepEta = now + (seconds * 1000).toLong()
            val stepDistance = if (minimal || sequence) Distance.create(model.distanceToCurrentM.toLong().toDouble(), Distance.UNIT_METERS)
                else distance(CarDistances.maneuver(model.distanceToCurrentM))
            val stepEstimate = TravelEstimate.Builder(stepDistance, DateTimeWithZone.create(stepEta, TimeZone.getDefault()))
                .setRemainingTimeSeconds((stepEta - now) / 1000)
                .build()
            if (legacy) {
                val turn = CarGuidanceMapper.maneuverBuilder(model.current).build()
                val basic = Step.Builder(model.current.cue).setManeuver(turn).build()
                return Trip.Builder().addStep(basic, stepEstimate).build()
            }
            val destination = Destination.Builder().setName(deps.guidance.destinationName ?: carContext.getString(R.string.car_destination)).build()
            fun instruction(s: CarStep, index: Int): Step {
                if (!sequence || minimal) return step(s, if (withIcon) emptyList() else model.lanes, minimal && !withIcon)
                val route = g.route.maneuvers
                val m = route.getOrNull(index)
                val exit = route.getOrNull(index + 1)?.takeIf { it.type == ManeuverType.ROUNDABOUT_EXIT }
                val angle = if (m?.type == ManeuverType.ROUNDABOUT_ENTER && exit != null)
                    circulationAngle(m.bearingBeforeDeg, exit.bearingAfterDeg) else null
                val road = s.road ?: exit?.streetName?.takeIf { m?.type == ManeuverType.ROUNDABOUT_ENTER && it.isNotBlank() }
                return step(s.copy(road = road), circulation = angle)
            }
            Trip.Builder()
                .addStep(instruction(model.current, g.progress.nextManeuverIndex), stepEstimate)
                .apply {
                    // L'entrée de rond-point peut déjà inclure la sortie. Ne pas la compter deux fois.
                    if (!minimal && model.next != null) {
                        val index = g.progress.nextManeuverIndex
                        val path = g.route.maneuvers
                        val skip = model.current.type == fr.roadly.core.model.ManeuverType.ROUNDABOUT_ENTER &&
                            path.getOrNull(index + 1)?.type == fr.roadly.core.model.ManeuverType.ROUNDABOUT_EXIT
                        val end = index + if (skip) 2 else 1
                        if (index >= 0 && end in path.indices) {
                            val legs = path.subList(index, end)
                            val meters = minOf(model.remainingDistanceM, model.distanceToCurrentM + legs.sumOf { it.lengthMeters })
                            val delay = minOf(model.remainingDurationS, seconds + legs.sumOf { it.durationSeconds })
                            if (meters.isFinite() && meters > model.distanceToCurrentM && delay.isFinite() && delay >= seconds) {
                                val eta = DateTimeWithZone.create(now + (delay * 1000).toLong(), TimeZone.getDefault())
                                val nextDistance = if (sequence) Distance.create(meters.toLong().toDouble(), Distance.UNIT_METERS)
                                    else distance(CarDistances.maneuver(meters))
                                addStep(if (sequence) instruction(model.next, end) else step(model.next), TravelEstimate.Builder(nextDistance, eta)
                                    .setRemainingTimeSeconds(delay.toLong()).build())
                            }
                        }
                    }
                }
                .addDestination(destination, destinationEstimate(model))
                .apply { model.currentRoad?.let { setCurrentRoad(it) } }
                .build()
        }
        }
        try {
            if (needsStart) {
                navigationManager.navigationStarted()
                needsStart = false
            }
            val trip = try {
                buildTrip(minimalPacket, arrow && !compact).also(navigationManager::updateTrip)
            } catch (e: IllegalArgumentException) {
                // Refus de sérialisation des images ou des voies. Conserver le type, la rue et la distance.
                if (minimalPacket && (!arrow || compact)) throw e
                compact = true
                deps.carScreen.fallback()
                buildTrip(true).also(navigationManager::updateTrip)
            }
            if (!trip.isLoading && model != null) {
                val kind = if (sequence && !compact) "enchaînement" else if (legacy) "minimal" else if (arrow && !compact) "flèche" else if (simple || compact) "simplifié" else "complet"
                val turn = model.current
                val label = when {
                    turn.roundaboutExit != null -> "Rond-point · sortie ${turn.roundaboutExit}"
                    turn.type.name.endsWith("LEFT") -> "Gauche"
                    turn.type.name.endsWith("RIGHT") -> "Droite"
                    turn.type == ManeuverType.ARRIVE -> "Arrivée"
                    turn.type == ManeuverType.CONTINUE -> "Tout droit"
                    else -> turn.type.name
                }
                val count = if (trip.steps.size > 1) " · 2 étapes" else ""
                deps.carScreen.packetSent("Mode $kind · $label · ${model.distanceToCurrentM.toInt()} m$count",
                    "$kind/${g.progress.nextManeuverIndex}/${turn.type}/$label")
            }
            lastSentAt = now
            sentTripKey = key
            deps.carScreen.report(if (trip.isLoading) CarDirections.WAITING else CarDirections.SENT)
        } catch (e: IllegalArgumentException) {
            sentTripKey = null
            deps.carScreen.report(CarDirections.INTERRUPTED)
        } catch (e: IllegalStateException) {
            // La bibliothèque refuse updateTrip quand le statut de navigation a été perdu.
            needsStart = true
            sentTripKey = null
            deps.carScreen.report(CarDirections.INTERRUPTED)
        } catch (e: androidx.car.app.HostException) {
            if (!compact && (!minimalPacket || arrow)) {
                compact = true
                deps.carScreen.fallback()
            }
            needsStart = true
            sentTripKey = null
            deps.carScreen.report(CarDirections.INTERRUPTED)
        }
    }

    private companion object {
        const val MIN_STEP_SPEED_MPS = 5.0
    }
}

/** SYNC à une seule flèche. Anticiper uniquement les tronçons neutres courts sans décision. */
internal fun fordDirection(g: NavigationState.Guiding): CarGuidanceModel? {
    val original = CarGuidanceMapper.map(g) ?: return null
    if (g.gpsLost || g.rerouting || g.lanes.isNotEmpty() || g.junction?.phase?.visible == true) return original
    val steps = g.route.maneuvers
    var i = g.progress.nextManeuverIndex
    var distance = original.distanceToCurrentM
    while (i in 0 until steps.lastIndex && i - g.progress.nextManeuverIndex < 3) {
        val leg = steps[i]
        if (leg.type != ManeuverType.DEPART && leg.type != ManeuverType.CONTINUE) break
        if (leg.lanes.isNotEmpty() || leg.exitNumber != null || leg.exitToward != null || leg.exitBranch != null ||
            leg.sideOfStreet != null || leg.roundaboutExit != null || leg.lengthMeters !in 0.0..120.0 ||
            kotlin.math.abs(leg.turnAngleDeg ?: 0.0) > 12.0) break
        if (leg.type == ManeuverType.CONTINUE && (leg.streetName != steps.getOrNull(i - 1)?.streetName ||
                leg.instruction.trim().trimEnd('.').lowercase() !in setOf("", "continuez", "continuez tout droit"))) break
        distance += leg.lengthMeters
        if (distance > 250 || distance > original.remainingDistanceM) return original
        i++
    }
    if (i == g.progress.nextManeuverIndex || steps[i].type in setOf(ManeuverType.CONTINUE, ManeuverType.DEPART,
            ManeuverType.OTHER, ManeuverType.ROUNDABOUT_EXIT)) return original
    return original.copy(current = CarGuidanceMapper.step(steps[i], steps.getOrNull(i + 1)),
        distanceToCurrentM = distance, next = null, junction = null)
}

/** Angle parcouru sur un anneau antihoraire, calculé à partir des deux caps routiers. */
internal fun circulationAngle(entry: Int?, exit: Int?): Int? {
    if (entry == null || exit == null || entry !in 0..359 || exit !in 0..359) return null
    val turn = fr.roadly.core.model.normalizeSignedDeg((exit - entry).toDouble())
    return (180 - turn.roundToInt()).takeIf { it in 1..359 }
}

/** [lanes] : voies à l'approche (étape courante seulement) — la bibliothèque exige les voies et leur image ensemble. */
internal fun step(s: CarStep, lanes: List<fr.roadly.core.model.Lane> = emptyList(), minimal: Boolean = false, circulation: Int? = null): Step {
    // Numéro de sortie posé seulement sur un type qui l'accepte (sinon la bibliothèque lève une exception).
    val builder = if (circulation != null && s.type == ManeuverType.ROUNDABOUT_ENTER && (s.roundaboutExit ?: 0) > 0) {
        HostTurn.Builder(HostTurn.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW_WITH_ANGLE)
            .setRoundaboutExitNumber(requireNotNull(s.roundaboutExit)).setRoundaboutExitAngle(circulation)
    } else CarGuidanceMapper.maneuverBuilder(s)
    val maneuver = builder.apply {
        if (!minimal) setIcon(CarIcons.maneuver(s.type))
    }.build()
    val cue = s.cue.ifBlank { s.road.orEmpty() }
    // Une voie sans direction connue : pas de bloc de voies du tout (ni voies, ni image).
    val carLanes = CarLanes.toCar(if (minimal || lanes.size > 7) emptyList() else lanes, s.type)
    return Step.Builder(cue).setManeuver(maneuver).apply {
        s.road?.let { setRoad(it) }
        if (carLanes.isNotEmpty()) {
            carLanes.forEach(::addLane)
            setLanesImage(CarVisuals.lanes(lanes, s.type))
        }
    }.build()
}

internal fun distance(v: CarDistanceValue): Distance = Distance.create(v.value, v.unit)

internal fun destinationEstimate(model: CarGuidanceModel): TravelEstimate =
    TravelEstimate.Builder(distance(CarDistances.remaining(model.remainingDistanceM)), DateTimeWithZone.create(model.etaEpochMs, TimeZone.getDefault()))
        .setRemainingTimeSeconds(model.remainingDurationS.toLong())
        .build()
