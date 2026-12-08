package fr.roadly.core.navigation

import fr.roadly.core.common.Formatters
import fr.roadly.core.data.repository.AnnouncementTiming
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.RouteProgress
import java.util.Locale
import kotlin.math.max

enum class Tier { FAR, NEAR, NOW }

data class Announcement(val text: String, val tier: Tier, val maneuverIndex: Int)

/** B5 : NOW → URGENT, NEAR → NORMAL, FAR → LOW. */
internal fun Tier.speechPriority(): SpeechPriority = when (this) {
    Tier.NOW -> SpeechPriority.URGENT
    Tier.NEAR -> SpeechPriority.NORMAL
    Tier.FAR -> SpeechPriority.LOW
}

/**
 * Seuils FAR / NEAR (m) par classe de vitesse — spec Phase 2 §2 ; le seuil NOW dépend du temps (B5, `AnnouncementPolicy.nowThresholdM`),
 * sauf [nowM] fixe (trottinette).
 */
internal enum class SpeedClass(val farM: Double, val nearM: Double, val nowM: Double? = null) {
    HIGHWAY(2000.0, 300.0),
    ROAD(600.0, 150.0),
    CITY(300.0, 80.0),
    /** Trottinette (≤ 25 km/h) : annonces plus proches, adaptées aux intersections urbaines. */
    SCOOTER(200.0, 80.0, 20.0);

    companion object {
        fun of(speedKmh: Double?, scooter: Boolean = false): SpeedClass = if (scooter) SCOOTER else when {
            speedKmh == null -> CITY
            speedKmh >= 90.0 -> HIGHWAY
            speedKmh >= 50.0 -> ROAD
            else -> CITY
        }
    }
}

/** Décide quoi annoncer pour la prochaine manœuvre ; pur et sans état (l'anti-répétition est portée par [already]). */
object AnnouncementPolicy {
    /** B5 : « maintenant » à max(40 m, 4 s × vitesse) — 144 m à 130 km/h, jamais sauté entre deux fixes à 1 Hz. */
    internal fun nowThresholdM(speedKmh: Double?): Double =
        max(GuidanceConstants.NOW_MIN_M, GuidanceConstants.NOW_LEAD_S * (speedKmh ?: 0.0) / 3.6)

    /** Distances (m) sous lesquelles chaque palier est dit ; toujours [nowM] ≤ [nearM] ≤ [farM]. */
    internal data class Thresholds(val nowM: Double, val nearM: Double, val farM: Double)

    /**
     * Seuils de la classe de vitesse, multipliés par le réglage « Moment des annonces ». Le « maintenant » ne descend jamais
     * sous son plancher (40 m en voiture, le seuil fixe en trottinette) : « Plus tard » ne peut pas le rendre trop tardif pour
     * agir. [AnnouncementTiming.NORMAL] rend exactement les seuils d'origine.
     */
    internal fun thresholds(speedKmh: Double?, scooter: Boolean = false, timing: AnnouncementTiming = AnnouncementTiming.NORMAL): Thresholds {
        val c = SpeedClass.of(speedKmh, scooter)
        val baseNow = c.nowM ?: nowThresholdM(speedKmh)
        if (timing == AnnouncementTiming.NORMAL) return Thresholds(baseNow, c.nearM, c.farM)
        val now = max(baseNow * timing.factor, minOf(baseNow, GuidanceConstants.NOW_MIN_M))
        val near = max(c.nearM * timing.factor, now)
        return Thresholds(now, near, max(c.farM * timing.factor, near))
    }

    /**
     * [scooter] = paliers trottinette ; [textOverride] (manœuvre, palier, distance) remplace le texte Valhalla quand il
     * renvoie une phrase (p. ex. « Dans 100 mètres, prenez la piste cyclable à droite. »).
     * [sincePreviousManeuverMs] = temps depuis le passage de la manœuvre précédente (null = aucune depuis le départ) : pas de FAR avant 10 s.
     */
    fun next(
        progress: RouteProgress,
        maneuvers: List<Maneuver>,
        speedKmh: Double?,
        already: Set<Pair<Int, Tier>>,
        scooter: Boolean = false,
        textOverride: ((Int, Tier, Double) -> String?)? = null,
        sincePreviousManeuverMs: Long? = null,
        /** Sortie de rond-point au décompte fiable ([RoundaboutVoice.exitGate]) : true = « sortez » maintenant, false = attendre ; null = règle de distance. */
        roundaboutExitGate: Boolean? = null,
        /** Réglage « Moment des annonces » ([thresholds]). */
        timing: AnnouncementTiming = AnnouncementTiming.NORMAL,
    ): Announcement? {
        val k = progress.nextManeuverIndex
        val m = maneuvers.getOrNull(k) ?: return null
        val d = progress.distanceToNextManeuverM
        val t = thresholds(speedKmh, scooter, timing)
        val tier = when {
            roundaboutExitGate == true -> Tier.NOW
            roundaboutExitGate == false -> return null
            d < t.nowM -> Tier.NOW
            d <= t.nearM -> Tier.NEAR
            d <= t.farM -> Tier.FAR
            else -> return null
        }
        // Position extrapolée (GPS perdu) ou fix imprécis (> 30 m, B6) : jamais d'annonce « maintenant ». Le NEAR a déjà été dit ;
        // un NOW faux et précoce serait pire qu'un NOW manquant.
        if (tier == Tier.NOW && (progress.extrapolated || progress.accuracyM > GuidanceConstants.OFF_ROUTE_MAX_ACCURACY_M)) return null
        if (tier == Tier.FAR && sincePreviousManeuverMs != null && sincePreviousManeuverMs < GuidanceConstants.FAR_QUIET_AFTER_MANEUVER_MS) return null
        if (already.any { (i, t) -> i == k && t.ordinal >= tier.ordinal }) return null
        val text = textOverride?.invoke(k, tier, d) ?: when (tier) {
            Tier.NOW -> m.verbalPre ?: m.instruction
            Tier.NEAR, Tier.FAR -> SpokenPhrases.inDistance(d, m.verbalAlert ?: m.verbalPre ?: m.instruction)
        }
        if (text.isBlank()) return null
        return Announcement(if (tier == Tier.FAR) text else chained(text, progress, maneuvers, k), tier, k)
    }

