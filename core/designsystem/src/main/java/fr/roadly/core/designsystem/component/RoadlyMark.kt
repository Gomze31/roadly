package fr.roadly.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlyTheme

/** Couleurs de la marque : elles ne suivent ni le thème ni la teinte du cockpit, c'est le logo. */
private val MARK_GROUND = Color(0xFF0E1012)
private val MARK_EDGE = Color(0xFFF4F5F6)
private val MARK_LINE = Color(0xFFC8F031)

/**
 * Marque Roadly, « la route devant soi » : deux bords de chaussée qui convergent vers l'horizon et la ligne médiane en volt.
 * Même dessin que l'icône de l'application (`ic_launcher_foreground`), tracé dans un carré de [size] ; [disc] l'inscrit dans
 * une pastille graphite, pour la poser sur un panneau ou sur la carte.
 */
@Composable
fun RoadlyMark(modifier: Modifier = Modifier, size: Dp = 38.dp, disc: Boolean = true) {
    Box(modifier.size(size).then(if (disc) Modifier.background(MARK_GROUND, RoadlyShapes.Pill) else Modifier), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) { drawMark() }
    }
}

/** Coordonnées de l'icône adaptative (108 × 108), ramenées à la zone utile 30–78 × 26–82 puis à la taille demandée. */
private fun DrawScope.drawMark() {
    val unit = size.minDimension / 72f
    val origin = Offset((size.width - 72f * unit) / 2f, (size.height - 72f * unit) / 2f)
    fun shape(vararg p: Float) = Path().apply {
        moveTo(origin.x + (p[0] - 18f) * unit, origin.y + (p[1] - 18f) * unit)
        for (i in 2 until p.size step 2) lineTo(origin.x + (p[i] - 18f) * unit, origin.y + (p[i + 1] - 18f) * unit)
        close()
    }
    drawPath(shape(33f, 78f, 41f, 78f, 53.2f, 30f, 50f, 30f), MARK_EDGE)
    drawPath(shape(75f, 78f, 67f, 78f, 54.8f, 30f, 58f, 30f), MARK_EDGE)
    drawPath(shape(51.2f, 78f, 56.8f, 78f, 56.2f, 66f, 51.8f, 66f), MARK_LINE)
    drawPath(shape(52.1f, 59f, 55.9f, 59f, 55.5f, 50f, 52.5f, 50f), MARK_LINE)
}

@Preview(name = "Marque", showBackground = true, backgroundColor = 0xFFF2F3F5)
@Composable
private fun RoadlyMarkPreview() {
    RoadlyTheme(darkTheme = false) { Row { RoadlyMark(); RoadlyMark(size = 72.dp); RoadlyMark(size = 24.dp) } }
}
