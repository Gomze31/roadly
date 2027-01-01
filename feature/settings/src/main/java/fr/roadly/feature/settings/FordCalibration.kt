package fr.roadly.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun FordCalibration(selected: Int, names: List<String>, link: fr.roadly.core.navigation.CarScreenPresence, choose: (Int) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ford_calibration", 0) }
    var version by remember { mutableStateOf(prefs.getString("sync", "").orEmpty()) }
    var tested by remember { mutableStateOf(prefs.getInt("tested", 0)) }
    var success by remember { mutableStateOf(prefs.getInt("success", -1)) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(version, { value ->
            version = value.filter { it.isDigit() || it == '.' }.take(12)
            tested = 0
            success = -1
            prefs.edit().putString("sync", version).remove("tested").remove("success").apply()
        }, singleLine = true, label = { Text("Version SYNC relevée dans la voiture") })
        Text("À l’arrêt, avec un guidage actif, vérifiez la flèche et la distance derrière le volant.")
        val live by link.packet.collectAsStateWithLifecycle()
        val history by link.turns.collectAsStateWithLifecycle()
        val connected by link.active.collectAsStateWithLifecycle()
        val status by link.directions.collectAsStateWithLifecycle()
        val ready = connected && status == fr.roadly.core.navigation.CarDirections.SENT && live != null
        Text(if (ready) "Dernier envoi · $live" else "En attente de guidage sur Android Auto",
            style = MaterialTheme.typography.titleMedium)
        if (history.isNotEmpty()) {
            Text("Manœuvres transmises · distance au premier envoi")
            history.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        OutlinedButton(enabled = ready, onClick = link::resendDirections) { Text("Renvoyer la manœuvre") }
        if (success in names.indices) {
            Text("Affichage confirmé par vous · " + names[success])
            if (selected != success) TextButton(onClick = { choose(success) }) { Text("Reprendre ce profil") }
        }
        Button(enabled = ready, onClick = {
            success = selected
            tested = tested and (1 shl selected).inv()
            prefs.edit().putInt("success", success).putInt("tested", tested).apply()
        }) { Text("Je vois la bonne indication") }
        OutlinedButton(onClick = {
            tested = tested or (1 shl selected)
            if (success == selected) success = -1
            prefs.edit().putInt("success", success).putInt("tested", tested).apply()
            names.indices.firstOrNull { (tested and (1 shl it)) == 0 }?.let(choose)
        }) { Text("Indication absente · essayer le profil suivant") }
        if (tested == (1 shl names.size) - 1) Text("Aucun profil confirmé. Partagez le diagnostic depuis Android Auto.")
        if (tested != 0 || success >= 0) TextButton(onClick = {
            tested = 0
            success = -1
            prefs.edit().remove("tested").remove("success").apply()
        }) { Text("Effacer les résultats") }
    }
}
