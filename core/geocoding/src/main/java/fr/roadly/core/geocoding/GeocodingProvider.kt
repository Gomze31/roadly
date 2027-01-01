package fr.roadly.core.geocoding

import fr.roadly.core.common.Outcome
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import okhttp3.HttpUrl
import java.net.URLEncoder
import javax.inject.Qualifier

/** Fournisseur de géocodage : recherche directe (texte vers lieux) et inverse (point vers lieu). */
interface GeocodingProvider {
    /** Identifiant stable du fournisseur, repris dans `Place.source`. */
    val id: String
    suspend fun offline(query: String, near: GeoPoint?, limit: Int = 10): List<Place> = emptyList()

    /** Recherche des lieux ; `near` sert de biais de proximité quand le fournisseur le supporte. */
    suspend fun search(query: String, near: GeoPoint?, limit: Int = 10): Outcome<List<Place>>

    /** Géocodage inverse ; `null` dans le succès signifie qu'aucun lieu n'a été trouvé. */
    suspend fun reverse(point: GeoPoint): Outcome<Place?>
}

/** Lieu et emprise au sol (m², 0 pour un simple point) : un hypermarché se reconnaît à sa surface, pas à son nom. */
data class SizedPlace(val place: Place, val areaM2: Double, /** Station, parking, distributeur… d'un établissement, pas l'établissement lui-même. */ val annex: Boolean = false, /** Le lieu est une grande ville (`place=city`). */ val majorCity: Boolean = false, /** Quartier et lieu-dit, pour le tri seulement : « carrefour purpan » désigne un Carrefour dont l'adresse ne dit pas « Purpan ». */ val neighbourhood: String = "")

/** Commune candidate ; [major] : grande ville (`place=city` dans OpenStreetMap), dont le nom désigne souvent toute l'agglomération. */
data class CityCandidate(val place: Place, val major: Boolean)

/**
 * Recherche d'un établissement autour d'une ville : « ikea toulouse » désigne le magasin de Roques, dont l'adresse ne contient pas
 * « Toulouse ». Le fournisseur qui sait le faire trouve la ville, puis cherche l'établissement dans un rayon autour d'elle.
 */
interface CityScopedSearch {
    /** Communes répondant à ce nom, celles proches de [near] favorisées : il y a un Castanet dans le Tarn et un Castanet-Tolosan près de Toulouse. */
    suspend fun cities(name: String, near: GeoPoint?): Outcome<List<CityCandidate>>

    /** Lieux répondant à [query] dans un carré de [radiusKm] autour de [center], les plus proches du centre favorisés. */
    suspend fun searchAround(query: String, center: GeoPoint, radiusKm: Double, limit: Int = 10): Outcome<List<SizedPlace>>

    /** Comme `search`, avec l'emprise de chaque lieu. */
    suspend fun searchSized(query: String, near: GeoPoint?, limit: Int = 10): Outcome<List<SizedPlace>>
}

/** Qualifier Hilt : Base Adresse Nationale. */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class BanGeocoder

/** Qualifier Hilt : Photon (komoot). */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class PhotonGeocoder

/**
 * Ajoute un paramètre de requête encodé façon formulaire (espace = `+`), comme dans les URL de référence
 * des API BAN et Photon. `HttpUrl` encoderait sinon l'espace en `%20` ; les deux formes sont acceptées
 * par les serveurs, mais `+` garde des URL stables et lisibles.
 */
internal fun HttpUrl.Builder.addFormQueryParameter(name: String, value: String): HttpUrl.Builder =
    addEncodedQueryParameter(name, URLEncoder.encode(value, "UTF-8"))

/** Formate une coordonnée pour une requête : jamais de notation scientifique (ex. 5.0E-4 près du méridien de Greenwich). */
internal fun Double.toQueryString(): String = String.format(java.util.Locale.ROOT, "%.6f", this)
