package fr.roadly.feature.car

import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import java.text.Normalizer
import java.util.Locale

/** Correspondance stricte, sans choisir le premier homonyme ni remplacer un numéro par la rue. */
internal object CarDestination {
    private val marks = Regex("""\p{M}+""")
    private val separator = Regex("""[^a-z0-9]+""")
    private val ignored = setOf("a", "de", "la", "le", "des", "du", "l", "d", "france", "les")
    private val short = mapOf("av" to "avenue", "bd" to "boulevard", "rte" to "route", "st" to "saint", "ste" to "sainte")

    fun normalize(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(marks, "").replace(separator, " ").trim()

    // Les requêtes NAVIGATE contiennent parfois toute la phrase, y compris le nom du GPS.
    private val request = Regex("""^(?:s'il te plaît[, ]+)?(?:lance (?:un itinéraire|le guidage|la navigation) (?:vers|pour)|va (?:à|au|vers)|navigue(?:r)? (?:à|au|vers|jusqu['’]à)|emm[eè]ne[- ]moi (?:à|au|vers)|conduis[- ]moi (?:à|au|vers)|guide[- ]moi (?:à|au|vers)|itinéraire (?:vers|pour))\s+""", RegexOption.IGNORE_CASE)
    private val appSuffix = Regex("""\s+(?:avec|dans|sur) roadly[.!]?$""", RegexOption.IGNORE_CASE)
    fun spoken(text: String): String {
        val raw = text.trim().replace(Regex("""^(?:(?:ok|hey) (?:google|gemini)[, ]+)?(?:roadly[, ]+)?""", RegexOption.IGNORE_CASE), "")
        val destination = raw.replace(appSuffix, "").replace(request, "").trim().trimEnd('.', '!', '?')
        return destination.ifBlank { text.trim() }
    }

    private val constraints = Regex("""[, ]+(?:et )?sans (?:les? )?(péages?|peages?|autoroutes?|ferr(?:y|ies))$""", RegexOption.IGNORE_CASE)
    private val civic = Regex("""^([\p{L}-]+) (rue|avenue|boulevard|route|place|chemin|allée|impasse|quai) (.+)$""", RegexOption.IGNORE_CASE)
    private val units = listOf("zero","un","deux","trois","quatre","cinq","six","sept","huit","neuf",
        "dix","onze","douze","treize","quatorze","quinze","seize","dix-sept","dix-huit","dix-neuf","vingt")

    fun address(text: String): Pair<String, String> {
        var query = spoken(text)
        var avoid = ""
        while (true) {
            val suffix = constraints.find(query) ?: break
            if (suffix.range.first < 2) break
            avoid += when (suffix.groupValues[1].first().lowercaseChar()) {
                'p' -> "t"
                'a' -> "h"
                else -> "f"
            }
            query = query.take(suffix.range.first).trim()
        }
        val m = civic.matchEntire(query)
        if (m != null) {
            val number = units.indexOf(m.groupValues[1].lowercase(Locale.ROOT))
            if (number > 0) query = "$number " + query.substringAfter(' ')
        }
        return query to avoid
    }

    private val stopRequest = Regex("""^(?:ajoute|ajouter) (?:un arrêt|une étape) (?:à|au|vers|chez) (.+)$""", RegexOption.IGNORE_CASE)
    fun stop(text: String) = stopRequest.matchEntire(spoken(text))?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    fun control(text: String) = when (normalize(text)) {
        "arrete la navigation", "arrete le guidage" -> "exit_navigation"
        "evite les peages", "eviter les peages", "sans peage" -> "avoid_tolls"
        "evite les autoroutes", "sans autoroute" -> "avoid_highways"
        "evite les ferries" -> "avoid_ferries"
        "affiche le trajet complet", "affiche moi le trajet complet", "vue d ensemble" -> "route_overview"
        else -> null
    }

    private fun words(text: String) = normalize(text).split(" ").filter { it.isNotBlank() && it !in ignored }
        .map { short[it] ?: it }.toSet()

    fun resolve(query: String, places: List<Place>): Place? {
        val wanted = words(query)
        if (wanted.isEmpty() || wanted.none { word -> word.any(Char::isLetter) }) return null
        val number = wanted.firstOrNull { it.matches(Regex("""\d{1,4}[a-z]?""")) }
        val matches = places.filter { p ->
            val name = words(p.name)
            val all = name + words(p.address.orEmpty())
            all.containsAll(wanted) && name.isNotEmpty() &&
                (number == null || number in name && p.kind == PlaceKind.ADDRESS) &&
                name.all { it in wanted }
        }
        val best = matches.firstOrNull() ?: return null
        return best.takeIf { matches.all { it.point.distanceTo(best.point) < 35.0 } }
    }
}

internal enum class WheelCommand { MUTE, UNMUTE, DELAY, DETOUR, PARKING, FUEL }

internal fun wheelCommand(query: String): WheelCommand? = when (query) {
    "coupe le son", "coupe la voix", "desactive le guidage vocal" -> WheelCommand.MUTE
    "remets le son", "active le guidage vocal", "reactive le son" -> WheelCommand.UNMUTE
    "quel retard", "combien de temps je vais perdre", "quel est le retard", "etat du trafic" -> WheelCommand.DELAY
    "evite les bouchons", "cherche un detour", "evite le trafic" -> WheelCommand.DETOUR
    "trouve moi un parking a destination", "parking a destination", "parking a l arrivee",
    "trouve moi un parking pres de ma destination" -> WheelCommand.PARKING
    "trouve moi une station moins chere", "station la moins chere", "station service la moins chere",
    "trouve une station moins chere" -> WheelCommand.FUEL
    else -> null
}
