package fr.roadly.core.designsystem.component

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Couleur des icônes des barres du système (heure, batterie, boutons de navigation) pour l'écran affiché. L'application dessine
 * sous ces barres : chaque écran dit sur quoi elles reposent. [darkIcons] vrai = fond clair dessous (carte de jour, thème clair),
 * faux = fond sombre (écran pleine page de nuit, carte de nuit). Sans cela les icônes suivent le thème du téléphone, pas celui de
 * l'application, et disparaissent quand les deux diffèrent.
 */
@Composable
fun SystemBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
