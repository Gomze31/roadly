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

// Lecture ponctuelle uniquement. Pas de balayage, de commande constructeur ni de mémoire des appareils.
@SuppressLint("MissingPermission")
@Composable
internal fun ObdPanel() {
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
    LaunchedEffect(selected) {
        val device = selected ?: return@LaunchedEffect
        message = "Lecture du moteur…"
        message = try {
            readEngine(device)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Lecture impossible. Vérifiez le contact et l’adaptateur." }
        selected = null
    }
    SettingsGroup("OBD2 · Lecture à l’arrêt", footer = "Adaptateur ELM327 Bluetooth classique déjà associé. Mesure ponctuelle, sans enregistrement. Ne sélectionnez pas SYNC.") {
        Column(Modifier.padding(16.dp)) {
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                else paired()
            }, enabled = selected == null) { Text("Afficher les appareils associés") }
            if (message.isNotBlank()) Text(message)
            devices.forEach { device ->
                TextButton(onClick = { selected = device; devices = emptyList() }) {
                    Text(runCatching { device.name }.getOrNull() ?: "Appareil sans nom")
                }
            }
            if (selected != null) TextButton(onClick = { selected = null; message = "Lecture annulée" }) { Text("Annuler") }
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun readEngine(device: BluetoothDevice) = withContext(Dispatchers.IO) {
    val socket = device.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
    val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
        try { delay(15000) } finally { runCatching { socket.close() } }
    }
    try {
        socket.connect()
        fun request(pid: String): String {
            socket.outputStream.write(("01" + pid + "\r").toByteArray(Charsets.US_ASCII))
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
        val rpm = engineReading(request("0C"), "0C")
        val coolant = engineReading(request("05"), "05")
        if (rpm == null && coolant == null) "Aucune mesure moteur disponible."
        else listOfNotNull(rpm?.let { "$it tr/min" }, coolant?.let { "Liquide de refroidissement · $it °C" }).joinToString("\n")
    } finally {
        watchdog.cancel()
        runCatching { socket.close() }
    }
}

internal fun engineReading(reply: String, pid: String): Int? {
    if (pid != "0C" && pid != "05") return null
    val length = if (pid == "0C") 8 else 6
    val line = reply.lineSequence().map { it.replace(" ", "").uppercase() }.firstOrNull {
        it.length == length && it.startsWith("41$pid") && it.all { c -> c in "0123456789ABCDEF" }
    } ?: return null
    val raw = line.substring(4).toInt(16)
    return if (pid == "0C") raw / 4 else raw - 40
}
