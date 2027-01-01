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
            var filter by remember { mutableStateOf("") }
            Text("France métropolitaine · touchez une case pour afficher sa zone.")
            val rows = listOf(listOf("", "", "E0_N50", "E5_N50"), listOf("W10_N45","W5_N45","E0_N45","E5_N45"),
                listOf("","W5_N40","E0_N40","E5_N40"))
            for (row in rows) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (tile in row) {
                    if (tile.isEmpty()) Spacer(Modifier.weight(1f))
                    else {
                        val present = (inventory[tile] ?: 0L) > 0
                        val label = when(tile) {
                            "W10_N45" -> "Îles"
                            "W5_N45" -> "Ouest"
                            "E0_N45" -> "Paris"
                            "E5_N45" -> "Est"
                            "E0_N50" -> "Nord"
                            "E5_N50" -> "NE"
                            "W5_N40" -> "SO"
                            "E0_N40" -> "Sud"
                            else -> "SE"
                        }
                        FilledTonalButton(onClick = { filter = if (filter == tile) "" else tile }, enabled = active == null,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp), contentPadding = PaddingValues(2.dp)) {
                            Text((if (present) "✓ " else "") + label)
                        }
                    }
                }
            }
            TextButton(onClick = { filter = "" }, enabled = active == null) { Text("Toutes les zones et outre-mer") }
            RoadNetwork.areas.filterKeys { filter.isEmpty() || it == filter }.forEach { (id, label) ->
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

@Composable
internal fun AddressDownloads(store: fr.roadly.core.data.OfflineAddresses) {
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(mapOf<String, Long>()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(store) { files = store.installed() }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Adresses hors connexion", style = MaterialTheme.typography.titleLarge)
        Text("Base Adresse Nationale · Licence Ouverte 2.0. Prévoyez du Wi-Fi et restez ici pendant l’indexation.")
        OutlinedTextField(code, { code = it.trim().uppercase().take(3) }, singleLine = true,
            enabled = job == null, label = { Text("Département (31, 2A, 974…)") })
        fun launchAction(key: String, remove: Boolean) {
            job = scope.launch {
                message = "Préparation…"
                try {
                    if (remove) store.remove(key) else store.download(key) { message = "$it adresses indexées" }
                    files = store.installed()
                    message = if (remove) "Département supprimé" else "Adresses du $key disponibles"
                } catch (e: CancellationException) { message = "Annulé"; throw e }
                catch (_: Exception) { message = "Opération impossible. Vérifiez le réseau et l’espace disponible." }
                finally { job = null }
            }
        }
        if (job != null) TextButton(onClick = { job?.cancel() }) { Text("Annuler") }
        else OutlinedButton(enabled = fr.roadly.core.data.OfflineAddresses.valid(code),
            onClick = { launchAction(code, false) }) { Text(if (code in files) "Actualiser" else "Télécharger") }
        if (message.isNotBlank()) Text(message)
        files.forEach { (key, bytes) ->
            TextButton(onClick = { launchAction(key, true) }, enabled = job == null) {
                Text("Supprimer le $key · ${bytes / 1_000_000} Mo")
            }
        }
    }
}
