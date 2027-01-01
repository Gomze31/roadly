package fr.roadly.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import fr.roadly.core.navigation.CarRequest
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.navigation.CarDirections
import fr.roadly.core.navigation.CarScreenPresence
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing

/** Constate sur le téléphone ce qui conditionne l'affichage de Roadly dans Android Auto. */
internal object AndroidAutoProbe {
    fun facts(context: Context): AndroidAutoFacts {
        val pm = context.packageManager
        val carService = runCatching {
            pm.queryIntentServices(Intent("androidx.car.app.CarAppService").setPackage(context.packageName), 0).isNotEmpty()
        }.getOrDefault(false)
        @Suppress("DEPRECATION")
        val autoVersion = try { pm.getPackageInfo(AndroidAutoReadiness.ANDROID_AUTO_PACKAGE, 0).versionName ?: "?" } catch (e: PackageManager.NameNotFoundException) { null }
        val source = runCatching { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) pm.getInstallSourceInfo(context.packageName) else null }.getOrNull()
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) source?.installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(context.packageName)
        }.getOrNull()
        // Android 10 : pas de paquet « initiateur », Android Auto lit l'installateur.
        val initiating = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) source?.initiatingPackageName else installer
        @Suppress("DEPRECATION")
        val version = runCatching { pm.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        return AndroidAutoFacts(carService, autoVersion, installer, version, initiating)
    }

    /**
     * Android Auto n'a pas d'icône sur les téléphones récents. Ses propres réglages (où se trouvent « Version » et le menu
     * développeur) s'ouvrent par `APPLICATION_PREFERENCES` (vérifié sur le HONOR Magic 8 Pro, Android Auto 17.9) ; sinon son
     * écran de lancement, sinon sa fiche dans les réglages Android.
     */
    fun open(context: Context) {
        val pkg = AndroidAutoReadiness.ANDROID_AUTO_PACKAGE
        val prefs = Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(pkg)
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        for (intent in listOfNotNull(prefs, launch, details, Intent(Settings.ACTION_SETTINGS))) {
            try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: ActivityNotFoundException) { continue } catch (e: SecurityException) { continue }
        }
    }
}

