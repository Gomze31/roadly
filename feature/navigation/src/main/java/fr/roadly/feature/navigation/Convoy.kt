package fr.roadly.feature.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.community.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ConvoyUi(val code: String? = null, val messages: List<ConvoyMessage> = emptyList(), val error: Boolean = false)

internal class Convoy(private val repo: CommunityRepository, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(ConvoyUi())
    val state = current.asStateFlow()
    private var member = ""
    private var job: Job? = null

    fun join(code: String) {
        if (!validCode(code)) return
        member = UUID.randomUUID().toString()
        current.value = ConvoyUi(code)
        send(ConvoySignal.JOIN)
    }

    fun send(signal: ConvoySignal) {
        val room = current.value.code ?: return
        val sender = member
        job?.cancel()
        job = scope.launch {
            var next: ConvoySignal? = signal
            while (isActive) {
                val result = try { repo.convoy(room, sender, next) }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                ensureActive()
                if (result is Outcome.Success) current.value = ConvoyUi(room, result.value)
                else current.value = current.value.copy(error = true)
                next = null
                delay(15_000)
            }
        }
    }

    fun leave(announce: Boolean = false) {
        job?.cancel()
        val room = current.value.code
        val sender = member
        current.value = ConvoyUi()
        if (announce && room != null) scope.launch {
            try { repo.convoy(room, sender, ConvoySignal.LEAVE) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }

    companion object {
        fun validCode(code: String) = runCatching { UUID.fromString(code).toString() == code }.getOrDefault(false)
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun ConvoyPanel(controller: Convoy, configured: Boolean) {
    val state by controller.state.collectAsState()
    var code by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    HorizontalDivider()
    Text("Convoi", style = MaterialTheme.typography.titleLarge)
    if (!configured) {
        Text("Configurez le serveur communautaire dans les réglages pour échanger des messages de groupe.")
        return
    }
    if (state.code == null) {
        Text("À préparer à l’arrêt. Toute personne ayant le code peut lire et écrire pendant le trajet. Aucune position partagée.")
        OutlinedTextField(code, { code = it.trim().lowercase().take(64) }, label = { Text("Code privé du groupe") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.join(UUID.randomUUID().toString()) }) { Text("Créer") }
            OutlinedButton(onClick = { controller.join(code) }, enabled = Convoy.validCode(code)) { Text("Rejoindre") }
        }
    } else {
        Row {
            TextButton(onClick = { clipboard.setText(AnnotatedString(state.code.orEmpty())) }) { Text("Copier le code") }
            TextButton(onClick = { controller.leave(true) }) { Text("Quitter") }
        }
        if (state.error) Text("Serveur indisponible. Vérifiez le réseau et l’extension Convoi.")
        listOf(ConvoySignal.BREAK, ConvoySignal.WAIT, ConvoySignal.CATCH_UP, ConvoySignal.ARRIVED).forEach { signal ->
            OutlinedButton(onClick = { controller.send(signal) }, modifier = Modifier.fillMaxWidth()) { Text(signal.text) }
        }
        val clock = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
        state.messages.forEach { msg ->
            Text("${clock.format(Instant.ofEpochMilli(msg.time))} · ${msg.author} · ${msg.signal.text}")
        }
    }
}
