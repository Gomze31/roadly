package fr.roadly.core.geocoding

import fr.roadly.core.common.Outcome
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRankingTest {
    private fun place(name: String, address: String?, source: String = "ban", lat: Double = 43.54, lon: Double = 1.51, kind: PlaceKind = PlaceKind.STREET) =
        Place("$source:$name:$address:$lat", name, address, GeoPoint(lat, lon), kind, source)

    private class Fixed(override val id: String, val places: List<Place>) : GeocodingProvider {
        override suspend fun search(query: String, near: GeoPoint?, limit: Int): Outcome<List<Place>> = Outcome.Success(places)
        override suspend fun reverse(point: GeoPoint): Outcome<Place?> = Outcome.Success(null)
    }

    @Test fun `établissement et ville, le lieu passe devant les rues qui n'ont qu'un des deux mots`() {
        val streets = listOf(place("Route de Labège", "31400 Toulouse"), place("Rue Carmin", "31670 Labège"), place("Rue Baratou", "31670 Labège"))
        val shop = place("Carrefour", "Supermarché · 31670 Labège, France", source = "photon", kind = PlaceKind.POI)
        val ranked = SearchRanking.rank("carrefour labege", streets + shop)
        assertEquals("Carrefour", ranked.first().name)
        // Le reste garde l'ordre reçu.
        assertEquals(listOf("Route de Labège", "Rue Carmin", "Rue Baratou"), ranked.drop(1).map { it.name })
    }

    @Test fun `accents, casse et ponctuation ne comptent pas`() {
        val ranked = SearchRanking.rank("CARREFOUR  labège", listOf(place("Rue Carmin", "31670 Labège"), place("Carrefour", "31670 Labège", source = "photon")))
        assertEquals("Carrefour", ranked.first().name)
    }

    @Test fun `à mots égaux, le nom contenu dans la saisie passe devant`() {
        val ranked = SearchRanking.rank("carrefour labege", listOf(place("Rue du Carrefour", "31670 Labège"), place("Carrefour", "31670 Labège", source = "photon")))
        assertEquals(listOf("Carrefour", "Rue du Carrefour"), ranked.map { it.name })
    }

    @Test fun `un mot en cours de frappe compte déjà`() {
        val ranked = SearchRanking.rank("carrefour lab", listOf(place("Rue Carmin", "31000 Toulouse"), place("Carrefour", "31670 Labège", source = "photon")))
        assertEquals("Carrefour", ranked.first().name)
    }

    @Test fun `une adresse complète reste en tête devant un lieu du même quartier`() {
        val address = place("10 Rue de Metz", "31000 Toulouse", kind = PlaceKind.ADDRESS)
        val poi = place("Musée des Augustins", "Musée · 21 Rue de Metz, 31000 Toulouse, France", source = "photon", kind = PlaceKind.POI)
        assertEquals(listOf(address, poi), SearchRanking.rank("10 rue de metz toulouse", listOf(address, poi)))
    }

    @Test fun `à pertinence égale l'ordre des fournisseurs est gardé`() {
        val a = place("Paris", "75000 Paris", kind = PlaceKind.CITY)
        val b = place("Paris", "Île-de-France, France", source = "photon", kind = PlaceKind.CITY, lat = 48.9)
        assertEquals(listOf(a, b), SearchRanking.rank("paris", listOf(a, b)))
    }

    @Test fun `saisie vide ou un seul résultat, rien ne bouge`() {
        val one = listOf(place("Carrefour", null))
        assertEquals(one, SearchRanking.rank("labege", one))
        val two = listOf(place("B", null), place("A", null, lat = 43.6))
        assertEquals(two, SearchRanking.rank("  ", two))
    }

    @Test fun `la nature du lieu est donnée en clair, avec un repli par famille`() {
        assertEquals("Supermarché", PlaceCategory.label("shop", "supermarket"))
        assertEquals("Station-service", PlaceCategory.label("amenity", "fuel"))
        assertEquals("Commerce", PlaceCategory.label("shop", "valeur_inconnue"))
        assertNull(PlaceCategory.label("place", "city"))
        assertNull(PlaceCategory.label(null, null))
    }

    @Test fun `à nom égal l'établissement passe avant ses annexes, sans déplacer les autres noms`() {
        val items = listOf("Carrefour" to "gaz", "Parking Capitole" to "parking", "carrefour" to "supermarché", "Capitole" to "mairie", "Carrefour" to "station")
        val ordered = PlaceCategory.mainFirst(items, name = { it.first }, annex = { it.second in setOf("gaz", "parking", "station") })
        assertEquals(listOf("supermarché", "parking", "gaz", "mairie", "station"), ordered.map { it.second })
        assertEquals(true, PlaceCategory.isAnnex("shop", "gas"))
        assertEquals(true, PlaceCategory.isAnnex("office", "financial_advisor"))
        assertEquals(false, PlaceCategory.isAnnex("shop", "supermarket"))
    }

    @Test fun `recherche fusionnée, le supermarché saisi deux fois ne donne qu'une ligne et sa station garde la sienne`() = runTest {
        val streets = listOf(place("Route de Labège", "31400 Toulouse"), place("Rue Carmin", "31670 Labège", lat = 43.55))
        val photon = listOf(
            place("Carrefour", "Supermarché · 31670 Labège, France", "photon", 43.5400, 1.5100, PlaceKind.POI),
            place("Carrefour", "Supermarché · 31670 Labège, France", "photon", 43.5408, 1.5104, PlaceKind.POI),
            place("Carrefour", "Station-service · 31670 Labège, France", "photon", 43.5409, 1.5106, PlaceKind.POI),
        )
        val result = (CompositeGeocoder(Fixed("ban", streets), Fixed("photon", photon)).search("carrefour labege", null) as Outcome.Success).value
        assertEquals(listOf("Supermarché · 31670 Labège, France", "Station-service · 31670 Labège, France"), result.take(2).map { it.address })
        assertEquals(4, result.size)
    }

    // --- Établissement autour d'une ville ---

    private val toulouseCity = place("Toulouse", null, "photon", 43.6045, 1.4440, PlaceKind.CITY)
    private val saintOrens = place("Saint-Orens-de-Gameville", null, "photon", 43.553, 1.534, PlaceKind.CITY)
    private fun poi(name: String, address: String, lat: Double, lon: Double) = place(name, address, "photon", lat, lon, PlaceKind.POI)
    private fun scope(city: Place, brand: String, around: List<Place>, areas: Map<Place, Double> = emptyMap(), annexes: List<Place> = emptyList(), major: Boolean = false) =
        CityScope(city, brand, around.map { it.id }.toSet(), areas.mapKeys { it.key.id }, annexes.map { it.id }.toSet(), major)

    @Test fun `la saisie se découpe en établissement et ville, sauf une adresse`() {
        assertEquals(listOf("ikea" to "toulouse"), SearchRanking.citySplits("ikea toulouse"))
        assertEquals(listOf("carrefour portet sur" to "garonne", "carrefour portet" to "sur garonne", "carrefour" to "portet sur garonne"), SearchRanking.citySplits("Carrefour Portet-sur-Garonne"))
        assertEquals(emptyList<Pair<String, String>>(), SearchRanking.citySplits("10 rue de metz toulouse"))
        assertEquals(emptyList<Pair<String, String>>(), SearchRanking.citySplits("ikea"))
        // Deux lettres ne font pas une ville à chercher.
        assertEquals(emptyList<Pair<String, String>>(), SearchRanking.citySplits("ikea to"))
    }

    @Test fun `entre deux communes homonymes, la plus proche de l'utilisateur`() {
        val tarn = CityCandidate(place("Castanet", null, "photon", 44.05, 2.03, PlaceKind.CITY), major = false)
        val tolosan = CityCandidate(place("Castanet-Tolosan", null, "photon", 43.515, 1.498, PlaceKind.CITY), major = false)
        val other = CityCandidate(place("Castanéa", null, "photon", 43.6, 1.4, PlaceKind.CITY), major = false)
        assertEquals(tolosan, SearchRanking.pickCity(listOf(tarn, other, tolosan), "castanet", GeoPoint(43.6045, 1.4440)))
        assertEquals(tarn, SearchRanking.pickCity(listOf(tarn, other, tolosan), "castanet", null))
        assertNull(SearchRanking.pickCity(listOf(other), "castanet", null))
    }

    @Test fun `grande ville, la très grande surface des alentours passe devant le point de vente du centre`() {
        val centre = poi("IKEA", "Meubles · Rue du Rempart Saint-Étienne, 31000 Toulouse, France", 43.602, 1.449)
        val roques = poi("IKEA", "Meubles · 9 Allée de Fraixinet, 31120 Roques, France", 43.517, 1.376)
        val pickup = poi("IKEA Retrait marchandises", "Meubles · 31120 Roques, France", 43.512, 1.366)
        val s = scope(toulouseCity, "ikea", listOf(centre, roques, pickup), mapOf(roques to 26_922.0, pickup to 9_471.0), major = true)
        assertEquals(listOf(roques, centre, pickup), SearchRanking.rankAround("ikea toulouse", listOf(centre, roques, pickup), s))
    }

    @Test fun `commune voisine, le magasin de la commune reste devant un plus grand d'à côté`() {
        val here = poi("Castorama", "Bricolage · 2 Rue du Commerce, 31650 Saint-Orens-de-Gameville, France", 43.560, 1.520)
        val blagnac = poi("Castorama", "Bricolage · Avenue Jules Verne, 31700 Blagnac, France", 43.640, 1.380)
        val union = poi("Castorama", "Bricolage · 3 Avenue de Toulouse, 31240 L'Union, France", 43.650, 1.480)
        val s = scope(saintOrens, "castorama", listOf(blagnac, union, here), mapOf(blagnac to 35_849.0, union to 20_008.0))
        // Derrière, les autres par distance à Saint-Orens : L'Union avant Blagnac.
        assertEquals(listOf(here, union, blagnac), SearchRanking.rankAround("castorama saint orens", listOf(blagnac, union, here), s))
    }

    @Test fun `citer le nom de la ville depuis une autre région ne suffit pas`() {
        val balma = place("Balma", null, "photon", 43.611, 1.499, PlaceKind.CITY)
        val sete = poi("C.c. Auchan", "Commerce · Rue Octave Balma, 34200 Sète, France", 43.41, 3.68)
        val gramont = poi("Auchan", "Supermarché · Rue Henri Jansou, 31200 Toulouse, France", 43.630, 1.484)
        val s = scope(balma, "auchan", listOf(gramont), mapOf(gramont to 30_000.0))
        assertEquals(listOf(gramont, sete), SearchRanking.rankAround("auchan balma", listOf(sete, gramont), s))
    }

    @Test fun `l'annexe d'un établissement ne prend pas la tête, même grande ou dans la commune`() {
        val labege = place("Labège", null, "photon", 43.540, 1.510, PlaceKind.CITY)
        val parking = poi("McDonald's", "Parking · Avenue Latécoère, 31400 Toulouse, France", 43.570, 1.480)
        val charger = poi("McDonald's Labege", "Borne de recharge · Rue de Sienne, 31670 Labège, France", 43.541, 1.511)
        val restaurant = poi("McDonald's", "Restauration rapide · Rue de Sienne, 31670 Labège, France", 43.5412, 1.5112)
        val s = scope(labege, "mcdonald s", listOf(parking, charger, restaurant), mapOf(parking to 20_000.0), annexes = listOf(parking, charger))
        assertEquals(listOf(restaurant, charger, parking), SearchRanking.rankAround("mcdonald's labege", listOf(parking, charger, restaurant), s))
    }

    @Test fun `le magasin cartographié de la commune passe avant tout, ses homonymes des alentours après`() {
        val labege = place("Labège", null, "photon", 43.540, 1.510, PlaceKind.CITY)
        val purpan = poi("Carrefour", "Supermarché · 31300 Toulouse, France", 43.607, 1.397)
        val gas = poi("Carrefour", "Gaz en bouteille · Rue du Commerce, 31670 Labège, France", 43.545, 1.512)
        val store = poi("Carrefour", "Supermarché · Route de Baziège, 31670 Labège, France", 43.543, 1.511)
        val s = scope(labege, "carrefour", listOf(purpan, gas, store), mapOf(purpan to 40_000.0, store to 30_000.0), annexes = listOf(gas))
        assertEquals(listOf(store, gas, purpan), SearchRanking.rankAround("carrefour labege", listOf(purpan, gas, store), s))
    }

    @Test fun `recherche fusionnée, la ville est cherchée puis l'établissement autour d'elle`() = runTest {
        val centre = poi("IKEA", "Meubles · Rue du Rempart Saint-Étienne, 31000 Toulouse, France", 43.602, 1.449)
        val roques = poi("IKEA", "Meubles · 9 Allée de Fraixinet, 31120 Roques, France", 43.517, 1.376)
        val asked = mutableListOf<String>()
        val photon = object : GeocodingProvider, CityScopedSearch {
            override val id = "photon"
            override suspend fun search(query: String, near: GeoPoint?, limit: Int): Outcome<List<Place>> = Outcome.Success(listOf(centre))
            override suspend fun reverse(point: GeoPoint): Outcome<Place?> = Outcome.Success(null)
            override suspend fun searchSized(query: String, near: GeoPoint?, limit: Int) = Outcome.Success(listOf(SizedPlace(centre, 0.0)))
            override suspend fun cities(name: String, near: GeoPoint?): Outcome<List<CityCandidate>> { asked += "ville:$name"; return Outcome.Success(listOf(CityCandidate(toulouseCity, major = true))) }
            override suspend fun searchAround(query: String, center: GeoPoint, radiusKm: Double, limit: Int): Outcome<List<SizedPlace>> {
                asked += "autour:$query"
                return Outcome.Success(listOf(SizedPlace(centre, 0.0), SizedPlace(roques, 26_922.0)))
            }
        }
        val geocoder = CompositeGeocoder(Fixed("ban", emptyList()), photon)
        val first = (geocoder.search("ikea toulouse", GeoPoint(43.6045, 1.4440)) as Outcome.Success).value
        assertEquals(listOf(roques, centre), first)
        // Deuxième saisie avec la même ville : elle n'est pas redemandée.
        geocoder.search("ikea toulouse", GeoPoint(43.6045, 1.4440))
        assertEquals(listOf("ville:toulouse", "autour:ikea", "autour:ikea"), asked)
    }

    @Test fun `la commune d'un lieu se lit dans son adresse, pas dans le nom de sa rue`() {
        assertEquals("Toulouse", SearchRanking.communeOf(poi("Pharmacie Malepère", "Pharmacie · 116 Route de Labège, 31400 Toulouse, France", 43.57, 1.48)))
        assertEquals("Labège", SearchRanking.communeOf(place("Rue Carmin", "31670 Labège")))
        assertEquals("", SearchRanking.communeOf(place("Sans adresse", null)))
    }

    @Test fun `une rue au nom de la ville ne fait pas un lieu de cette ville`() {
        val labege = place("Labège", null, "photon", 43.540, 1.510, PlaceKind.CITY)
        val wrong = poi("Pharmacie Malepère", "Pharmacie · 116 Route de Labège, 31400 Toulouse, France", 43.572, 1.482)
        val right = poi("Pharmacie de Labège", "Pharmacie · Rue de l'Autan, 31670 Labège, France", 43.541, 1.512)
        val s = scope(labege, "pharmacie", listOf(wrong, right)).copy(cityTyped = "labege")
        assertEquals(listOf(right, wrong), SearchRanking.rankAround("pharmacie labege", listOf(wrong, right), s))
    }

    @Test fun `grande ville avec plusieurs très grandes surfaces, celles de la ville même restent devant`() {
        val labegeStore = poi("Carrefour", "Supermarché · 31670 Labège, France", 43.543, 1.511)
        val portet = poi("Carrefour", "Supermarché · 31120 Portet-sur-Garonne, France", 43.53, 1.40)
        val purpan = poi("Carrefour", "Supermarché · 36 Route de Bayonne, 31300 Toulouse, France", 43.607, 1.397)
        val s = scope(toulouseCity, "carrefour", listOf(labegeStore, portet, purpan), mapOf(labegeStore to 30_000.0, portet to 45_000.0), major = true).copy(cityTyped = "toulouse")
        assertEquals(purpan, SearchRanking.rankAround("carrefour toulouse", listOf(labegeStore, portet, purpan), s).first())
    }

    @Test fun `aux alentours, l'enseigne passe avant son agence de voyages, même plus proche`() {
        val balma = place("Balma", null, "photon", 43.611, 1.499, PlaceKind.CITY)
        val travel = poi("Auchan voyages", "Agence de voyages · Rue Henri Jansou, 31200 Toulouse, France", 43.629, 1.485)
        val store = poi("Auchan", "Supermarché · Rue Henri Jansou, 31200 Toulouse, France", 43.630, 1.484)
        val s = scope(balma, "auchan", listOf(travel, store), annexes = listOf(travel)).copy(cityTyped = "balma")
        assertEquals(listOf(store, travel), SearchRanking.rankAround("auchan balma", listOf(travel, store), s))
    }

    @Test fun `le quartier compte dans le tri sans être affiché`() {
        val station = poi("Station essence Carrefour Purpan", "Station-service · Rue Jaufré Rudel, 31300 Toulouse, France", 43.608, 1.396)
        val store = poi("Carrefour", "Supermarché · 36 Route de Bayonne, 31300 Toulouse, France", 43.607, 1.397)
        val elsewhere = place("Carrefour", "82120 Gramont", lat = 43.93, lon = 0.77)
        val ranked = SearchRanking.rank("carrefour purpan", listOf(station, elsewhere, store), mapOf(store.id to "Arènes Romaines / Purpan Zone Commerciale de Purpan"))
        assertEquals(listOf(store, station, elsewhere), ranked)
    }

    @Test fun `grande ville où l'enseigne a plusieurs adresses, pas de magasin phare des alentours`() {
        val labegeStore = poi("Carrefour", "Supermarché · 31670 Labège, France", 43.543, 1.511)
        val purpan = poi("Carrefour", "Supermarché · 36 Route de Bayonne, 31300 Toulouse, France", 43.607, 1.397)
        val gloire = poi("Carrefour", "Épicerie · 8 Avenue de la Gloire, 31500 Toulouse, France", 43.610, 1.470)
        val s = scope(toulouseCity, "carrefour", listOf(labegeStore, purpan, gloire), mapOf(labegeStore to 30_000.0), major = true).copy(cityTyped = "toulouse")
        assertEquals(listOf(purpan, gloire, labegeStore), SearchRanking.rankAround("carrefour toulouse", listOf(labegeStore, purpan, gloire), s))
    }

    @Test fun `dans la commune, à nom égal, le plus grand d'abord`() {
        val bordeaux = place("Bordeaux", null, "photon", 44.84, -0.58, PlaceKind.CITY)
        val centre = poi("IKEA", "Meubles · Rue Père Dieuzaide, 33000 Bordeaux, France", 44.84, -0.57)
        val lac = poi("IKEA", "Meubles · Rocade Intérieure, 33300 Bordeaux, France", 44.88, -0.57)
        val s = scope(bordeaux, "ikea", listOf(centre, lac), mapOf(lac to 30_000.0), major = true).copy(cityTyped = "bordeaux")
        assertEquals(listOf(lac, centre), SearchRanking.rankAround("ikea bordeaux", listOf(centre, lac), s))
    }
}