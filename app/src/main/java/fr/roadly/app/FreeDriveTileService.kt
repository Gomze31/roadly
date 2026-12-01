package fr.roadly.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dagger.hilt.android.AndroidEntryPoint
import fr.roadly.core.navigation.FreeDriveSession
import fr.roadly.core.navigation.FreeDriveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Règles de la tuile, sans Android (testées sur JVM). */
object FreeDriveTilePolicy {
    enum class Tap { OPEN, STOP }

    /** Tuile allumée seulement pendant une conduite libre. */
    fun lit(freeDriveActive: Boolean): Boolean = freeDriveActive

    /** En cours : l'appui arrête. Sinon il ouvre l'application, qui applique les contrôles de départ. */
    fun onTap(freeDriveActive: Boolean): Tap = if (freeDriveActive) Tap.STOP else Tap.OPEN
}

/**
 * Tuile Réglages rapides « Conduite libre ». Elle ne démarre jamais le service elle-même : Android 12+ restreint le démarrage
 * d'un service de localisation hors premier plan, et les contrôles de départ (position, notification, batterie) vivent dans
 * l'application. L'appui ouvre donc Roadly avec [ExternalIntents.ACTION_FREE_DRIVE] ; pendant une conduite libre, il l'arrête.
 */
@AndroidEntryPoint
class FreeDriveTileService : TileService() {
    @Inject lateinit var freeDrive: FreeDriveSession

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch { freeDrive.state.collect { render(it is FreeDriveState.Active) } }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        when (FreeDriveTilePolicy.onTap(freeDrive.state.value is FreeDriveState.Active)) {
            FreeDriveTilePolicy.Tap.STOP -> freeDrive.stop()
            // Téléphone verrouillé : l'écran de conduite libre ne s'ouvre qu'après déverrouillage.
            FreeDriveTilePolicy.Tap.OPEN -> if (isLocked) unlockAndRun(::open) else open()
        }
    }

    private fun render(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (FreeDriveTilePolicy.lit(active)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.shortcut_free_drive)
        tile.contentDescription = getString(if (active) R.string.tile_free_drive_stop else R.string.shortcut_free_drive_long)
        tile.updateTile()
    }

    private fun open() {
        val intent = Intent(this, MainActivity::class.java).setAction(ExternalIntents.ACTION_FREE_DRIVE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, REQUEST_CODE, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        /** Distinct des codes du widget (1 à 4). */
        const val REQUEST_CODE = 5
    }
}
