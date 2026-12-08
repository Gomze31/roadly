package fr.roadly.core.geocoding

import fr.roadly.core.data.hours.OpeningHoursSyntax
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** État d'ouverture d'un lieu à un instant donné, déduit de son étiquette `opening_hours` (OSM). */
sealed interface OpeningStatus {
    /** « 24/7 », ou des plages qui couvrent toute la semaine. */
    data object AlwaysOpen : OpeningStatus

    /** Ouvert ; [closesAt] = prochaine fermeture. */
    data class Open(val closesAt: LocalDateTime) : OpeningStatus

    /** Fermé ; [opensAt] = prochaine ouverture, null si aucune plage d'ouverture n'est déclarée. */
    data class Closed(val opensAt: LocalDateTime?) : OpeningStatus

    /** Syntaxe hors du sous-ensemble compris : le texte d'origine est montré tel quel, sans dire « ouvert » ni « fermé ». */
    data class Unparsed(val raw: String) : OpeningStatus
}

/**
 * Horaires d'un lieu. Sous-ensemble compris : « 24/7 », règles séparées par « ; » faites de jours facultatifs et de plages
 * (« Mo-Fr 08:00-12:00,14:00-19:00 », plage passant minuit « 22:00-02:00 »), et « off » / « closed » sur des jours de la semaine.
 * Une règle remplace les précédentes pour les jours qu'elle nomme (sémantique OSM). Tout le reste — jours fériés (« PH »),
 * dates, mois, semaines, lever du soleil, commentaires, « 08:00+ » — rend [OpeningStatus.Unparsed] : jamais « ouvert » dans le doute.
 * Logique pure ; l'heure d'été n'est pas prise en compte (écart d'une heure possible la nuit du changement).
 */
object OpeningHours {
    /** Longueur maximale du texte d'origine gardé (une étiquette normale tient en quelques dizaines de caractères). */
    const val MAX_RAW = 160
    private const val DAY = 24 * 60
    private const val WEEK = 7 * DAY

    private const val D = "(?:Mo|Tu|We|Th|Fr|Sa|Su)"
    /** Heure « 8:30 » ou « 08:30 » ; jusqu'à 48 h pour les fermetures notées après minuit (« 22:00-26:00 »). */
    private const val T = "(?:[0-3]?\\d|4[0-8]):[0-5]\\d"
    private const val DAYS = "$D(?:-$D)?(?:,$D(?:-$D)?)*"
    private val timeRule = Regex("^(?:$DAYS\\s*:?\\s+)?$T-$T(?:\\s*,\\s*$T-$T)*$")
    private val offRule = Regex("^(?:($DAYS)\\s+)?(?:off|closed)$", RegexOption.IGNORE_CASE)

    /** Texte d'origine nettoyé (espaces, caractères de contrôle) et borné ; null si vide. */
    fun clean(raw: String?): String? =
        raw?.filterNot { it.isISOControl() }?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_RAW)?.trim()?.ifEmpty { null }

    /** État à [at] ; null si le lieu n'a pas d'horaires. */
    fun status(raw: String?, at: LocalDateTime): OpeningStatus? {
        val text = clean(raw) ?: return null
        // Un texte tronqué n'est plus fiable : il est montré tel quel.
        val open = (if ((raw?.trim()?.length ?: 0) > MAX_RAW) null else week(text)) ?: return OpeningStatus.Unparsed(text)
        val now = (at.dayOfWeek.value - 1) * DAY + at.hour * 60 + at.minute
        val base = at.truncatedTo(ChronoUnit.MINUTES)
        // La semaine est répétée avant et après : une plage du dimanche soir se poursuit le lundi matin.
        val merged = merge(open.flatMap { (s, e) -> listOf(s - WEEK to e - WEEK, s to e, s + WEEK to e + WEEK) })
        merged.firstOrNull { (s, e) -> now in s until e }?.let { (_, e) ->
            return if (e - now >= WEEK) OpeningStatus.AlwaysOpen else OpeningStatus.Open(base.plusMinutes((e - now).toLong()))
        }
        val next = merged.filter { it.first > now }.minOfOrNull { it.first } ?: return OpeningStatus.Closed(null)
        return OpeningStatus.Closed(base.plusMinutes((next - now).toLong()))
    }

    /** Plages d'ouverture de la semaine, en minutes depuis lundi 0 h (`fin` exclue, peut dépasser la semaine) ; null = non compris. */
    internal fun week(text: String): List<Pair<Int, Int>>? {
        if (text == "24/7") return listOf(0 to WEEK)
        val rules = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (rules.isEmpty()) return null
        val perDay = arrayOfNulls<List<OpeningHoursSyntax.TimeRange>>(7)
        for (rule in rules) {
            val off = offRule.matchEntire(rule)
            if (off != null) {
                val days = off.groupValues[1].ifEmpty { "Mo-Su" }.let(OpeningHoursSyntax::parseDays) ?: return null
                days.forEach { perDay[it.value - 1] = emptyList() }
                continue
            }
            if (!timeRule.matches(rule)) return null
            val parsed = OpeningHoursSyntax.parseRule(rule) ?: return null
            parsed.days.forEach { perDay[it.value - 1] = parsed.ranges }
        }
        val out = ArrayList<Pair<Int, Int>>()
        for (d in 0 until 7) for (r in perDay[d].orEmpty()) {
            val from = r.from.hour * 60 + r.from.minute
            val to = r.to?.let { it.hour * 60 + it.minute }
            val start = d * DAY + from
            // Fin à minuit, dans la journée, ou le lendemain (plage qui passe minuit ; « 00:00-00:00 » = 24 heures).
            val end = when { to == null -> (d + 1) * DAY; to > from -> d * DAY + to; else -> (d + 1) * DAY + to }
            out += start to end
        }
        return out
    }

    /** Plages triées, celles qui se touchent ou se recouvrent réunies. */
    private fun merge(ranges: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (r in ranges.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.second) out[out.lastIndex] = last.first to maxOf(last.second, r.second) else out += r
        }
        return out
    }
}
