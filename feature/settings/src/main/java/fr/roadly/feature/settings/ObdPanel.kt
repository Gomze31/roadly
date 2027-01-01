package fr.roadly.feature.settings

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.component.SettingsGroup
import kotlinx.coroutines.*
import java.util.UUID

// Lecture ponctuelle ou série bornée à l’arrêt. Pas de balayage, de commande constructeur ni de mémoire des appareils.
internal fun estimatedRange(level: Int?, liters: Double?, per100: Double?): Int? {
    if (level == null || level !in 0..255 || liters == null || liters !in 5.0..200.0 ||
        per100 == null || per100 !in 1.0..60.0) return null
    return (liters * level / 255.0 * 100 / per100).toInt()
}

@SuppressLint("MissingPermission")
@Composable
internal fun ObdPanel(profile: fr.roadly.core.model.VehicleProfile? = null) {
    var series by remember { mutableStateOf(false) }
    var capacity by remember { mutableStateOf("") }
    var samples by remember { mutableStateOf(emptyList<Pair<String, Map<String, Int?>>>()) }
    val context = LocalContext.current
    var devices by remember { mutableStateOf(emptyList<BluetoothDevice>()) }
    var selected by remember { mutableStateOf<BluetoothDevice?>(null) }
    var message by remember { mutableStateOf("") }
    fun paired() {
        devices = runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().toList()
        }.getOrDefault(emptyList())
        message = if (devices.isEmpty()) "Activez le Bluetooth et associez votre adaptateur dans Android." else "Choisissez votre adaptateur OBD2."
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) paired() else message = "Accès Bluetooth refusé."
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (selected != null) message = "Lecture interrompue en arrière-plan"
                selected = null
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(selected) {
        val device = selected ?: return@LaunchedEffect
        message = "Lecture du moteur…"
        try {
            readEngine(device, if (series) 10 else 1) { text, data ->
                if (data.values.any { it != null }) {
                    val timestamp = java.time.LocalTime.now().withNano(0).toString()
                    fr.roadly.core.navigation.FuelReserve.clear()
                    samples = (listOf(timestamp to data) + samples).take(10)
                }
                message = text
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Lecture impossible. Vérifiez le contact et l’adaptateur." }
        selected = null
    }
    SettingsGroup("OBD2 · Lecture à l’arrêt", footer = "Adaptateur ELM327 Bluetooth classique déjà associé. Dix relevés maximum en mémoire jusqu’à la fermeture du panneau. Ne sélectionnez pas SYNC.") {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(checked = series, enabled = selected == null, onCheckedChange = { series = it })
                Text("Série de 10 relevés à l’arrêt", Modifier.padding(start = 12.dp))
            }
            if (selected != null) OutlinedButton(onClick = {
                selected = null
                message = "Lecture arrêtée"
            }) { Text("Arrêter la lecture") }
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                else paired()
            }, enabled = selected == null) { Text("Afficher les appareils associés") }
            if (message.isNotBlank()) Text(message)
            if (samples.isNotEmpty()) {
                val rate = samples.first().second["5E"]?.let { it / 20.0 }
                val price = profile?.fuelPriceEur
                if (rate != null && price != null && price > 0 && profile.fuel != fr.roadly.core.model.FuelType.ELECTRIC)
                    Text("Coût au débit actuel · " + fr.roadly.core.common.Formatters.euros(rate * price) + "/h")
                samples.first().second["0D"]?.let { Text("Vitesse au relevé · $it km/h") }
                if (profile != null && profile.fuel != fr.roadly.core.model.FuelType.ELECTRIC && samples.first().second["2F"] != null) {
                    OutlinedTextField(capacity, { fr.roadly.core.navigation.FuelReserve.clear(); capacity = it.take(5) }, label = { Text("Capacité du réservoir en litres") }, singleLine = true)
                    estimatedRange(samples.first().second["2F"], capacity.replace(',', '.').toDoubleOrNull(), profile.consumptionPer100)?.let {
                        Text("Autonomie théorique · $it km selon le profil, sans marge de réserve.")
                        val reading = it
                        OutlinedButton(onClick = { fr.roadly.core.navigation.FuelReserve.use(profile, reading) }) {
                            Text("Utiliser pour comparer les trajets · 30 min")
                        }
                        val active by fr.roadly.core.navigation.FuelReserve.reading.collectAsState()
                        if (active?.rangeKm == reading) Text("Estimation transmise au comparateur · marge de 20 %")

                    }
                }
                samples.forEach { (at, data) ->
                    val level = data["2F"]?.let { "${100 * it / 255} %" }
                    val rate = data["5E"]?.let { "${it / 20.0} L/h" }
                    if (level != null || rate != null) Text(listOfNotNull(at, level, rate).joinToString(" · "))
                }
                TextButton(onClick = { samples = emptyList(); capacity = ""; message = ""; fr.roadly.core.navigation.FuelReserve.clear() }) { Text("Effacer les relevés") }
            }
            devices.forEach { device ->
                TextButton(onClick = { selected = device; devices = emptyList() }) {
                    Text(runCatching { device.name }.getOrNull() ?: "Appareil sans nom")
                }
            }

        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun readEngine(device: BluetoothDevice, count: Int,
    deliver: (String, Map<String, Int?>) -> Unit) = withContext(Dispatchers.IO) {
    val socket = device.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
    val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
        try { delay(25000L + (count - 1) * 6500L) } finally { runCatching { socket.close() } }
    }
    try {
        socket.connect()
        fun request(command: String): String {
            socket.outputStream.write((command + "\r").toByteArray(Charsets.US_ASCII))
            socket.outputStream.flush()
            val response = StringBuilder()
            val input = socket.inputStream
            repeat(1024) {
                val b = input.read()
                if (b < 0 || b == 62) return response.toString()
                response.append(b.toChar())
            }
            error("Réponse trop longue")
        }
        var faults: List<String>? = null
        for (index in 0 until count) {
            ensureActive()
            val values = listOf("0C", "05", "42", "2F", "5E", "0D").associateWith { pid ->
                engineReading(request("01$pid"), pid)
            }
            if (index == 0) faults = storedCodes(request("03"))
            val codes = faults
            val text = buildList {
                fun number(v: Double) = String.format(java.util.Locale.FRANCE, "%.2f", v)
                values["0C"]?.let { add("Moteur · $it tr/min") }
                values["05"]?.let { add("Refroidissement · $it °C") }
                values["42"]?.let { add("Calculateur · " + number(it / 1000.0) + " V") }
                values["2F"]?.let { add("Carburant · " + (100 * it / 255) + " %") }
                values["5E"]?.let {
                    val rate = it / 20.0
                    add("Débit · " + number(rate) + " L/h")
                    val speed = values["0D"]
                    if (speed != null && speed > 5) add("Instantané · " + number(100 * rate / speed) + " L/100 km")
                }
                if (isEmpty()) add("Aucune mesure moteur disponible.")
                add(when {
                    codes == null -> "Codes défauts indisponibles"
                    codes.isEmpty() -> "Aucun code reçu"
                    else -> "Codes mémorisés · " + codes.joinToString()
                })
            }.joinToString("\n")
            withContext(Dispatchers.Main) { deliver(text, values) }
            if (values["0D"] != 0 || index == count - 1) break
            delay(5000L)
        }
    } finally {
        watchdog.cancel()
        runCatching { socket.close() }
    }
}

