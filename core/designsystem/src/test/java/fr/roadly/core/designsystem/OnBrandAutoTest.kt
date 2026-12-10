package fr.roadly.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import fr.roadly.core.designsystem.theme.CockpitTint
import fr.roadly.core.designsystem.theme.RoadlyColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D3 : texte posé sur un aplat `brand` (panneau de direction) lisible quelle que soit la teinte du cockpit. */
class OnBrandAutoTest {
    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return maxOf(la, lb) / minOf(la, lb)
    }

    @Test fun `blanc sur le violet de nuit`() {
        val night = RoadlyColors.Night.withTint(CockpitTint.VIOLET)
        assertEquals(night.onBrand, night.onBrandAuto)
    }

    @Test fun `encre sur le volt de nuit, blanc sur l'encre de jour`() {
        assertTrue(RoadlyColors.Night.onBrandAuto.luminance() < 0.05f)
        assertEquals(RoadlyColors.Night.onBrand, RoadlyColors.Night.onBrandAuto)
        assertEquals(Color.White, RoadlyColors.Day.onBrandAuto)
    }

    @Test fun `le texte posé sur la marque et sur l'accent tient 4,5 pour 1 dans les deux thèmes`() {
        for (s in listOf(RoadlyColors.Night, RoadlyColors.Day)) {
            assertTrue(contrast(s.onBrand, s.brand) >= 4.5f)
            assertTrue(contrast(s.onAccent, s.accent) >= 4.5f)
            // Ce qui sert de couleur de texte ou d'icône sur un panneau reste lisible, y compris l'accent du jour.
            assertTrue(contrast(s.accentTint, s.surface) >= 4.5f)
            assertTrue(contrast(s.brand, s.surface) >= 4.5f)
            assertTrue(contrast(s.textSecondary, s.surface) >= 4.5f)
        }
    }

    @Test fun `chaque teinte de cockpit garde un texte lisible sur son aplat`() {
        for (tint in CockpitTint.entries) for (base in listOf(RoadlyColors.Night, RoadlyColors.Day)) {
            val s = base.withTint(tint)
            assertTrue("$tint ${if (base.isDark) "nuit" else "jour"}", contrast(s.onBrand, s.brand) >= 3f)
        }
    }

    @Test fun `la teinte par défaut redonne la palette de base`() {
        assertEquals(RoadlyColors.Night.brand, RoadlyColors.Night.withTint(CockpitTint.VOLT).brand)
        assertEquals(RoadlyColors.Day.brand, RoadlyColors.Day.withTint(CockpitTint.VOLT).brand)
    }

    @Test fun `texte sombre sur le magenta de nuit`() {
        val night = RoadlyColors.Night.withTint(CockpitTint.MAGENTA)
        assertTrue(night.onBrand.luminance() < 0.05f)
        assertTrue(night.onBrandAuto.luminance() < 0.05f)
    }

    @Test fun `texte sombre sur l'ambre de nuit`() {
        val night = RoadlyColors.Night.withTint(CockpitTint.AMBER)
        // Depuis la refonte, la teinte fixe elle-même son encre : `onBrand` est déjà sombre, plus seulement `onBrandAuto`.
        assertTrue("texte sombre attendu", night.onBrand.luminance() < 0.05f)
        assertTrue("texte sombre attendu", night.onBrandAuto.luminance() < 0.05f)
    }

    @Test fun `contraste d'au moins 3 pour 1 pour chaque teinte, jour et nuit`() {
        for (scheme in listOf(RoadlyColors.Night, RoadlyColors.Day)) {
            for (tint in CockpitTint.entries) {
                val s = scheme.withTint(tint)
                val ratio = contrast(s.onBrandAuto, s.brand)
                assertTrue("$tint ${if (s.isDark) "nuit" else "jour"} : contraste $ratio", ratio >= 3f)
            }
        }
    }
}
