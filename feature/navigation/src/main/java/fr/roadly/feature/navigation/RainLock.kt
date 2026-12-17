package fr.roadly.feature.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlyShapes
import kotlinx.coroutines.delay

/**
 * Protection anti-pluie : sous la pluie, les gouttes sur la dalle déclenchent des touches (bandeau replié, guidage arrêté, carte
 * déplacée). Quand le réglage est actif, qu'il pleut et qu'on roule, l'écran de guidage n'écoute plus qu'un appui maintenu sur sa
 * pastille de déverrouillage. Le guidage, la voix et les alertes continuent.
 */
object RainLock {
    /** Vitesse à partir de laquelle le verrou s'enclenche. */
    const val LOCK_KMH = 15.0
    /** Vitesse sous laquelle il se relâche : plus basse, pour ne pas basculer à chaque ralentissement autour de 15 km/h. */
    const val RELEASE_KMH = 10.0
    /** Durée pendant laquelle l'écran répond de nouveau après un déverrouillage. */
    const val UNLOCK_MS = 20_000L
    /** Durée de l'appui maintenu sur la pastille : une goutte qui tombe dessus ne suffit pas. */
    const val HOLD_MS = 1_000L

    /** Le verrou est-il enclenché ? [wasEngaged] : son état précédent, pour l'écart entre les deux seuils. Pluie ou vitesse inconnue : non. */
    fun engaged(enabled: Boolean, raining: Boolean?, speedKmh: Double?, wasEngaged: Boolean): Boolean {
        if (!enabled || raining != true || speedKmh == null) return false
        return speedKmh >= if (wasEngaged) RELEASE_KMH else LOCK_KMH
    }
}

/**
 * Voile posé sur tout l'écran de guidage tant que le verrou est enclenché : il absorbe les touches, et affiche la pastille qui
 * rend la main pendant [RainLock.UNLOCK_MS] quand on la maintient. À composer en dernier, au-dessus de la carte et des panneaux.
 */
@Composable
internal fun RainLockOverlay(enabled: Boolean, raining: Boolean?, speedKmh: Double?, modifier: Modifier = Modifier) {
    var engaged by remember { mutableStateOf(false) }
    val next = RainLock.engaged(enabled, raining, speedKmh, engaged)
    if (next != engaged) SideEffect { engaged = next }
    var unlocked by remember { mutableStateOf(false) }
    LaunchedEffect(unlocked) {
        if (unlocked) { delay(RainLock.UNLOCK_MS); unlocked = false }
    }
    if (!engaged || unlocked) return

    val c = LocalRoadlyColors.current
    val description = stringResource(R.string.nav_rain_lock_description)
    // Le voile lui-même consomme tout : rien n'atteint la carte ni les panneaux.
    Box(modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); waitForUpOrCancellation()?.consume() } }) {
        Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp)
                .clip(RoadlyShapes.Button).background(c.surfaceElevated).border(1.dp, c.glassBorder, RoadlyShapes.Button)
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        // Relâché avant la fin du délai : rien. Toujours appuyé à l'échéance : l'écran est rendu.
                        if (withTimeoutOrNull(RainLock.HOLD_MS) { waitForUpOrCancellation(); true } == null) unlocked = true
                    }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = c.accentTint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.nav_rain_lock_title), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text(stringResource(R.string.nav_rain_lock_hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }
}
