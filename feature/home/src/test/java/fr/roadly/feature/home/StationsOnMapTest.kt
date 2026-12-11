package fr.roadly.feature.home

import fr.roadly.core.model.FuelPrice
import fr.roadly.core.model.FuelStation
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationsOnMapTest {
    private fun station(id: String, vararg prices: Pair<FuelType, Double>) =
        FuelStation(id, "Station $id", null, GeoPoint(43.6, 1.44), prices.map { FuelPrice(it.first, it.second, null) }, open24h = false, services = emptyList())

    @Test fun `le carburant suit le véhicule, gazole par défaut et pour un électrique`() {
        assertEquals(FuelType.E10, StationsOnMap.fuelFor(FuelType.E10))
        assertEquals(FuelType.DIESEL, StationsOnMap.fuelFor(null))
        assertEquals(FuelType.DIESEL, StationsOnMap.fuelFor(FuelType.ELECTRIC))
    }

    @Test fun `une station sans le carburant demandé n'a pas d'étiquette`() {
        val tags = StationsOnMap.tags(listOf(station("a", FuelType.DIESEL to 1.70), station("b", FuelType.SP98 to 1.95)), FuelType.DIESEL)
        assertEquals(listOf("a"), tags.map { it.station.id })
    }

    @Test fun `la moins chère est marquée, une seule fois, la plus proche à prix égal`() {
        val tags = StationsOnMap.tags(
            listOf(station("proche", FuelType.DIESEL to 1.65), station("chère", FuelType.DIESEL to 1.80), station("loin", FuelType.DIESEL to 1.65)),
            FuelType.DIESEL,
        )
        assertEquals(listOf("proche"), tags.filter { it.cheapest }.map { it.station.id })
        assertEquals(listOf("proche", "chère", "loin"), tags.map { it.station.id })
    }

    @Test fun `aucune station, aucune étiquette`() {
        assertTrue(StationsOnMap.tags(emptyList(), FuelType.DIESEL).isEmpty())
        assertTrue(StationsOnMap.tags(listOf(station("a", FuelType.SP98 to 1.9)), FuelType.DIESEL).isEmpty())
    }

    @Test fun `le prix s'écrit à trois décimales avec une virgule`() {
        assertEquals("1,789", StationTag(station("a"), 1.789, cheapest = false).priceText)
        assertEquals("1,700", StationTag(station("a"), 1.7, cheapest = false).priceText)
    }

    @Test fun `la source est interrogée au premier affichage puis seulement après un vrai déplacement`() {
        val toulouse = GeoPoint(43.6045, 1.4440)
        assertTrue(StationsOnMap.shouldReload(null, toulouse))
        assertFalse(StationsOnMap.shouldReload(toulouse, toulouse))
        // 1 km : on reste au cœur de la zone chargée (rayon 8 km, seuil 3,2 km).
        assertFalse(StationsOnMap.shouldReload(toulouse, GeoPoint(43.6135, 1.4440)))
        // 5 km au nord, puis 5 km à l'est : la zone est quittée.
        assertTrue(StationsOnMap.shouldReload(toulouse, GeoPoint(43.6495, 1.4440)))
        assertTrue(StationsOnMap.shouldReload(toulouse, GeoPoint(43.6045, 1.5060)))
    }

    @Test fun `deux étiquettes qui se recouvrent, la moins chère reste`() {
        val box = TagBox(100f, 100f, 80f, 30f)
        val placed = listOf("chère" to box, "moins chère" to box.copy(centerX = 130f), "ailleurs" to box.copy(centerY = 400f))
        val prices = mapOf("chère" to 1.80, "moins chère" to 1.60, "ailleurs" to 1.90)
        val kept = StationsOnMap.declutter(placed, cheapest = { it == "moins chère" }, price = { prices.getValue(it) })
        assertEquals(listOf("moins chère", "ailleurs"), kept.map { it.first })
    }

    @Test fun `sans recouvrement tout est gardé, par prix croissant`() {
        val placed = listOf("b" to TagBox(0f, 0f, 50f, 20f), "a" to TagBox(200f, 0f, 50f, 20f))
        val prices = mapOf("a" to 1.6, "b" to 1.7)
        assertEquals(listOf("a", "b"), StationsOnMap.declutter(placed, cheapest = { false }, price = { prices.getValue(it) }).map { it.first })
    }

    @Test fun `une étiquette hors de l'écran ou sous un panneau n'est pas gardée`() {
        val box = TagBox(0f, 0f, 80f, 40f)
        val placed = listOf(
            "visible" to box.copy(centerX = 500f, centerY = 1000f),
            "hors écran" to box.copy(centerX = -30f, centerY = 1000f),
            "sous la recherche" to box.copy(centerX = 500f, centerY = 150f),
            "au bord du panneau" to box.copy(centerX = 500f, centerY = 210f),
        )
        val search = TagBox(centerX = 540f, centerY = 100f, width = 1000f, height = 200f)
        assertEquals(listOf("visible"), StationsOnMap.visible(placed, 1080f, 2400f, listOf(search)).map { it.first })
        // Sans panneau connu (emprise vide), seul l'écran limite.
        assertEquals(3, StationsOnMap.visible(placed, 1080f, 2400f, listOf(TagBox(0f, 0f, 0f, 0f))).size)
    }

    @Test fun `des étiquettes bord à bord ne se recouvrent pas`() {
        assertFalse(TagBox(0f, 0f, 50f, 20f).overlaps(TagBox(50f, 0f, 50f, 20f)))
        assertTrue(TagBox(0f, 0f, 50f, 20f).overlaps(TagBox(49f, 0f, 50f, 20f)))
    }
}
