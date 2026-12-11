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
}
