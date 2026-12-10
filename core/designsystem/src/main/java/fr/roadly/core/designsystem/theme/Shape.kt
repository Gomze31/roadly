package fr.roadly.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Formes : des rectangles aux coins francs plutôt que des pilules. Les rayons s'emboîtent (tuile 12 dans bouton 16 dans carte 22
 * dans panneau 24) : un élément posé à 4–6 dp du bord de son contenant garde un coin concentrique. Seuls les boutons ronds de la
 * carte et les pastilles restent des cercles ([Pill]).
 */
object RoadlyShapes {
    val Tile = RoundedCornerShape(12.dp)
    val Card = RoundedCornerShape(22.dp)
    val Chip = RoundedCornerShape(14.dp)
    /** Boutons d'action (« Continuer », « Rouler ») et champs. */
    val Button = RoundedCornerShape(16.dp)
    val Pill = CircleShape
    val Panel = RoundedCornerShape(24.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

object RoadlySpacing {
    val xxs = 2.dp; val xs = 4.dp; val s = 8.dp; val sm = 12.dp; val m = 16.dp; val l = 24.dp; val xl = 32.dp; val xxl = 48.dp
    val touchTarget = 48.dp
    val touchTargetDriving = 56.dp
    /** Marge entre les panneaux flottants et le bord de l'écran. */
    val screenEdge = 12.dp
}

/** Durées d'animation partagées (ms). */
object RoadlyMotion {
    const val fast = 150
    const val normal = 240
    const val slow = 380
}
