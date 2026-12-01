package fr.roadly.core.navigation

import kotlin.math.abs

/**
 * Aides de conduite inspirées des GPS du marché (TomTom, Coyote, Waze), calculées localement à chaque position :
 * - **baisse de limitation** annoncée une fois (« Limitation 70. »), confirmée sur [LIMIT_CONFIRM_TICKS] positions pour ignorer un
 *   changement fugace en bordure de carrefour ; jamais pour une hausse ;
 * - **pause** proposée après [BREAK_AFTER_MS] de conduite (recommandation de la Sécurité routière : une pause toutes les deux heures),
 *   puis toutes les [BREAK_REPEAT_MS] ; un arrêt d'au moins [STOP_RESETS_MS] remet le compteur à zéro.
 * Aucune donnée inventée : une limitation inconnue ne déclenche rien.
 */
class DrivingCoach {
    sealed interface Advice {
        data class LimitDropped(val kmh: Int) : Advice
        data object TakeABreak : Advice
    }

    private var announcedLimit: Int? = null
    private var candidate: Int? = null
    private var candidateTicks = 0

    private var drivingSinceMs: Long? = null
    private var stoppedSinceMs: Long? = null
    private var lastBreakAdviceMs: Long? = null

    /** Une position : [limitKmh] = limitation en vigueur (null = inconnue), [speedKmh] = vitesse mesurée. */
    fun update(nowMs: Long, limitKmh: Int?, speedKmh: Double?): List<Advice> {
        val out = ArrayList<Advice>(1)
        limitAdvice(nowMs, limitKmh)?.let(out::add)
        if (breakDue(nowMs, speedKmh)) out += Advice.TakeABreak
        return out
    }

    private fun limitAdvice(now: Long, limit: Int?): Advice? {
        if (limit == null) { candidate = null; candidateTicks = 0; return null }
        if (limit == announcedLimit) { candidate = null; candidateTicks = 0; return null }
        if (limit != candidate) { candidate = limit; candidateTicks = 1 } else candidateTicks++
        if (candidateTicks < LIMIT_CONFIRM_TICKS) return null
        val previous = announcedLimit
        announcedLimit = limit
        candidate = null
        candidateTicks = 0
        // Première limitation connue ou hausse : rien à dire ; baisse : une annonce.
        if (previous == null || limit >= previous) return null
        // Baisse déjà dite en amont ([limitAhead]) il y a peu : pas de redite à l'entrée.
        val told = aheadKmh == limit && aheadAtMs?.let { now - it <= AHEAD_VALID_MS } == true
        return if (told) null else Advice.LimitDropped(limit)
    }

    private var aheadKmh: Int? = null
    private var aheadChangeAtM = 0.0
    private var aheadAtMs: Long? = null

    /**
     * Guidage seulement : baisse lue dans le profil du tracé ([next], à [SpeedLimitChange.distanceM] devant), annoncée une fois
     * [AHEAD_LEAD_S] secondes avant (entre [AHEAD_MIN_M] et [AHEAD_MAX_M]). [currentKmh] = limitation en vigueur, [alongM] =
     * distance parcourue sur le tracé (repère du changement, pour ne pas le redire). Rien pour une hausse, une limitation
     * inconnue, une vitesse inconnue ou inférieure à [AHEAD_MIN_SPEED_KMH], ni à moins de [AHEAD_TOO_CLOSE_M] (l'annonce
     * d'entrée suffit).
     */
    fun limitAhead(nowMs: Long, currentKmh: Int?, next: SpeedLimitChange?, alongM: Double, speedKmh: Double?): LimitAhead? {
        if (currentKmh == null || next == null || next.kmh >= currentKmh) return null
        val speed = speedKmh ?: return null
        if (speed < AHEAD_MIN_SPEED_KMH) return null
        val lead = (speed / 3.6 * AHEAD_LEAD_S).coerceIn(AHEAD_MIN_M, AHEAD_MAX_M)
        if (next.distanceM > lead || next.distanceM < AHEAD_TOO_CLOSE_M) return null
        val changeAtM = alongM + next.distanceM
        if (aheadKmh == next.kmh && abs(changeAtM - aheadChangeAtM) < AHEAD_SAME_CHANGE_M) return null
        aheadKmh = next.kmh
        aheadChangeAtM = changeAtM
        aheadAtMs = nowMs
        return LimitAhead(next.kmh, next.distanceM)
    }

    /** Baisse de limitation à venir sur le tracé : « Dans 200 mètres, limitation 70. » */
    data class LimitAhead(val kmh: Int, val distanceM: Double)

    private fun breakDue(now: Long, speedKmh: Double?): Boolean {
        val moving = (speedKmh ?: 0.0) >= MOVING_KMH
        if (!moving) {
            val since = stoppedSinceMs ?: now.also { stoppedSinceMs = it }
            if (now - since >= STOP_RESETS_MS) { drivingSinceMs = null; lastBreakAdviceMs = null }
            return false
        }
        stoppedSinceMs = null
        val start = drivingSinceMs ?: now.also { drivingSinceMs = it }
        if (now - start < BREAK_AFTER_MS) return false
        val last = lastBreakAdviceMs
        if (last != null && now - last < BREAK_REPEAT_MS) return false
        lastBreakAdviceMs = now
        return true
    }

    companion object {
        const val LIMIT_CONFIRM_TICKS = 2
        const val BREAK_AFTER_MS = 2 * 60 * 60 * 1000L
        const val BREAK_REPEAT_MS = 30 * 60 * 1000L
        const val STOP_RESETS_MS = 15 * 60 * 1000L
        const val MOVING_KMH = 10.0
        /** Préavis d'une baisse sur le tracé : 8 s de trajet, entre 150 m (ville) et 400 m (autoroute). */
        const val AHEAD_LEAD_S = 8.0
        const val AHEAD_MIN_M = 150.0
        const val AHEAD_MAX_M = 400.0
        const val AHEAD_TOO_CLOSE_M = 50.0
        const val AHEAD_MIN_SPEED_KMH = 30.0
        /** Deux lectures du même changement diffèrent de quelques mètres (projection) : en dessous, c'est le même. */
        const val AHEAD_SAME_CHANGE_M = 50.0
        /** Au-delà, le préavis ne vaut plus pour l'annonce d'entrée (zone jamais atteinte après un recalcul). */
        const val AHEAD_VALID_MS = 90_000L
    }
}
