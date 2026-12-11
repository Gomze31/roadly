package fr.roadly.core.geocoding

import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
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

    /** Mots de la saisie qui comptent : une lettre isolée (le « s » de « mcdonald's ») commencerait n'importe quel mot. */
    private fun askedWords(query: String): List<String> = words(query).filter { it.length > 1 || it.first().isDigit() }

    /**
     * Trie [places] pour la saisie [query] :
     * 1. d'abord les lieux dont le nom et l'adresse contiennent le plus de mots de la saisie (un mot en cours de frappe compte dès
     *    qu'il commence un mot du lieu) ;
     * 2. puis ceux dont le nom tient tout entier dans la saisie : « Carrefour » avant « Rue du Carrefour » pour « carrefour labege ».
     * Le tri est stable : le reste de l'ordre vient des fournisseurs.
     */
    fun rank(query: String, places: List<Place>, neighbourhoods: Map<String, String> = emptyMap()): List<Place> {
        val asked = askedWords(query)
        if (asked.isEmpty() || places.size < 2) return places
        return places.sortedWith(
            compareByDescending<Place> { matched(asked, it, neighbourhoods[it.id].orEmpty()) }.thenByDescending { nameWithinQuery(asked, it) },
        )
    }

    /** Découpe « ikea toulouse » en un établissement (« ikea ») et une ville candidate (« toulouse »), de la plus courte à la plus longue. */
    fun citySplits(query: String): List<Pair<String, String>> {
        val w = words(query)
        // Une saisie qui commence par un numéro est une adresse : la BAN s'en charge.
        if (w.size < 2 || w.first().first().isDigit()) return emptyList()
        return (1..minOf(MAX_CITY_WORDS, w.size - 1)).map { n -> w.dropLast(n).joinToString(" ") to w.takeLast(n).joinToString(" ") }
            .filter { it.second.length >= MIN_CITY_LENGTH }
    }

    /** La commune trouvée porte-t-elle bien le nom saisi ? « saint orens » vaut pour Saint-Orens-de-Gameville, « orens » non. */
    fun isCityNamed(city: Place, typed: String): Boolean = normalize(city.name).let { it == normalize(typed) || it.startsWith(normalize(typed) + " ") }

    /** Parmi les communes candidates, celle qui porte le nom saisi ; la plus proche de [near] s'il y en a plusieurs. */
    fun pickCity(candidates: List<CityCandidate>, typed: String, near: fr.roadly.core.model.GeoPoint?): CityCandidate? {
        val named = candidates.filter { isCityNamed(it.place, typed) }
        return if (near == null) named.firstOrNull() else named.minByOrNull { it.place.point.distanceTo(near) }
    }

    /**
     * Tri d'une recherche « établissement + ville » ([scope]). Un lieu trouvé autour de la ville et dont le nom répond à
     * l'établissement compte comme une réponse complète, même si son adresse ne cite pas la ville. Entre réponses complètes :
     * 1. l'établissement situé dans la commune nommée et qui porte exactement le nom saisi (« castorama saint orens » : celui de
     *    Saint-Orens, un simple point dans OpenStreetMap, reste devant celui de Blagnac, pourtant plus grand) ;
     * 2. si la commune est une grande ville, dont le nom désigne souvent toute l'agglomération : les très grandes surfaces des
     *    alentours passent devant un simple point du centre. « ikea toulouse » : le magasin de Roques (27 000 m²) avant le point de
     *    vente du centre-ville ;
     * 3. ce qui est dans la commune sous un nom plus long (« L'auto E. Leclerc » après « E.Leclerc »), puis les annexes (station,
     *    parking) ;
     * 4. les établissements des alentours, l'enseigne elle-même avant ses dérivés, du plus proche de la commune au plus lointain.
     * La règle 2 ne joue que s'il n'y a qu'une seule très grande surface de l'enseigne autour : « carrefour toulouse » en compte
     * plusieurs, et désigne donc ceux de Toulouse.
     */
    fun rankAround(query: String, places: List<Place>, scope: CityScope): List<Place> {
        val asked = askedWords(query)
        val brand = askedWords(scope.establishment)
        if (asked.isEmpty() || places.size < 2) return places
        val cityWords = askedWords(scope.cityTyped.ifBlank { scope.city.name })
        // « Dans la commune » : le lieu répond à toute la saisie, la commune est bien la sienne (ou figure dans son nom), et il en
        // est proche. Citer la ville ne suffit pas : « auchan balma » trouvait un Auchan de Sète, rue Octave Balma, et « pharmacie
        // labege » une pharmacie de la route de Labège, à Toulouse.
        fun textual(p: Place): Boolean {
            if (matched(asked, p, scope.neighbourhoods[p.id].orEmpty()) != asked.size || p.point.distanceTo(scope.city.point) > FAR_FROM_CITY_M) return false
            val own = words(p.name + " " + communeOf(p))
            return cityWords.all { c -> own.any { it.startsWith(c) } }
        }
        fun nearby(p: Place) = p.id in scope.foundAround && matched(brand, p) == brand.size
        fun main(p: Place) = p.id !in scope.annexes
        fun exact(p: Place) = nameWithinQuery(asked, p)
        fun mapped(p: Place) = p.kind != PlaceKind.POI || (scope.areaM2[p.id] ?: 0.0) > 0.0
        fun large(p: Place) = nearby(p) && main(p) && exact(p) && (scope.areaM2[p.id] ?: 0.0) >= LARGE_AREA_M2
        // Une seule très grande surface de cette enseigne dans l'agglomération : c'est elle que désigne « enseigne + grande ville »
        // (IKEA à Roques). Plusieurs (Carrefour à Labège, Portet, Purpan) : la saisie désigne celles de la ville même.
        // Et il faut que l'enseigne n'ait pas plusieurs adresses dans la ville même, sans quoi c'est d'elles qu'on parle.
        val flagship = if (scope.majorCity && places.count { textual(it) && main(it) && exact(it) } <= 1) places.filter { large(it) }.singleOrNull() else null
        fun tier(p: Place): Int = when {
            // Dans la commune, au nom exact de l'enseigne. Avec un magasin phare aux alentours, celui qui a une emprise d'abord.
            textual(p) && main(p) && exact(p) && (flagship == null || mapped(p)) -> 0
            p === flagship -> 1
            textual(p) && main(p) && exact(p) -> 2
            // Dans la commune, mais le nom en dit plus que la saisie : « L'auto E. Leclerc » après « E.Leclerc ».
            textual(p) && main(p) -> 3
            textual(p) -> 4
            // Aux alentours : l'enseigne elle-même, puis ses dérivés et annexes ; chaque groupe du plus proche au plus lointain.
            nearby(p) && main(p) && exact(p) -> 5
            else -> 6
        }
        return places.sortedWith(
            compareByDescending<Place> { if (nearby(it) || textual(it)) asked.size else minOf(matched(asked, it, scope.neighbourhoods[it.id].orEmpty()), asked.size - 1) }
                .thenBy { tier(it) }
                // Dans la commune, à nom égal : le plus grand d'abord (« ikea bordeaux » : le magasin, pas le point de vente du centre).
                .thenByDescending { if (tier(it) <= 2) scope.areaM2[it.id] ?: 0.0 else 0.0 }
                .thenBy { if (tier(it) >= 5) it.point.distanceTo(scope.city.point) else 0.0 },
        )
    }

    /** Commune d'un lieu, lue dans son adresse affichée (« …, 31400 Toulouse, France » → « Toulouse ») ; l'adresse entière à défaut. */
    internal fun communeOf(place: Place): String {
        val address = place.address ?: return ""
        return address.split(",", "·").map { it.trim() }.firstNotNullOfOrNull { POSTCODE_CITY.matchEntire(it)?.groupValues?.get(1) } ?: address
    }
    private val POSTCODE_CITY = Regex("""\d{4,5}\s+(.+)""")

    /** Mots de liaison d'un nom de lieu, que personne ne tape : « Mairie de Labège » répond exactement à « mairie labege ». */
    private val LINK_WORDS = setOf("de", "du", "des", "la", "le", "les", "au", "aux", "en", "et", "sur", "sous")
    private const val MAX_CITY_WORDS = 3
    private const val MIN_CITY_LENGTH = 3
    /** Emprise à partir de laquelle un lieu des alentours d'une grande ville passe devant un simple point du centre : un hypermarché, pas une boutique. */
    const val LARGE_AREA_M2 = 15_000.0
    /** Au-delà, un lieu qui cite le nom de la ville n'est pas « dans » cette ville : c'est une homonymie. */
    private const val FAR_FROM_CITY_M = 40_000.0

    /** Nombre de mots de la saisie retrouvés dans le nom ou l'adresse du lieu. */
    internal fun matched(asked: List<String>, place: Place, neighbourhood: String = ""): Int {
        val found = words(place.name + " " + place.address.orEmpty() + " " + neighbourhood)
        return asked.count { a -> found.any { it.startsWith(a) } }
    }

    /** Le nom du lieu ne contient aucun mot étranger à la saisie (les mots d'une lettre sont ignorés). */
    internal fun nameWithinQuery(asked: List<String>, place: Place): Boolean {
        val name = words(place.name).filter { it.length > 1 && it !in LINK_WORDS }
        return name.isNotEmpty() && name.all { n -> asked.any { a -> n.startsWith(a) } }
    }
}

/** Résultat de la recherche autour d'une ville : la commune, l'établissement demandé, les lieux trouvés autour et les emprises connues. */
internal data class CityScope(val city: Place, val establishment: String, val foundAround: Set<String>, val areaM2: Map<String, Double>, val annexes: Set<String> = emptySet(), val majorCity: Boolean = false, /** Nom de la commune tel que saisi. */ val cityTyped: String = "", val neighbourhoods: Map<String, String> = emptyMap())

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
        // Services à l'enseigne d'un magasin : « E.Leclerc » agence de voyages, location, optique, parapharmacie, billetterie.
        "shop/travel_agency", "amenity/car_rental", "shop/optician", "shop/hearing_aids", "shop/chemist", "shop/ticket", "shop/car_repair",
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
