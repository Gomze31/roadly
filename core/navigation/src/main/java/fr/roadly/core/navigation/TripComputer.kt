package fr.roadly.core.navigation

import fr.roadly.core.model.LocationFix
import kotlin.math.abs

/**
 * Relevé de l'ordinateur de bord. Tout vient des fixes GPS : une valeur que le GPS ne permet pas d'établir reste null
 * (affichée « — »), jamais remplacée par une valeur inventée.
 */
data class TripStats(
    val distanceM: Double = 0.0,
    /** Temps passé à 3 km/h ou plus. */
    val movingMs: Long = 0L,
    /** Temps passé sous 3 km/h. */
    val stoppedMs: Long = 0L,
    /** Vitesse maximale filtrée ; null tant qu'aucune vitesse n'a été confirmée par deux fixes cohérents. */
    val maxSpeedKmh: Double? = null,
    /** Altitude du dernier fix ; null si le fix n'en donne pas ou si sa précision verticale dépasse 15 m. */
    val altitudeM: Double? = null,
    /** Dénivelé positif lissé (hystérésis de 5 m) ; null tant qu'aucune altitude utilisable n'a été reçue en roulant. */
    val elevationGainM: Double? = null,
    /** Arrêts de 10 s ou plus suivis d'un redémarrage (l'arrêt final n'en est pas un). */
    val stops: Int = 0,
    val harshBrakings: Int = 0,
    val harshAccelerations: Int = 0,
    /** Temps pendant lequel l'accélération a pu être mesurée (vitesse GPS fiable, au moins un fix par seconde). */
    val harshObservedMs: Long = 0L,
) {
    val durationMs: Long get() = movingMs + stoppedMs

    /** Moyenne en roulant (hors arrêts) ; null avant [MIN_AVERAGE_MS] de roulage. */
    val averageMovingKmh: Double?
        get() = if (movingMs >= MIN_AVERAGE_MS && distanceM > 0.0) distanceM / (movingMs / 1000.0) * 3.6 else null

    /** Vrai si l'accélération a été mesurée pendant au moins la moitié du roulage : sinon le décompte ne veut rien dire. */
    val harshMeasured: Boolean get() = movingMs >= MIN_HARSH_MOVING_MS && harshObservedMs * 2 >= movingMs

    /** Freinages appuyés et accélérations vives pour 100 km ; null si non mesurés ou sur moins de [MIN_RATE_DISTANCE_M]. */
    val harshPer100Km: Double?
        get() = if (harshMeasured && distanceM >= MIN_RATE_DISTANCE_M) (harshBrakings + harshAccelerations) * 100_000.0 / distanceM else null

    companion object {
        const val MIN_AVERAGE_MS = 10_000L
        const val MIN_HARSH_MOVING_MS = 60_000L
        const val MIN_RATE_DISTANCE_M = 10_000.0
    }
}

/** Résumé d'un trajet terminé (ou en cours), gardé en mémoire seulement. */
data class TripSummary(val startedAtMs: Long, val endedAtMs: Long, val stats: TripStats)

/**
 * Ordinateur de bord : classe pure nourrie des fixes GPS, dans l'ordre. Non synchronisée : un seul fil à la fois.
 *
 * - Fix imprécis (plus de [MAX_ACCURACY_M]) : ignoré ; le temps qu'il couvre est compté avec le fix retenu suivant.
 * - Saut de position impossible (plus de [MAX_PLAUSIBLE_MPS] entre deux fixes) : ignoré ; au [MAX_JUMPS]ᵉ de suite, c'est le
 *   point de départ qui était faux : on repart du fix courant sans compter la distance.
 * - Vitesse maximale : vitesse GPS dont la précision est connue bonne, confirmée par le fix précédent (pas d'accélération
 *   impossible entre les deux).
 * - Conduite souple : dérivée de la vitesse GPS, seulement entre deux fixes rapprochés (≤ [HARSH_MAX_DT_MS]) à vitesse fiable ;
 *   un freinage ≤ [HARSH_BRAKE_MPS2] ou une accélération ≥ [HARSH_ACCEL_MPS2] compte une fois s'il dure [HARSH_SUSTAIN_MS].
 */