internal fun engineReading(reply: String, pid: String): Int? {
    if (pid !in setOf("0C", "05", "42", "2F", "5E", "0D")) return null
    val length = if (pid in setOf("0C", "42", "5E")) 8 else 6
    // Certains adaptateurs conservent les en-têtes CAN. Privilégier la réponse moteur 7E8.
    val matches = reply.lineSequence().mapNotNull { raw ->
        val frame = raw.filterNot(Char::isWhitespace).uppercase()
        if (frame.any { it !in "0123456789ABCDEF" }) return@mapNotNull null
        val header = when {
            frame.startsWith("7E8") -> 3
            frame.startsWith("18DAF110") -> 8
            else -> 0
        }
        val payload = if (header == 0) frame else {
            val bytes = frame.drop(header)
            if (bytes.length % 2 != 0 || bytes.length !in (length + 2)..16 ||
                bytes.take(2).toIntOrNull(16) != length / 2) return@mapNotNull null
            bytes.drop(2).take(length)
        }
        payload.takeIf { it.length == length && it.startsWith("41$pid") }
    }.distinct().toList()
    val line = matches.singleOrNull() ?: return null
    val raw = line.substring(4).toInt(16)
    return when (pid) { "0C" -> raw / 4; "05" -> raw - 40; else -> raw }
}

/** Réponse simple à la demande 03, sans en-tête ni trame ISO-TP fragmentée. */
internal fun storedCodes(reply: String): List<String>? {
    val frames = reply.lineSequence().map { it.replace(" ", "").uppercase() }.filter { it.startsWith("43") }.toList()
    var data = frames.singleOrNull()?.drop(2) ?: return null
    if (data.length !in 2..26 || data.any { it !in "0123456789ABCDEF" }) return null
    if (data.length % 4 == 2) {
        val count = data.take(2).toInt(16)
        data = data.drop(2)
        if (count * 4 > data.length || data.drop(count * 4).any { it != '0' }) return null
        data = data.take(count * 4)
    }
    if (data.length % 4 != 0) return null
    return data.chunked(4).filter { it != "0000" }.map {
        val nibble = it.take(1).toInt(16)
        "${"PCBU"[nibble / 4]}${nibble % 4}${it.drop(1)}"
    }
}
