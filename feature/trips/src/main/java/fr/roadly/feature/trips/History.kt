package fr.roadly.feature.trips

import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import java.text.Normalizer
import java.util.Locale

private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")
private fun String.searchKey() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "").replace("œ", "oe").replace(separators, " ").trim()

internal data class HistoryFilter(val query: String = "", val mode: TravelMode? = null, val month: Boolean = false)

internal class HistoryIndex(trips: List<Trip>) {
    private val rows = trips.map { it to it.destinationName.searchKey() }

    fun select(filter: HistoryFilter, monthStart: Long): List<Trip> {
        val tokens = filter.query.searchKey().split(' ')
        return rows.mapNotNull { (trip, key) ->
            trip.takeIf {
                (!filter.month || it.startedAtEpochMs >= monthStart) &&
                    (filter.mode == null || it.travelMode == filter.mode) && tokens.all { word -> word in key }
            }
        }
    }
}