class TripComputer {
    private var anchor: LocationFix? = null
    private var jumps = 0
    private var distanceM = 0.0
    private var movingMs = 0L
    private var stoppedMs = 0L

    private var hasMoved = false
    private var stopRunMs = 0L
    private var stops = 0

    private var maxMps: Double? = null
    private var lastSpeedMps: Double? = null
    private var lastSpeedAtMs = 0L

    private var altitudeM: Double? = null
    private var smoothedAltM: Double? = null
    private var referenceAltM: Double? = null
    private var gainM: Double? = null

    private var harshSpeedMps: Double? = null
    private var harshAtMs = 0L
    private var brakeRunMs = 0L
    private var brakeCounted = false
    private var accelRunMs = 0L
    private var accelCounted = false
    private var brakings = 0
    private var accelerations = 0
    private var harshObservedMs = 0L

    fun stats() = TripStats(
        distanceM, movingMs, stoppedMs, maxMps?.let { it * 3.6 }, altitudeM, gainM, stops, brakings, accelerations, harshObservedMs,
    )

    fun update(fix: LocationFix): TripStats {
        if (!fix.accuracyM.isFinite() || fix.accuracyM > MAX_ACCURACY_M) { breakHarshRun(); return stats() }
        val t = fix.durationBaseMs
        val prev = anchor
        if (prev == null) {
            anchor = fix
            speedSample(fix, t)
            harshSample(fix, t)
            altitude(fix, moving = false)
            return stats()
        }
        val dt = t - prev.durationBaseMs
        if (dt <= 0L) return stats()
        val d = prev.point.distanceTo(fix.point)
        val derivedMps = d / (dt / 1000.0)
        val reported = fix.speedMps?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 }
        if (derivedMps > MAX_PLAUSIBLE_MPS) {
            breakHarshRun()
            if (++jumps < MAX_JUMPS) return stats()
            // Trois sauts de suite : l'ancre était le point aberrant. Le temps écoulé est compté, la distance non.
            jumps = 0
            anchor = fix
            lastSpeedMps = null
            addTime(dt, moving = (reported ?: 0.0) >= STOPPED_BELOW_MPS)
            altitude(fix, moving = false)
            return stats()
        }
        jumps = 0
        // Sans vitesse GPS, un déplacement plus petit que l'incertitude de position n'est pas un mouvement : on attend.
        if (reported == null && d < fix.accuracyM && dt < NO_SPEED_WAIT_MS) return stats()
        anchor = fix
        val moving = (reported ?: derivedMps) >= STOPPED_BELOW_MPS
        if (moving) distanceM += d
        addTime(dt, moving)
        speedSample(fix, t)
        harshSample(fix, t)
        altitude(fix, moving)
        return stats()
    }

    private fun addTime(dt: Long, moving: Boolean) {
        if (moving) {
            movingMs += dt
            if (hasMoved && stopRunMs >= MIN_STOP_MS) stops++
            stopRunMs = 0L
            hasMoved = true
        } else {
            stoppedMs += dt
            stopRunMs += dt
        }
    }

    private fun speedSample(fix: LocationFix, t: Long) {
        val s = fix.speedMps?.toDouble() ?: return
        if (!s.isFinite() || s < 0.0 || s > MAX_PLAUSIBLE_MPS) return
        val acc = fix.speedAccuracyMps
        if (acc != null && (!acc.isFinite() || acc > MAX_SPEED_ACCURACY_MPS)) return
        val last = lastSpeedMps
        val dt = t - lastSpeedAtMs
        if (last != null && dt in 1..SPEED_CONFIRM_WINDOW_MS) {
            val a = (s - last) / (dt / 1000.0)
            // Accélération impossible pour un véhicule : valeur aberrante, ni retenue ni prise comme référence.
            if (a > MAX_PLAUSIBLE_ACCEL_MPS2 || a < -MAX_PLAUSIBLE_BRAKE_MPS2) return
            if (s > (maxMps ?: -1.0)) maxMps = s
        }
        lastSpeedMps = s
        lastSpeedAtMs = t
    }

    private fun altitude(fix: LocationFix, moving: Boolean) {
        val a = fix.altitudeM?.takeIf { it.isFinite() && it in MIN_ALTITUDE_M..MAX_ALTITUDE_M }
        val vAcc = fix.verticalAccuracyM
        val usable = a != null && (vAcc == null || (vAcc.isFinite() && vAcc <= MAX_VERTICAL_ACCURACY_M))
        altitudeM = if (usable) a else null
        // À l'arrêt, l'altitude GPS dérive : elle ne compte pas dans le dénivelé.
        if (a == null || !usable || !moving) return
        val smoothed = smoothedAltM?.let { it + ALTITUDE_SMOOTHING * (a - it) } ?: a
        smoothedAltM = smoothed
        val reference = referenceAltM
        when {
            reference == null -> { referenceAltM = smoothed; gainM = 0.0 }
            smoothed - reference >= ELEVATION_HYSTERESIS_M -> { gainM = (gainM ?: 0.0) + (smoothed - reference); referenceAltM = smoothed }
            reference - smoothed >= ELEVATION_HYSTERESIS_M -> referenceAltM = smoothed
        }
    }

    private fun harshSample(fix: LocationFix, t: Long) {
        val s = fix.speedMps?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 }
        val acc = fix.speedAccuracyMps
        if (s == null || (acc != null && (!acc.isFinite() || acc > HARSH_MAX_SPEED_ACCURACY_MPS))) { breakHarshRun(); return }
        val previous = harshSpeedMps
        val dt = t - harshAtMs
        harshSpeedMps = s
        harshAtMs = t
        if (previous == null) return
        if (dt !in 1..HARSH_MAX_DT_MS) { endRuns(); return }
        val a = (s - previous) / (dt / 1000.0)
        if (abs(a) > HARSH_GLITCH_MPS2) { endRuns(); return }
        harshObservedMs += dt
        if (a <= HARSH_BRAKE_MPS2) {
            brakeRunMs += dt
            if (!brakeCounted && brakeRunMs >= HARSH_SUSTAIN_MS) { brakings++; brakeCounted = true }
        } else { brakeRunMs = 0L; brakeCounted = false }
        if (a >= HARSH_ACCEL_MPS2) {
            accelRunMs += dt
            if (!accelCounted && accelRunMs >= HARSH_SUSTAIN_MS) { accelerations++; accelCounted = true }
        } else { accelRunMs = 0L; accelCounted = false }
    }

    /** Mesure interrompue (fix rejeté, vitesse absente ou douteuse) : la série en cours ne peut plus atteindre la durée requise. */
    private fun breakHarshRun() { harshSpeedMps = null; endRuns() }

    private fun endRuns() { brakeRunMs = 0L; brakeCounted = false; accelRunMs = 0L; accelCounted = false }

    companion object {
        /** Sous 3 km/h : à l'arrêt. */
        const val STOPPED_BELOW_MPS = 3.0 / 3.6
        const val MAX_ACCURACY_M = 30f
        /** 324 km/h : au-delà, la position a sauté. */
        const val MAX_PLAUSIBLE_MPS = 90.0
        const val MAX_JUMPS = 3
        const val NO_SPEED_WAIT_MS = 10_000L
        const val MIN_STOP_MS = 10_000L

        const val MAX_SPEED_ACCURACY_MPS = 2.0f
        const val SPEED_CONFIRM_WINDOW_MS = 5_000L
        const val MAX_PLAUSIBLE_ACCEL_MPS2 = 7.0
        const val MAX_PLAUSIBLE_BRAKE_MPS2 = 12.0

        const val MAX_VERTICAL_ACCURACY_M = 15f
        const val MIN_ALTITUDE_M = -500.0
        const val MAX_ALTITUDE_M = 9_000.0
        const val ALTITUDE_SMOOTHING = 0.25
        const val ELEVATION_HYSTERESIS_M = 5.0

        const val HARSH_BRAKE_MPS2 = -3.0
        const val HARSH_ACCEL_MPS2 = 2.5
        const val HARSH_SUSTAIN_MS = 1_000L
        /** Au moins un fix par seconde, avec une marge pour l'irrégularité des fixes. */
        const val HARSH_MAX_DT_MS = 1_250L
        const val HARSH_MAX_SPEED_ACCURACY_MPS = 1.5f
        /** Au-delà de 1,2 g, ce n'est pas un freinage mais une vitesse GPS aberrante. */
        const val HARSH_GLITCH_MPS2 = 12.0
    }
}
