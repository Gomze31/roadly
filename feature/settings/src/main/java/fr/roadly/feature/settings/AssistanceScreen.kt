package fr.roadly.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.RoadlyScreen
import fr.roadly.core.designsystem.component.RoadlyTopBar
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.theme.RoadlySpacing

/** Diagnostic local. Seul le texte prévisualisé est transmis au sélecteur Android. */
@Composable
fun AssistanceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { context.versionName() ?: "?" }
    val kinds = listOf(
        Triple(R.string.assist_bug, Icons.Default.BugReport, IconTileStyle.Danger),
        Triple(R.string.assist_idea, Icons.Default.Lightbulb, IconTileStyle.Accent),
        Triple(R.string.assist_other, Icons.Default.MailOutline, IconTileStyle.Brand),
    )
    var kind by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf("") }
    var device by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var checks by remember { mutableStateOf(context.readChecks()) }
    LifecycleResumeEffect(context) {
        checks = context.readChecks()
        onPauseOrDispose { }
    }
    fun open(intent: Intent) {
        failed = runCatching { context.startActivity(intent) }.isFailure
    }
    RoadlyScreen {
        RoadlyTopBar(stringResource(R.string.assist_title), onBack = onBack, backDescription = stringResource(R.string.settings_back), overline = "Roadly $version")
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            SettingsGroup("Sur ce téléphone", footer = "Touchez une ligne pour ouvrir les réglages Android. Ces vérifications restent sur le téléphone.") {
                fun permissions() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
                ListRow("Position précise", subtitle = when {
                    !checks.location -> "Localisation désactivée"
                    !checks.precise -> "Autorisation précise manquante"
                    else -> "Autorisée · réception GPS à vérifier dehors"
                }, icon = Icons.Default.LocationOn, iconStyle = status(checks.location && checks.precise),
                    onClick = { if (checks.location) permissions() else open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) })
                ListRow("Accès Internet", subtitle = if (checks.online) "Connexion validée par Android" else "Connexion non confirmée",
                    icon = Icons.Default.Wifi, iconStyle = status(checks.online), onClick = { open(Intent(Settings.ACTION_WIRELESS_SETTINGS)) })
                ListRow("Notifications", subtitle = if (checks.notifications) "Autorisées" else "Désactivées",
                    icon = Icons.Default.Notifications, iconStyle = status(checks.notifications), divider = false,
                    onClick = { open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) })
            }
            if (failed) Text("Ouverture impossible sur cet appareil.")
            SettingsGroup(stringResource(R.string.assist_group_new), footer = stringResource(R.string.assist_footer)) {
                kinds.forEachIndexed { i, (res, icon, style) ->
                    val label = stringResource(res)
                    ListRow(label, icon = icon, iconStyle = style, divider = i < kinds.lastIndex, onClick = {
                        kind = label
                    })
                }
            }
        }
    }
    kind?.let { label ->
        val body = reportBody(label, version, if (device) "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}" else null, description)
        AlertDialog(
            onDismissRequest = { kind = null },
            title = { Text(label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(description, { description = it.take(1500) }, label = { Text("Description") }, minLines = 2, maxLines = 5)
                    Row(Modifier.toggleable(device, role = Role.Checkbox, onValueChange = { device = it }).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(device, onCheckedChange = null)
                        Text("Inclure le modèle et la version Android", Modifier.padding(start = 8.dp))
                    }
                    Text(body)
                }
            },
            dismissButton = { TextButton(onClick = { kind = null }) { Text("Annuler") } },
            confirmButton = { TextButton(enabled = description.isNotBlank(), onClick = {
                val subject = "Roadly — $label"
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)
                open(Intent.createChooser(send, subject))
                kind = null
            }) { Text("Partager…") } },
        )
    }
}

private data class Checks(val location: Boolean, val precise: Boolean, val online: Boolean, val notifications: Boolean)

private fun Context.readChecks(): Checks {
    val network = getSystemService(android.net.ConnectivityManager::class.java)
    return Checks(
        getSystemService(android.location.LocationManager::class.java)?.isLocationEnabled == true,
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        runCatching { network?.getNetworkCapabilities(network.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) }.getOrNull() == true,
        getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() == true,
    )
}

private fun status(ok: Boolean) = if (ok) IconTileStyle.Accent else IconTileStyle.Danger

internal fun reportBody(kind: String, version: String, device: String?, description: String): String = buildString {
    appendLine(kind)
    appendLine("Roadly $version")
    if (device != null) appendLine(device)
    appendLine()
    append(description.trim())
}
