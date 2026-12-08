package fr.roadly.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fr.roadly.core.geocoding.OpeningStatus
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** Forme de la ligne d'horaires d'une fiche de lieu. */
enum class HoursKind { ALWAYS_OPEN, OPEN_UNTIL, OPEN_UNTIL_DAY, CLOSED_UNTIL, CLOSED_UNTIL_TOMORROW, CLOSED_UNTIL_DAY, CLOSED, RAW }

/** Ligne d'horaires : [time] « 8 h 30 », [day] « lundi », [raw] le texte OSM d'origine quand il n'est pas interprété. */
data class HoursLine(val kind: HoursKind, val time: String? = null, val day: String? = null, val raw: String? = null) {
    /** true = ouvert, false = fermé, null = inconnu (texte d'origine). */
    val open: Boolean? get() = when (kind) {
        HoursKind.ALWAYS_OPEN, HoursKind.OPEN_UNTIL, HoursKind.OPEN_UNTIL_DAY -> true
        HoursKind.RAW -> null
        else -> false
    }
}

/** Mise en mots de l'état d'ouverture. Logique pure. */
object OpeningHoursText {
    /** « 19 h », « 8 h 30 », « minuit ». */
    fun clock(t: LocalTime): String = when {
        t.hour == 0 && t.minute == 0 -> "minuit"
        t.minute == 0 -> "${t.hour} h"
        else -> "${t.hour} h ${t.minute.toString().padStart(2, '0')}"
    }

    fun line(status: OpeningStatus, now: LocalDateTime): HoursLine = when (status) {
        OpeningStatus.AlwaysOpen -> HoursLine(HoursKind.ALWAYS_OPEN)
        is OpeningStatus.Unparsed -> HoursLine(HoursKind.RAW, raw = status.raw)
        is OpeningStatus.Open -> {
            val time = clock(status.closesAt.toLocalTime())
            // Une fermeture dans moins d'un jour se dit sans le jour, même après minuit (« ferme à 2 h »).
            if (Duration.between(now, status.closesAt) < Duration.ofHours(24)) HoursLine(HoursKind.OPEN_UNTIL, time)
            else HoursLine(HoursKind.OPEN_UNTIL_DAY, time, day(status.closesAt))
        }
        is OpeningStatus.Closed -> {
            val at = status.opensAt
            when {
                at == null -> HoursLine(HoursKind.CLOSED)
                at.toLocalDate() == now.toLocalDate() -> HoursLine(HoursKind.CLOSED_UNTIL, clock(at.toLocalTime()))
                at.toLocalDate() == now.toLocalDate().plusDays(1) -> HoursLine(HoursKind.CLOSED_UNTIL_TOMORROW, clock(at.toLocalTime()))
                else -> HoursLine(HoursKind.CLOSED_UNTIL_DAY, clock(at.toLocalTime()), day(at))
            }
        }
    }

    private fun day(at: LocalDateTime): String = at.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.FRENCH)
}

@Composable
internal fun HoursLine.text(): String = when (kind) {
    HoursKind.ALWAYS_OPEN -> stringResource(R.string.place_hours_always)
    HoursKind.OPEN_UNTIL -> stringResource(R.string.place_hours_open_until, time.orEmpty())
    HoursKind.OPEN_UNTIL_DAY -> stringResource(R.string.place_hours_open_until_day, time.orEmpty(), day.orEmpty())
    HoursKind.CLOSED_UNTIL -> stringResource(R.string.place_hours_closed_until, time.orEmpty())
    HoursKind.CLOSED_UNTIL_TOMORROW -> stringResource(R.string.place_hours_closed_until_tomorrow, time.orEmpty())
    HoursKind.CLOSED_UNTIL_DAY -> stringResource(R.string.place_hours_closed_until_day, time.orEmpty(), day.orEmpty())
    HoursKind.CLOSED -> stringResource(R.string.place_hours_closed)
    HoursKind.RAW -> stringResource(R.string.place_hours_raw, raw.orEmpty())
}
