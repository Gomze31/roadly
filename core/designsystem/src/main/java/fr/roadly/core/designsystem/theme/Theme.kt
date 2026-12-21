package fr.roadly.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** Agrandissement du texte en mode conduite. */
const val DRIVING_TEXT_SCALE = 1.15f

/**
 * Thème Roadly. [drivingMode] agrandit la typographie (×[DRIVING_TEXT_SCALE]) et les cibles tactiles (56 dp) ;
 * [tint] remplace la couleur de marque (personnalisation du cockpit).
 */
private val LocalAmoled = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun RoadlyTheme(
    darkTheme: Boolean,
    drivingMode: Boolean = false,
    tint: CockpitTint = CockpitTint.VOLT,
    amoled: Boolean = LocalAmoled.current,
    content: @Composable () -> Unit,
) {
    val base = when {
        !darkTheme -> RoadlyColors.Day
        amoled -> RoadlyColors.Night.copy(background = Color.Black, surface = Color(0xFF060C14), glass = Color(0xF5000000))
        else -> RoadlyColors.Night
    }
    val colors = if (tint == CockpitTint.VOLT) base else base.withTint(tint)
    val material: ColorScheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.brand, onPrimary = colors.onBrand,
            secondary = colors.accent, onSecondary = colors.onAccent,
            tertiary = colors.brandBright,
            background = colors.background, onBackground = colors.textPrimary,
            surface = colors.surface, onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceElevated, onSurfaceVariant = colors.textSecondary,
            outline = colors.glassBorder, outlineVariant = colors.glassBorder, error = colors.danger,
            // Conteneurs de Material (fenêtres d'alerte, menus, sélecteurs de date) : sans eux ils gardent le gris violacé par défaut.
            surfaceTint = Color.Transparent, surfaceDim = colors.background, surfaceBright = colors.surfaceElevated,
            surfaceContainerLowest = colors.background, surfaceContainerLow = colors.surface, surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceElevated, surfaceContainerHighest = colors.surfaceElevated,
            primaryContainer = colors.accent, onPrimaryContainer = colors.onAccent,
            secondaryContainer = colors.surfaceElevated, onSecondaryContainer = colors.textPrimary,
        )
    } else {
        lightColorScheme(
            primary = colors.brand, onPrimary = colors.onBrand,
            secondary = colors.accent, onSecondary = colors.onAccent,
            tertiary = colors.brandBright,
            background = colors.background, onBackground = colors.textPrimary,
            surface = colors.surface, onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceElevated, onSurfaceVariant = colors.textSecondary,
            outline = colors.glassBorder, outlineVariant = colors.glassBorder, error = colors.danger,
            // Conteneurs de Material (fenêtres d'alerte, menus, sélecteurs de date) : sans eux ils gardent le gris violacé par défaut.
            surfaceTint = Color.Transparent, surfaceDim = colors.background, surfaceBright = colors.surfaceElevated,
            surfaceContainerLowest = colors.background, surfaceContainerLow = colors.surface, surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceElevated, surfaceContainerHighest = colors.surfaceElevated,
            primaryContainer = colors.accent, onPrimaryContainer = colors.onAccent,
            secondaryContainer = colors.surfaceElevated, onSecondaryContainer = colors.textPrimary,
        )
    }
    // Écran étroit : interface réduite (≥ 0,85). Mode conduite : texte un peu plus grand (×1,15 ; la police arrondie est déjà très grasse).
    val uiScale = UiScale.forWidth(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
    CompositionLocalProvider(LocalAmoled provides amoled, LocalRoadlyColors provides colors, LocalDrivingMode provides drivingMode, LocalUiScale provides uiScale) {
        MaterialTheme(colorScheme = material, shapes = MaterialShapes, typography = roadlyTypography((if (drivingMode) DRIVING_TEXT_SCALE else 1f) * uiScale), content = content)
    }
}

/** Formes de Material alignées sur les rayons de Roadly : les fenêtres d'alerte et les menus prennent ceux des panneaux. */
private val MaterialShapes = Shapes(extraSmall = RoadlyShapes.Tile, small = RoadlyShapes.Chip, medium = RoadlyShapes.Button, large = RoadlyShapes.Card, extraLarge = RoadlyShapes.Panel)
