package fr.roadly.core.data.hours

import java.time.DayOfWeek
import java.time.LocalTime

/**
 * Lecture d'une règle du sous-ensemble d'`opening_hours` (OSM) compris par l'application : jours facultatifs
 * (« Mo-Fr », « Sa,Su », « Fr-Mo »), puis une ou plusieurs plages « 08:00-20:00 » séparées par des virgules ; « : » facultatif
 * entre les jours et les heures. Logique pure, partagée par les horaires des ZFE et par ceux des lieux.
 */
object OpeningHoursSyntax {
    private val dayNames = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")

    /** Plage horaire ; [to] null = jusqu'à minuit (« 24:00 »). */
    data class TimeRange(val from: LocalTime, val to: LocalTime?) {
        /** Une plage « 00:00-00:00 » couvre toute la journée ; une plage qui finit avant de commencer passe minuit. */
        operator fun contains(t: LocalTime): Boolean = when {
            to == null -> !t.isBefore(from)
            to == from -> true
            to.isAfter(from) -> !t.isBefore(from) && t.isBefore(to)
            else -> !t.isBefore(from) || t.isBefore(to)
        }
    }

    /** Une règle : les jours concernés et leurs plages. */
    data class Rule(val days: Set<DayOfWeek>, val ranges: List<TimeRange>)

    /** Règle « jours plages » ; sans jours, tous les jours. null = règle non comprise. */
    fun parseRule(rule: String): Rule? {
        val cleaned = rule.replace(" : ", " ").replace(Regex("\\s+"), " ").trim()
        val space = cleaned.indexOf(' ')
        val (dayPart, timePart) = if (space > 0 && cleaned[0].isLetter()) cleaned.substring(0, space) to cleaned.substring(space + 1) else "Mo-Su" to cleaned
        val days = parseDays(dayPart) ?: return null
        val ranges = timePart.split(',').map { it.trim() }.map { r ->
            val (a, b) = r.split('-').takeIf { it.size == 2 } ?: return null
            val from = time(a) ?: return null
            val to = if (b.trim() == "24:00") null else (time(b) ?: return null)
            TimeRange(from, to)
        }
        return Rule(days, ranges)
    }

    /** « Mo-Fr », « Sa,Su », « Fr-Mo » (la plage peut passer le dimanche). null = jour inconnu. */
    fun parseDays(s: String): Set<DayOfWeek>? {
        val out = LinkedHashSet<DayOfWeek>()
        for (part in s.split(',')) {
            val ends = part.split('-')
            val a = dayNames.indexOf(ends[0].trim()).takeIf { it >= 0 } ?: return null
            val b = if (ends.size == 2) dayNames.indexOf(ends[1].trim()).takeIf { it >= 0 } ?: return null else a
            var i = a
            while (true) { out += DayOfWeek.of(i + 1); if (i == b) break; i = (i + 1) % 7 }
        }
        return out
    }

    private fun time(s: String): LocalTime? {
        val (h, m) = s.trim().split(':').takeIf { it.size == 2 } ?: return null
        return runCatching { LocalTime.of(h.toInt() % 24, m.toInt()) }.getOrNull()
    }
}
