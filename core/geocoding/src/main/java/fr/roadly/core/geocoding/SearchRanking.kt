package fr.roadly.core.geocoding

import fr.roadly.core.model.Place
import java.text.Normalizer

/**
 * Ordre des résultats fusionnés d'une recherche. Les adresses (BAN) passaient toujours avant les lieux (Photon) : pour
 * « carrefour labege », dix rues qui ne contenaient qu'un des deux mots précédaient le Carrefour de Labège. Ce qui répond à toute
 * la saisie passe maintenant devant, quel que soit le fournisseur ; à égalité, l'ordre reçu est gardé (adresses d'abord).
 */
internal object SearchRanking {
    /** Minuscules, sans accents ni ponctuation : « Labège » et « labege » se valent. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun words(text: String): List<String> = normalize(text).split(' ').filter { it.isNotEmpty() }

    /**
     * Trie [places] pour la saisie [query] :
     * 1. d'abord les lieux dont le nom et l'adresse contiennent le plus de mots de la saisie (un mot en cours de frappe compte dès
     *    qu'il commence un mot du lieu) ;
     * 2. puis ceux dont le nom tient tout entier dans la saisie : « Carrefour » avant « Rue du Carrefour » pour « carrefour labege ».
     * Le tri est stable : le reste de l'ordre vient des fournisseurs.
     */
    fun rank(query: String, places: List<Place>): List<Place> {
        val asked = words(query)
        if (asked.isEmpty() || places.size < 2) return places
        return places.sortedWith(
            compareByDescending<Place> { matched(asked, it) }.thenByDescending { nameWithinQuery(asked, it) },
        )
    }

    /** Nombre de mots de la saisie retrouvés dans le nom ou l'adresse du lieu. */
    internal fun matched(asked: List<String>, place: Place): Int {
        val found = words(place.name + " " + place.address.orEmpty())
        return asked.count { a -> found.any { it.startsWith(a) } }
    }

    /** Le nom du lieu ne contient aucun mot étranger à la saisie (les mots d'une lettre sont ignorés). */
    internal fun nameWithinQuery(asked: List<String>, place: Place): Boolean {
        val name = words(place.name).filter { it.length > 1 }
        return name.isNotEmpty() && name.all { n -> asked.any { a -> n.startsWith(a) } }
    }
}

/** Nature d'un lieu OpenStreetMap en clair, pour distinguer dans la liste deux résultats du même nom (supermarché, station…). */
internal object PlaceCategory {
    fun label(osmKey: String?, osmValue: String?): String? = LABELS["$osmKey/$osmValue"] ?: KEY_LABELS[osmKey]

    private val LABELS = mapOf(
        "shop/supermarket" to "Supermarché", "shop/convenience" to "Épicerie", "shop/mall" to "Centre commercial", "shop/bakery" to "Boulangerie",
        "shop/doityourself" to "Bricolage", "shop/clothes" to "Vêtements", "shop/travel_agency" to "Agence de voyages", "shop/gas" to "Gaz en bouteille",
        "shop/car" to "Concession automobile", "shop/car_repair" to "Garage", "shop/hairdresser" to "Coiffeur", "shop/butcher" to "Boucherie",
        "shop/florist" to "Fleuriste", "shop/optician" to "Opticien", "shop/furniture" to "Meubles", "shop/electronics" to "Électronique",
        "shop/sports" to "Sport", "shop/garden_centre" to "Jardinerie", "shop/department_store" to "Grand magasin",
        "amenity/fuel" to "Station-service", "amenity/parking" to "Parking", "amenity/restaurant" to "Restaurant", "amenity/fast_food" to "Restauration rapide",
        "amenity/cafe" to "Café", "amenity/bar" to "Bar", "amenity/pub" to "Bar", "amenity/pharmacy" to "Pharmacie", "amenity/hospital" to "Hôpital",
        "amenity/clinic" to "Clinique", "amenity/doctors" to "Médecin", "amenity/bank" to "Banque", "amenity/atm" to "Distributeur de billets",
        "amenity/car_rental" to "Location de voitures", "amenity/car_wash" to "Lavage auto", "amenity/charging_station" to "Borne de recharge",
        "amenity/school" to "École", "amenity/college" to "Établissement scolaire", "amenity/university" to "Université", "amenity/townhall" to "Mairie",
        "amenity/post_office" to "Bureau de poste", "amenity/police" to "Police", "amenity/cinema" to "Cinéma", "amenity/theatre" to "Théâtre",
        "amenity/library" to "Bibliothèque", "amenity/place_of_worship" to "Lieu de culte", "amenity/marketplace" to "Marché",
        "tourism/hotel" to "Hôtel", "tourism/museum" to "Musée", "tourism/attraction" to "Site touristique", "tourism/camp_site" to "Camping",
        "railway/station" to "Gare", "railway/halt" to "Gare", "railway/tram_stop" to "Arrêt de tramway", "aeroway/aerodrome" to "Aéroport",
        "leisure/park" to "Parc", "leisure/sports_centre" to "Complexe sportif", "leisure/stadium" to "Stade", "leisure/swimming_pool" to "Piscine",
        "highway/bus_stop" to "Arrêt de bus",
    )

    /**
     * Annexe d'un établissement (sa station, son parking, son distributeur, ses bureaux) : à nom égal, elle passe après l'établissement
     * lui-même. Pour « carrefour labege », Photon plaçait le point de vente de gaz en bouteille avant le supermarché.
     */
    fun isAnnex(osmKey: String?, osmValue: String?): Boolean = osmKey == "office" || "$osmKey/$osmValue" in ANNEXES

    private val ANNEXES = setOf(
        "shop/gas", "amenity/fuel", "amenity/parking", "amenity/atm", "amenity/vending_machine", "amenity/car_wash",
        "amenity/charging_station", "amenity/recycling", "amenity/parking_entrance", "amenity/bicycle_parking",
    )

    /**
     * Parmi les lieux de même nom, ceux pour lesquels [annex] est faux passent devant. Les rangs occupés par ce nom dans la liste ne
     * changent pas : un parking cherché par son nom n'est pas rétrogradé derrière des lieux qui s'appellent autrement.
     */
    fun <T> mainFirst(items: List<T>, name: (T) -> String, annex: (T) -> Boolean): List<T> {
        val queues = items.groupBy { SearchRanking.normalize(name(it)) }.mapValues { (_, group) -> ArrayDeque(group.sortedBy(annex)) }
        return items.map { queues.getValue(SearchRanking.normalize(name(it))).removeFirst() }
    }

    /** Repli par famille quand la valeur précise n'est pas connue. */
    private val KEY_LABELS = mapOf("shop" to "Commerce", "office" to "Bureau", "craft" to "Artisan")
}
