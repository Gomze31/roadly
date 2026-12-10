package fr.roadly.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import fr.roadly.core.designsystem.R

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * Police d'affichage (titres, chiffres, boutons, capitales) : Inter, serrée, en demi-gras et gras. Une seule famille pour toute
 * l'application : la hiérarchie vient de la taille, de la graisse et de l'interlettrage, pas d'un second caractère.
 * Les graisses [FontWeight.ExtraBold] et [FontWeight.Black] demandées par les écrans sont servies par le demi-gras et le gras :
 * aucune graisse n'est synthétisée.
 */
val Display = FontFamily(
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_semibold, FontWeight.ExtraBold),
    Font(R.font.inter_bold, FontWeight.Black),
)

private val noPadding = PlatformTextStyle(includeFontPadding = false)

fun roadlyTypography(scale: Float = 1f) = Typography(
    displayLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 38.sp * scale, lineHeight = 42.sp * scale, letterSpacing = (-1.0).sp, platformStyle = noPadding),
    displayMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp * scale, lineHeight = 36.sp * scale, letterSpacing = (-0.8).sp, platformStyle = noPadding),
    headlineLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 28.sp * scale, lineHeight = 34.sp * scale, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp * scale, lineHeight = 30.sp * scale, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 21.sp * scale, lineHeight = 27.sp * scale, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 19.sp * scale, lineHeight = 24.sp * scale, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp * scale, lineHeight = 21.sp * scale, letterSpacing = (-0.1).sp),
    titleSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 14.sp * scale, lineHeight = 19.sp * scale),
    bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp * scale, lineHeight = 21.sp * scale),
    bodyMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp * scale, lineHeight = 19.sp * scale),
    bodySmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.5.sp * scale, lineHeight = 17.sp * scale),
    labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp * scale, lineHeight = 20.sp * scale),
    labelMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp * scale, lineHeight = 16.sp * scale),
    labelSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp * scale, lineHeight = 14.sp * scale, letterSpacing = 1.0.sp),
)

/** Chiffres de navigation (vitesse, distance) : grands, tabulaires, serrés. */
val NavDigits = TextStyle(
    fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 48.sp, lineHeight = 52.sp, letterSpacing = (-1.5).sp,
    fontFeatureSettings = "tnum", textAlign = TextAlign.Center,
    platformStyle = noPadding,
)

/** Petit titre en capitales espacées (« VOTRE CHOIX », « DENSITÉ À VENIR »). */
val Overline = TextStyle(
    fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.4.sp,
    platformStyle = noPadding,
)

/** Valeur de statistique (ETA, minutes, km) : tabulaire, sans marge interne. */
val StatValue = TextStyle(
    fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.5).sp,
    fontFeatureSettings = "tnum", platformStyle = noPadding,
)

/** Libellé des boutons (« Continuer », « Rouler »). */
val ButtonLabel = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.1).sp, platformStyle = noPadding)

/** Intitulé d'une ligne de réglage (« Péages », « Autoroutes »). */
val RowTitle = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.2).sp)