/** Réglages › Android Auto : diagnostic et marche à suivre pour faire apparaître Roadly dans la voiture. */
@Composable
internal fun AndroidAutoGroup(carScreen: CarScreenPresence) {
    val visible by carScreen.active.collectAsStateWithLifecycle()
    val cluster by carScreen.cluster.collectAsStateWithLifecycle()
    val packet by carScreen.packet.collectAsStateWithLifecycle()
    val sent by carScreen.sent.collectAsStateWithLifecycle()
    val interruptions by carScreen.interruptions.collectAsStateWithLifecycle()
    val directions by carScreen.directions.collectAsStateWithLifecycle()
    val request by carScreen.request.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val c = LocalRoadlyColors.current
    var facts by remember { mutableStateOf(AndroidAutoProbe.facts(context)) }
    var notifications by remember { mutableStateOf(false) }
    var showSteps by remember { mutableStateOf(false) }
    // Réévalué au retour au premier plan (après être passé par les réglages d'Android Auto).
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            facts = AndroidAutoProbe.facts(context)
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            notifications = manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(fr.roadly.core.navigation.GUIDANCE_CHANNEL_ID)?.importance != android.app.NotificationManager.IMPORTANCE_NONE
        }
    }

    SettingsGroup("Guidage en voiture") {
        ListRow(
            "Écran central",
            subtitle = if (visible) "Roadly est affiché dans Android Auto." else "Ouvrez Roadly sur l’écran de la voiture.",
            icon = Icons.Default.DirectionsCar,
            chevron = false,
        )
        ListRow(
            "Derrière le volant", subtitleLines = 5,
            subtitle = when (directions) {
                CarDirections.IDLE -> "Lancez un itinéraire pour transmettre la prochaine manœuvre."
                CarDirections.WAITING -> "Manœuvre en attente du signal GPS ou du calcul du trajet."
                CarDirections.SENT -> "Direction et distance envoyées à Android Auto. Leur affichage dépend du véhicule."
                CarDirections.INTERRUPTED -> "Envoi interrompu. Roadly réessaiera à la prochaine mise à jour."
            },
            icon = when (directions) {
                CarDirections.SENT -> Icons.Default.CheckCircle
                CarDirections.INTERRUPTED -> Icons.Default.Warning
                else -> Icons.Default.DirectionsCar
            },
            chevron = false,
            divider = sent > 0 || interruptions > 0,
        )
        if (visible && directions != CarDirections.IDLE) ListRow(
            "Renvoyer la manœuvre",
            subtitle = "À l’arrêt, vérifiez le combiné après l’envoi. " + (packet ?: "En attente de la première direction."),
            subtitleLines = 5, chevron = false, onClick = carScreen::resendDirections,
        )
        if (visible && directions != CarDirections.IDLE) ListRow(
            "Resynchroniser le combiné",
            subtitle = "À l’arrêt, si le renvoi ne suffit pas. Relance la transmission Android Auto sans recalculer la route.",
            subtitleLines = 5, chevron = false, onClick = carScreen::reconnectDirections,
        )
        if (sent > 0 || interruptions > 0) ListRow(
            "Dernière session Android Auto",
            subtitle = "Envois de guidage · $sent\nInterruptions · $interruptions\n" +
                (if (cluster > 0) "Surface de carte du combiné connectée." else "Pas de surface secondaire. Les flèches restent possibles.") +
                "\nLe véhicule ne confirme pas l’affichage.",
            subtitleLines = 5, chevron = false, divider = false,
        )
    }
    if (!notifications) SettingsGroup("Notifications de guidage") {
        ListRow(
            "Notifications désactivées",
            subtitle = "Touchez pour vérifier les autorisations et le canal de guidage. Le rappel Android Auto peut être masqué.",
            subtitleLines = 5, icon = Icons.Default.Warning, divider = false,
            onClick = {
                val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                try { context.startActivity(settings) } catch (_: ActivityNotFoundException) { AndroidAutoProbe.open(context) }
            },
        )
    }
    val viaPhone by carScreen.phoneCommand.collectAsStateWithLifecycle()
    SteeringWheelDiagnostic(request, viaPhone) { carScreen.clearHistory() }
    val log by carScreen.events.collectAsStateWithLifecycle()
    if (log.isNotEmpty()) SettingsGroup("Historique du guidage") {
        ListRow("Dernières étapes", subtitle = log.takeLast(7).joinToString("\n"), subtitleLines = 15, chevron = false)
        ListRow("Partager le diagnostic", subtitle = "32 événements au maximum, sans adresse ni coordonnées.",
            subtitleLines = 3, onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, carScreen.diagnostic())
                try { context.startActivity(Intent.createChooser(send, "Diagnostic Android Auto")) }
                catch (_: ActivityNotFoundException) { android.widget.Toast.makeText(context, "Partage indisponible", android.widget.Toast.LENGTH_SHORT).show() }
            })
        ListRow("Effacer le journal", onClick = carScreen::clearHistory, chevron = false)
    }
    SettingsGroup("Android Auto") {
        AndroidAutoReadiness.checks(facts).forEach { check ->
            ListRow(
                check.title, subtitle = check.detail,
                icon = when (check.status) { CheckStatus.OK -> Icons.Default.CheckCircle; CheckStatus.ACTION -> Icons.Default.Warning; CheckStatus.BLOCKING -> Icons.Default.ErrorOutline },
                iconStyle = when (check.status) { CheckStatus.OK -> IconTileStyle.Brand; CheckStatus.ACTION -> IconTileStyle.Warning; CheckStatus.BLOCKING -> IconTileStyle.Danger },
                onClick = if (check.status != CheckStatus.OK) ({ showSteps = !showSteps }) else null,
            )
        }
        ListRow("Faire apparaître Roadly dans la voiture", subtitle = "Marche à suivre (${AndroidAutoReadiness.steps.size} étapes)", icon = Icons.Default.DirectionsCar, onClick = { showSteps = !showSteps }, chevron = false, trailing = { ExpandArrow(showSteps) }, divider = false)
        ExpandableContent(showSteps) {
            Column(verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                AndroidAutoReadiness.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                    GlassButton("Shizuku", onClick = { openUrl(context, AndroidAutoReadiness.SHIZUKU_PLAY_URL) }, style = GlassButtonStyle.Secondary)
                    GlassButton("UnknownAuto", onClick = { openUrl(context, AndroidAutoReadiness.UNKNOWN_AUTO_URL) }, style = GlassButtonStyle.Secondary)
                    GlassButton("APK de Roadly", onClick = { openUrl(context, AndroidAutoReadiness.ROADLY_RELEASES_URL) }, style = GlassButtonStyle.Secondary)
                    GlassButton("Ouvrir Android Auto", onClick = { AndroidAutoProbe.open(context) }, style = GlassButtonStyle.Secondary)
                }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
internal fun SteeringWheelDiagnostic(request: CarRequest, viaPhone: Boolean = false, onReset: () -> Unit) {
    val c = LocalRoadlyColors.current
    SettingsGroup("Commandes au volant") {
        Column(Modifier.padding(RoadlySpacing.m), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
            Text("Gemini et Android Auto", style = MaterialTheme.typography.titleMedium, color = c.textPrimary,
                modifier = Modifier.semantics { heading() })
            Text("À l’arrêt, ouvrez Roadly sur l’écran de la voiture en dernier. Maintenez le bouton vocal du volant jusqu’au signal, puis donnez le numéro, la rue et la ville.",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            Text("« Navigue vers le 10 rue de la Paix à Paris. »", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            if (request != CarRequest.NONE) Text(
                if (viaPhone) "Transmise par le téléphone à la voiture." else "Reçue directement dans Android Auto.",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
            )
            Text(when (request) {
                CarRequest.NONE -> "Aucune commande reçue. Si un autre GPS répond, relancez Roadly depuis Android Auto."
                CarRequest.RESOLVING -> "Commande reçue. Recherche de l’adresse…"
                CarRequest.LOCATING -> "Commande reçue. En attente de la position GPS…"
                CarRequest.ROUTING -> "Commande reçue. Calcul du trajet…"
                CarRequest.PREVIEW -> "Aperçu demandé. Choisissez un trajet dans la voiture pour partir."
                CarRequest.CHOOSE -> "Confirmez le lieu sur l’écran de la voiture."
                CarRequest.SEARCH -> "Recherche reçue. Pour démarrer le guidage, dites « Navigue vers »."
                CarRequest.STARTED -> "Dernière commande reçue. Guidage lancé."
                CarRequest.ADDED -> "Étape ajoutée au trajet."
                CarRequest.CONTROL -> "Commande de navigation reçue."
                CarRequest.UNSUPPORTED -> "Commande reçue mais indisponible en voiture."
                CarRequest.FAILED -> "Commande reçue sans démarrage du guidage. Vérifiez le GPS, la connexion et l’adresse."
            }, color = c.textPrimary, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (request != CarRequest.NONE) {
                GlassButton("Effacer le résultat", onClick = onReset, style = GlassButtonStyle.Secondary)
            }
        }
    }
}
