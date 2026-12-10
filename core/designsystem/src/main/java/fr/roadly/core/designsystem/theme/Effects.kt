package fr.roadly.core.designsystem.theme

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ombre portée d'un élément flottant. Toujours neutre : une ombre colorée fait un halo lumineux autour des boutons, ce que
 * l'identité évite. [color] ne sert qu'à choisir l'intensité (une ombre plus légère sous un élément clair, le jour).
 */
fun Modifier.softShadow(shape: Shape, color: Color, elevation: Dp = 12.dp): Modifier {
    // L'ombre garde l'opacité demandée mais jamais la teinte : noir de nuit, encre de jour.
    val neutral = if (color.alpha == 0f) Color.Transparent else SHADOW
    return shadow(elevation = elevation, shape = shape, ambientColor = neutral.copy(alpha = 0.28f), spotColor = neutral.copy(alpha = 0.36f))
}

private val SHADOW = Color(0xFF000000)

/**
 * Aplat de marque (boutons « Rouler », tuiles mises en avant). L'identité n'emploie pas de dégradé : c'est une couleur unie,
 * rendue sous forme de [Brush] pour les appelants qui en attendent un.
 */
@Composable
fun brandGradient(): Brush = SolidColor(LocalRoadlyColors.current.brand)

/** Reflet discret en haut d'un panneau translucide. */
@Composable
fun Modifier.glassHighlight(): Modifier {
    val c = LocalRoadlyColors.current
    return background(Brush.verticalGradient(0f to c.glassHighlight, 0.45f to Color.Transparent))
}
