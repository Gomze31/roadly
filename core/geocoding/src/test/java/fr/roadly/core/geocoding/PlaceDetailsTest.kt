package fr.roadly.core.geocoding

import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.data.network.OverpassGate
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PlaceDetailsTest {
    private val server = MockWebServer()
    private lateinit var provider: OverpassPlaceDetailsProvider
    private val json = Json { ignoreUnknownKeys = true }
    private var nowMs = 0L
    private fun place(id: String) = Place(id, "Boulangerie", null, GeoPoint(43.6, 1.44), PlaceKind.POI, "photon")

    @Before fun setUp() {
        server.start()
        val dispatchers = object : DispatcherProvider {
            override val io = Dispatchers.Unconfined; override val default = Dispatchers.Unconfined; override val main = Dispatchers.Unconfined
        }
        val config = object : ProviderConfigRepository {
            override val config = flowOf(ProviderConfig.DEFAULT.copy(overpassBaseUrl = server.url("/api").toString()))
            override suspend fun override(config: ProviderConfig) = Unit
            override suspend fun reset() = Unit
        }
        provider = OverpassPlaceDetailsProvider(ApiClient(OkHttpClient(), dispatchers), config, json, OverpassGate({ nowMs }, minIntervalMs = 0L))
    }
    @After fun tearDown() = server.shutdown()

    @Test fun `osm reference comes from the photon place id only`() {
        assertEquals(OsmRef("node", 123L), OsmRef.of("photon:N123"))
        assertEquals(OsmRef("way", 45L), OsmRef.of("photon:W45"))
        assertEquals(OsmRef("relation", 6L), OsmRef.of("photon:R6"))
        for (id in listOf("photon:x43.6,1.44", "photon:N", "photon:N0", "photon:N12;way(1)", "fuel:31000001", "ban:31555_1234", "photon:N1234567890123456789012"))
            assertNull(id, OsmRef.of(id))
        assertEquals("[out:json][timeout:10];way(45);out tags;", PlaceTags.query(OsmRef("way", 45L)))
    }

    @Test fun `tags are read once per place and kept in memory`() = runTest {
        server.enqueue(MockResponse().setBody("""{"elements":[{"type":"node","id":123,"tags":{"opening_hours":"Mo-Sa 07:00-19:30","contact:phone":"+33 5 61 00 00 00","website":"http://www.exemple.fr/"}}]}"""))
        val d = provider.details(place("photon:N123"))!!
        assertEquals(PlaceDetails("Mo-Sa 07:00-19:30", "+33 5 61 00 00 00", "https://www.exemple.fr/"), d)
        assertEquals(d, provider.details(place("photon:N123")))
        assertEquals(1, server.requestCount)
        val request = server.takeRequest()
        assertEquals("/api/interpreter", request.path)
        assertEquals("[out:json][timeout:10];node(123);out tags;", java.net.URLDecoder.decode(request.body.readUtf8().removePrefix("data="), "UTF-8"))
    }

    @Test fun `a place without osm object asks nothing, a failure gives nothing and is not kept`() = runTest {
        assertNull(provider.details(place("fuel:1")))
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(400))
        assertNull(provider.details(place("photon:W9")))
        server.enqueue(MockResponse().setBody("""{"elements":[{"type":"way","id":9}]}"""))
        assertEquals(PlaceDetails(), provider.details(place("photon:W9")))
        assertEquals(2, server.requestCount)
    }

    @Test fun `a server asking to slow down is left alone afterwards`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        assertNull(provider.details(place("photon:N1")))
        assertNull(provider.details(place("photon:N2")))
        assertEquals(1, server.requestCount)
    }

    @Test fun `unreadable answers give nothing`() {
        assertNull(PlaceTags.parse(json, "<html>"))
        assertNull(PlaceTags.parse(json, """{"remark":"runtime error"}"""))
        assertEquals(PlaceDetails(), PlaceTags.parse(json, """{"elements":[]}"""))
        assertEquals(PlaceDetails(), PlaceTags.parse(json, """{"elements":[{"tags":{"opening_hours":12,"phone":["x"]}}]}"""))
    }

    @Test fun `phone numbers are validated`() {
        assertEquals("05 61 00 00 00", PlaceTags.phone("05 61 00 00 00; 06 00 00 00 00"))
        assertEquals("+33 (0)5.61.00.00.00", PlaceTags.phone(" +33 (0)5.61.00.00.00 "))
        assertEquals("112", PlaceTags.phone("112"))
        for (raw in listOf(null, "", "appelez-nous", "tel:0561000000", "05 61 00 00 00,,123#", "+33 5 61 00 00 00 00 00 00 00 00"))
            assertNull(raw, PlaceTags.phone(raw))
    }

    @Test fun `websites are https only`() {
        assertEquals("https://exemple.fr/", PlaceTags.website("https://exemple.fr"))
        assertEquals("https://exemple.fr/horaires", PlaceTags.website("http://exemple.fr/horaires"))
        assertEquals("https://www.exemple.fr/", PlaceTags.website("www.exemple.fr"))
        assertEquals("https://a.fr/", PlaceTags.website("https://a.fr;https://b.fr"))
        for (raw in listOf(
            null, "", "javascript:alert(1)", "intent://scan/#Intent;scheme=zxing;end", "file:///sdcard/x", "ftp://exemple.fr", "https://user:pw@exemple.fr",
            "https://localhost", "exemple .fr", "tel:0561000000", "content://x.y/z", "https://" + "a".repeat(400) + ".fr",
        )) assertNull(raw, PlaceTags.website(raw))
    }
}
