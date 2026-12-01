package fr.roadly.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineStyleTest {
    @Test fun `an embedded style gets a stable https address, a remote style keeps its own`() {
        assertEquals("https://style.roadly.invalid/styles/roadly-dark.json", OfflineStyle.downloadUrl("asset://styles/roadly-dark.json"))
        assertEquals("https://style.roadly.invalid/styles/roadly-light.json", OfflineStyle.downloadUrl("asset:///styles/roadly-light.json"))
        assertEquals("https://example.org/style.json", OfflineStyle.downloadUrl("https://example.org/style.json"))
    }

    @Test fun `only the embedded styles are served for the reserved host`() {
        assertEquals("styles/roadly-dark.json", OfflineStyle.assetPath("style.roadly.invalid", "/styles/roadly-dark.json"))
        assertNull("autre hôte : requête réseau ordinaire", OfflineStyle.assetPath("tiles.openfreemap.org", "/styles/roadly-dark.json"))
        assertNull("hors du dossier des styles", OfflineStyle.assetPath("style.roadly.invalid", "/databases/roadly.db"))
        assertNull("pas un style", OfflineStyle.assetPath("style.roadly.invalid", "/styles/roadly-dark.png"))
        assertNull("remontée de dossier", OfflineStyle.assetPath("style.roadly.invalid", "/styles/../secrets.json"))
        assertNull("chemin encodé", OfflineStyle.assetPath("style.roadly.invalid", "/styles/%2e%2e/secrets.json"))
        assertNull("sous-dossier", OfflineStyle.assetPath("style.roadly.invalid", "/styles/a/b.json"))
    }

    @Test fun `the two mappings agree`() {
        val url = OfflineStyle.downloadUrl("asset://styles/roadly-car-dark.json")
        assertEquals("styles/roadly-car-dark.json", OfflineStyle.assetPath(OfflineStyle.HOST, url.removePrefix("https://${OfflineStyle.HOST}")))
    }
}