    /** B5 : manœuvre suivante à moins de 200 m → « …, puis … » (sauf la sortie du rond-point qu'on aborde, déjà dite par l'entrée). */
    private fun chained(text: String, progress: RouteProgress, maneuvers: List<Maneuver>, k: Int): String {
        val following = maneuvers.getOrNull(k + 1) ?: return text
        val gap = (progress.distancesToManeuversM.firstOrNull() ?: return text) - progress.distanceToNextManeuverM
        if (gap >= GuidanceConstants.COMBINE_NEXT_MANEUVER_M || following.type == ManeuverType.ROUNDABOUT_EXIT) return text
        val then = (following.verbalPre ?: following.instruction).trim()
        return if (then.isEmpty()) text else SpokenPhrases.then(text, then)
    }
}

/** Phrases prononcées composées par la logique JVM (exception assumée à la règle « strings en ressources »). */
internal object SpokenPhrases {
    const val REROUTING = "Recalcul de l'itinéraire."
    /** Le serveur d'itinéraires ne répond pas : dit une fois par écart, les essais continuent en silence. */
    const val REROUTE_FAILED = "Recalcul impossible pour le moment. Nouvel essai en cours."
    /** Plus de position depuis 10 s : dit une fois par coupure (écran éteint, le badge ne se voit pas). */
    const val GPS_LOST = "Signal GPS perdu."

    /** Entrée en zone de vigilance : jamais de position exacte, seulement la zone et sa limitation si connue. */
    fun vigilanceZone(limitKmh: Int?): String =
        if (limitKmh != null) "Zone de danger, limitation à $limitKmh." else "Zone de danger."

    /** Préavis (réglage) : la zone, jamais l'équipement. */
    fun dangerZoneAhead(meters: Double): String = "Zone de danger dans ${distance(meters)}."

    const val DANGER_ZONE_END = "Fin de zone de danger."

    /** Baisse de limitation confirmée (DrivingCoach). */
    fun limitDrop(kmh: Int): String = "Limitation $kmh."

    /** Baisse de limitation à venir sur le tracé (guidage), dite en amont à la place de [limitDrop]. */
    fun limitDropAhead(meters: Double, kmh: Int): String = "Dans ${distance(meters)}, limitation $kmh."

    /** Deux heures de conduite : recommandation de la Sécurité routière. */
    const val TAKE_A_BREAK = "Vous roulez depuis deux heures. Pensez à faire une pause."

    /** 1.0 : premier portique de péage en flux libre de la course (dit une seule fois). */
    fun freeFlowToll(countryCode: String?): String =
        if (countryCode == "FR") "Péage en flux libre. Pensez à le payer en ligne sous 72 heures."
        else "Péage sans barrière. Vérifiez comment le payer."

    /** Virage serré hors carrefour, détecté sur la géométrie (annoncé une fois, à vitesse de route). */
    fun sharpCurve(rightHand: Boolean): String = "Attention, virage serré à ${if (rightHand) "droite" else "gauche"}."

    /** Ralentisseur (ou série de ralentisseurs) devant. */
    fun speedBump(series: Boolean): String = if (series) "Attention, ralentisseurs." else "Attention, ralentisseur."

    /** Passage à niveau devant (OSM `railway=level_crossing`), annoncé une fois avec sa distance. */
    fun levelCrossing(meters: Double): String = "Passage à niveau dans ${distance(meters)}."

    /** Gare de péage à barrières devant : rappel pour préparer le paiement (annoncé une fois par gare). */
    fun tollBooth(meters: Double): String = "Péage dans ${distance(meters)}. Préparez votre moyen de paiement."

    fun inDistance(meters: Double, instruction: String): String =
        "Dans ${distance(meters)}, ${instruction.replaceFirstChar { it.lowercase(Locale.FRANCE) }}"

    /** « Tournez à droite dans X, puis tournez à gauche dans Y. » */
    fun then(first: String, second: String): String =
        "${first.trimEnd().removeSuffix(".")}, puis ${second.replaceFirstChar { it.lowercase(Locale.FRANCE) }}"

    /** Arrondi partagé avec l'écran (`Formatters.roundManeuverMeters`, B2) ; ≥ 1 km : kilomètres à 0,1 près. */
    fun distance(meters: Double): String {
        val rounded = Formatters.roundManeuverMeters(meters)
        if (rounded < 1000) return "$rounded mètres"
        val km = rounded / 1000.0
        val text = if (km % 1.0 == 0.0) km.toInt().toString() else String.format(Locale.FRANCE, "%.1f", km)
        return "$text ${if (km < 2.0) "kilomètre" else "kilomètres"}"
    }
}
