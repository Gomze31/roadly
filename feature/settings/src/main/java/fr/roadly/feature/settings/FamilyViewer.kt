package fr.roadly.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fr.roadly.core.common.Formatters
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.community.*
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.delay

@Composable
internal fun FamilyViewer(repo: CommunityRepository, host: String) {
    var code by remember(host) { mutableStateOf("") }
    var watching by remember(host) { mutableStateOf(false) }
    var point by remember(host) { mutableStateOf<FamilyPoint?>(null) }
    var info by remember(host) { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, watching, host) {
        if (watching) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (true) {
                    val result = repo.family(code, server = host)
                    point = (result as? Outcome.Success)?.value
                    info = if (result is Outcome.Failure) "Serveur indisponible." else "Aucune position récente pour ce code."
                    delay(15_000)
                }
            } finally { point = null }
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Suivre un proche", style = MaterialTheme.typography.titleMedium)
        if (!watching) {
            OutlinedTextField(code, { code = it.trim().lowercase().take(64) }, singleLine = true,
                label = { Text("Code privé Roadly") })
            Button(onClick = { info = "Connexion…"; watching = true },
                enabled = runCatching { UUID.fromString(code).toString() == code }.getOrDefault(false)) { Text("Suivre") }
        } else {
            val p = point
            if (p == null) Text(info) else {
                val zone = ZoneId.systemDefault()
                val coords = "${p.point.lat},${p.point.lon}"
                Text("À " + Formatters.clockTime(p.atMs, zone) + " · arrivée prévue " + Formatters.clockTime(p.etaMs, zone))
                Text("Position approximative · $coords")
                val context = LocalContext.current
                OutlinedButton(onClick = {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:$coords?q=$coords"))
                    intent.setPackage(context.packageName)
                    runCatching { context.startActivity(intent) }
                }) { Text("Ouvrir dans Roadly") }
            }
            TextButton(onClick = { watching = false; point = null; code = "" }) { Text("Fermer le suivi") }
        }
    }
}
