package fr.roadly.core.routing

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Borne candidate d'un plan de recharge : [alongM] le long du tracé (même échelle que [EvEnergyProfile.totalM]), [detourM]
 * aller-retour estimé pour la rejoindre, [outOfService] = tous ses points de charge sont publiés hors service.
 */
data class ChargeCandidate(val id: String, val name: String, val alongM: Double, val maxKw: Int, val detourM: Double = 0.0, val outOfService: Boolean = false)

/**
 * Arrêt d'un plan : charge estimée en arrivant à la borne ([arrivalPct]), charge visée ([targetPct]), énergie ajoutée, puissance
 * retenue ([powerKw] = borne plafonnée par le véhicule) et durée estimée ([minutes], à afficher avec « ≈ »).
 */
data class ChargeStop(val candidate: ChargeCandidate, val arrivalPct: Int, val targetPct: Int, val addedKwh: Double, val powerKw: Double, val minutes: Int)

sealed interface ChargePlan {
    /** La charge estimée à l'arrivée respecte déjà la réserve. */
    data object NotNeeded : ChargePlan
    /** Arrêts dans l'ordre du trajet ; [arrivalPct] = charge estimée à destination en suivant le plan. */
    data class Stops(val stops: List<ChargeStop>, val arrivalPct: Int) : ChargePlan {
        val totalMinutes: Int get() = stops.sumOf { it.minutes }
    }
    /** Aucune suite de bornes connues ne permet d'arriver sans passer sous la réserve. */
    data object Infeasible : ChargePlan
}

/**
 * Plan de recharge d'un véhicule électrique sur un tracé, parmi les bornes rapides déjà trouvées le long de celui-ci.
 *
 * Glouton : rouler aussi loin que la réserve le permet, puis s'arrêter à la borne la plus puissante parmi celles des
 * [POWER_WINDOW_M] derniers mètres atteignables (à puissance égale, la plus lointaine). Recharge jusqu'à [TARGET_PCT] % ;
 * au dernier arrêt, seulement ce qu'il faut pour arriver avec la réserve + [LAST_STOP_MARGIN_PCT] % (sans dépasser
 * [TARGET_PCT] %). Si préférer la puissance coûte un arrêt de plus que « toujours la plus lointaine », c'est ce second plan
 * (le plus court) qui est rendu. Les bornes hors service sont ignorées. Rien n'est inventé : sans suite de bornes possible,
 * [ChargePlan.Infeasible].
 *
 * Estimation : la durée suppose la puissance retenue constante (pas de courbe de charge, pas d'attente), et le détour compte à
 * consommation nominale.
 */
object ChargePlanner {
    /** Réserve à ne jamais entamer (%), au fil du trajet comme à l'arrivée. */
    const val RESERVE_PCT = 10
    /** Charge visée à chaque arrêt (%) : au-delà, la charge rapide ralentit fortement. */
    const val TARGET_PCT = 80
    const val LAST_STOP_MARGIN_PCT = 5
    /** Puissance acceptée par le véhicule quand le profil ne la connaît pas : valeur prudente. */
    const val DEFAULT_VEHICLE_MAX_KW = 100.0
    const val POWER_WINDOW_M = 25_000.0
    private const val EPS = 1e-6

    /** null = données inexploitables (batterie, consommation ou charge absurdes) : aucune estimation. */
    fun plan(
        profile: EvEnergyProfile,
        consumptionKwhPer100: Double,
        batteryKwh: Double,
        startPct: Int,
        chargers: List<ChargeCandidate>,
        vehicleMaxKw: Double? = null,
        reservePct: Int = RESERVE_PCT,
    ): ChargePlan? {
        if (!batteryKwh.isFinite() || batteryKwh <= 0.0 || !consumptionKwhPer100.isFinite() || consumptionKwhPer100 <= 0.0) return null
        if (startPct !in 0..100 || reservePct !in 0 until TARGET_PCT) return null
        val vehicleKw = vehicleMaxKw?.takeIf { it.isFinite() && it > 0.0 } ?: DEFAULT_VEHICLE_MAX_KW
        val start = batteryKwh * startPct / 100.0
        val reserve = batteryKwh * reservePct / 100.0
        if (start - profile.totalKwh >= reserve - EPS) return ChargePlan.NotNeeded
        val usable = chargers.asSequence()
            .filter { !it.outOfService && it.maxKw > 0 && it.alongM.isFinite() && it.alongM > 0.0 && it.alongM < profile.totalM && it.detourM.isFinite() && it.detourM >= 0.0 }
            .distinctBy { it.id }
            .sortedBy { it.alongM }
            .toList()
        val sim = Simulation(profile, consumptionKwhPer100, batteryKwh, start, reserve, reservePct, vehicleKw, usable)
        val powerFirst = sim.run(POWER_WINDOW_M)
        val furthestFirst = sim.run(0.0)
        return when {
            powerFirst != null && (furthestFirst == null || powerFirst.stops.size <= furthestFirst.stops.size) -> powerFirst
            furthestFirst != null -> furthestFirst
            else -> ChargePlan.Infeasible
        }
    }

    private class Simulation(
        val profile: EvEnergyProfile, val consumption: Double, val battery: Double, val start: Double, val reserve: Double,
        val reservePct: Int, val vehicleKw: Double, val usable: List<ChargeCandidate>,
    ) {
        /** Énergie d'un demi-détour (aller, ou retour au tracé). */
        private fun half(c: ChargeCandidate) = c.detourM / 2 / 100_000.0 * consumption
        private fun power(c: ChargeCandidate) = minOf(c.maxKw.toDouble(), vehicleKw)

        fun run(windowM: Double): ChargePlan.Stops? {
            val target = battery * TARGET_PCT / 100.0
            var pos = 0.0
            var energy = start
            val stops = ArrayList<ChargeStop>()
            // Chaque arrêt avance le long du tracé : au plus un arrêt par borne.
            repeat(usable.size + 1) {
                val toEnd = profile.totalKwh - profile.kwhAt(pos)
                if (energy - toEnd >= reserve - EPS) return ChargePlan.Stops(stops, pct(energy - toEnd))
                fun at(c: ChargeCandidate) = energy - (profile.kwhAt(c.alongM) - profile.kwhAt(pos)) - half(c)
                // Atteignable sans entamer la réserve, et utile (on y arrive sous la charge visée).
                val reachable = usable.filter { it.alongM > pos + 1.0 && at(it) >= reserve - EPS && at(it) < target - EPS }
                val furthest = reachable.lastOrNull() ?: return null
                val pick = reachable.filter { it.alongM >= furthest.alongM - windowM }.maxWith(compareBy<ChargeCandidate>({ power(it) }, { it.alongM }))
                val arrival = at(pick)
                val needToEnd = profile.totalKwh - profile.kwhAt(pick.alongM) + half(pick)
                // Dernier arrêt (la charge visée suffit pour finir) : seulement de quoi arriver avec la réserve et sa marge.
                val goal = if (target - needToEnd >= reserve - EPS) minOf(target, needToEnd + battery * (reservePct + LAST_STOP_MARGIN_PCT) / 100.0) else target
                val added = goal - arrival
                // Arrondis prudents : charge à l'arrivée vers le bas, durée vers le haut.
                stops += ChargeStop(pick, floor(arrival / battery * 100 + EPS).toInt(), pct(goal), added, power(pick), ceil(added / power(pick) * 60 - EPS).toInt().coerceAtLeast(1))
                energy = goal - half(pick)
                pos = pick.alongM
            }
            return null
        }

        private fun pct(kwh: Double) = (kwh / battery * 100).roundToInt()
    }
}
