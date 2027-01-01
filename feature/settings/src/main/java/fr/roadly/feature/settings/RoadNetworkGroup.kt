package fr.roadly.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.roadly.core.map.RoadNetwork
import kotlinx.coroutines.*

@Composable
internal fun RoadNetworkGroup() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var inventory by remember { mutableStateOf(emptyMap<String, Long>()) }
    var active by remember { mutableStateOf<Job?>(null) }
    var selected by remember { mutableStateOf("") }
    var percent by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { inventory = RoadNetwork.inventory(context) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Routes hors connexion", style = MaterialTheme.typography.titleLarge)
        Text("France · ${inventory.values.count { it > 0 }} zones installées · ${inventory.values.sum() / 1_000_000} Mo")
        OutlinedButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Réduire" else "Gérer les zones") }
        if (expanded) {
            Text("BRouter · © contributeurs OpenStreetMap (ODbL). Téléchargez toutes les zones traversées. Prévoyez du Wi-Fi et restez sur cet écran pendant le transfert. Carte, recherche et trafic sont séparés.")
            if (message.isNotBlank()) Text(message)
            RoadNetwork.areas.forEach { (id, label) ->
                HorizontalDivider()
                Text(label, style = MaterialTheme.typography.titleMedium)
                val size = inventory[id] ?: 0L
                Text(id + if (size > 0) " · ${(size + 999999) / 1000000} Mo" else " · non installé")
                if (active != null && id == selected) {
                    Text(if (percent == 100) "Vérification…" else "Téléchargement · $percent %")
                    TextButton(onClick = { active?.cancel() }) { Text("Annuler") }
                } else {
                    fun transfer(remove: Boolean) {
                        selected = id
                        percent = 0
                        message = ""
                        active = scope.launch {
                            try {
                                if (remove) RoadNetwork.remove(context, id)
                                else RoadNetwork.download(context, id) { percent = it }
                                inventory = RoadNetwork.inventory(context)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { message = "$label · vérifiez la connexion et l’espace disponible." }
                            finally { active = null }
                        }
                    }
                    Row {
                        TextButton(onClick = { transfer(false) }, enabled = active == null) {
                            Text(if (size > 0) "Actualiser" else "Télécharger")
                        }
                        if (size > 0) TextButton(onClick = { transfer(true) }, enabled = active == null) { Text("Supprimer") }
                    }
                }
            }
        }
    }
}
