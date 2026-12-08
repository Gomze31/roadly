package fr.roadly.core.geocoding

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.data.network.OverpassGate
import fr.roadly.core.model.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Détails d'un lieu lus dans ses étiquettes OpenStreetMap : horaires (texte `opening_hours` d'origine, voir [OpeningHours]),
 * téléphone et site web. Chaque champ est null quand l'étiquette manque ou n'est pas exploitable — rien n'est inventé.
 */
data class PlaceDetails(val openingHours: String? = null, val phone: String? = null, val website: String? = null) {
    val isEmpty: Boolean get() = openingHours == null && phone == null && website == null
}

/** Détails d'un lieu ; null = lieu sans objet OSM connu, ou source indisponible (l'écran n'affiche alors rien de plus). */
interface PlaceDetailsProvider {
    suspend fun details(place: Place): PlaceDetails?
}

/** Objet OSM d'un lieu rendu par Photon : l'identifiant du lieu est « photon:N123 » (N nœud, W voie, R relation). */
data class OsmRef(val type: String, val id: Long) {
    companion object {
        private val pattern = Regex("^photon:([NWR])(\\d{1,18})$")
        private val types = mapOf("N" to "node", "W" to "way", "R" to "relation")

        fun of(placeId: String): OsmRef? = pattern.matchEntire(placeId)?.let { m ->
            val id = m.groupValues[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
            OsmRef(types.getValue(m.groupValues[1]), id)
        }
    }
}

/** Lecture et validation des étiquettes OSM utiles à la fiche d'un lieu. Logique pure. */
object PlaceTags {
    private const val MAX_BODY_CHARS = 200_000
    private const val MAX_URL_CHARS = 300
    private val phonePattern = Regex("^\\+?[0-9 .()/-]{3,28}$")

    /** `[out:json]` : étiquettes du seul objet demandé, sans géométrie. */
    fun query(ref: OsmRef): String = "[out:json][timeout:10];${ref.type}(${ref.id});out tags;"

    /** Détails du premier élément de la réponse Overpass ; null si la réponse n'est pas lisible. */
    fun parse(json: Json, body: String): PlaceDetails? {
        if (body.length > MAX_BODY_CHARS) return null
        return runCatching {
            val elements = json.parseToJsonElement(body).jsonObject["elements"] as? JsonArray ?: return null
            val tags = (elements.firstOrNull() as? JsonObject)?.get("tags") as? JsonObject ?: return PlaceDetails()
            fun tag(name: String): String? = (tags[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            PlaceDetails(
                openingHours = OpeningHours.clean(tag("opening_hours")),
                phone = phone(tag("phone")) ?: phone(tag("contact:phone")),
                website = website(tag("website")) ?: website(tag("contact:website")),
            )
        }.getOrNull()
    }

    /** Premier numéro de l'étiquette, s'il ne contient que des chiffres et des séparateurs usuels (3 à 15 chiffres). */
    fun phone(raw: String?): String? {
        val first = raw?.split(';')?.firstOrNull()?.trim()?.replace(Regex("\\s+"), " ") ?: return null
        if (!phonePattern.matches(first)) return null
        return first.takeIf { it.count(Char::isDigit) in 3..15 }
    }

    /**
     * Adresse web en `https` seulement : une adresse sans schéma ou en `http` est ouverte en `https`, tout autre schéma
     * (`javascript:`, `intent:`, `file:`…) est refusé, comme une adresse avec identifiants ou sans nom de domaine.
     */
    fun website(raw: String?): String? {
        val first = raw?.split(';')?.firstOrNull()?.trim() ?: return null
        if (first.isEmpty() || first.length > MAX_URL_CHARS || first.any { it.isWhitespace() || it.isISOControl() }) return null
        val candidate = when {
            first.startsWith("https://", ignoreCase = true) -> first
            first.startsWith("http://", ignoreCase = true) -> "https://" + first.substring("http://".length)
            first.contains(':') && !first.substringBefore(':').contains('.') -> return null
            first.contains("://") -> return null
            else -> "https://$first"
        }
        val url = candidate.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || !url.host.contains('.')) return null
        return url.toString()
    }
}

/**
 * Étiquettes d'un lieu par une requête Overpass sur son identifiant OSM, à l'ouverture de sa fiche. L'instance publique
 * n'est pas un serveur d'application : les requêtes passent par la porte commune [OverpassGate] (une à la fois, retrait
 * après un refus), sans nouvelle tentative, et chaque lieu lu est gardé en mémoire. Tout échec rend null, sans message.
 */
@Singleton
class OverpassPlaceDetailsProvider @Inject constructor(
    private val api: ApiClient,
    private val config: ProviderConfigRepository,
    private val json: Json,
    private val gate: OverpassGate,
) : PlaceDetailsProvider {
    private val mutex = Mutex()
    private val cache = object : LinkedHashMap<String, PlaceDetails>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaceDetails>?) = size > MAX_CACHED
    }

    override suspend fun details(place: Place): PlaceDetails? {
        val ref = OsmRef.of(place.id) ?: return null
        mutex.withLock { cache[place.id] }?.let { return it }
        return try {
            gate.withTurn {
                // Un appelant qui attendait son tour relit ce que le précédent vient d'obtenir.
                mutex.withLock { cache[place.id] }?.let { return@withTurn it }
                val base = config.config.first().overpassBaseUrl
                val url = "${base.trimEnd('/')}/interpreter".toHttpUrlOrNull() ?: return@withTurn null
                val body = when (val r = call { api.postForm(url, mapOf("data" to PlaceTags.query(ref)), retryRateLimited = false) }) {
                    is Outcome.Success -> r.value
                    is Outcome.Failure -> return@withTurn null
                }
                PlaceTags.parse(json, body)?.also { d -> mutex.withLock { cache[place.id] = d } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val MAX_CACHED = 64
    }
}
