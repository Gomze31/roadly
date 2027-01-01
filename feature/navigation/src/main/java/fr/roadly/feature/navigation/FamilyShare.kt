package fr.roadly.feature.navigation

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.community.CommunityRepository
import fr.roadly.core.data.community.FamilyPoint
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class FamilyStatus(val active: Boolean = false, val code: String? = null, val message: String = "")

internal class FamilyShare(private val repo: CommunityRepository, private val scope: CoroutineScope,
                           private val sample: () -> FamilyPoint?) {
    val server = repo.familyServer.stateIn(scope, SharingStarted.Eagerly, "")
    private val current = MutableStateFlow(FamilyStatus())
    val status = current.asStateFlow()
    private var running: Job? = null

    fun start() {
        val host = server.value
        if (host.isBlank() || running?.isActive == true || sample() == null) return
        val room = UUID.randomUUID().toString()
        val writer = UUID.randomUUID().toString()
        current.value = FamilyStatus(true, message = "Connexion…")
        running = scope.launch {
            try {
                withTimeoutOrNull(30 * 60_000L) {
                    while (isActive && server.value == host) {
                        val point = sample()
                        if (point == null) current.value = FamilyStatus(true, message = "Position indisponible, envoi suspendu.")
                        else {
                            val result = repo.family(room, writer, point, host)
                            ensureActive()
                            if (result !is Outcome.Success || result.value == null) {
                                current.value = FamilyStatus(message = "Suivi indisponible. Vérifiez le réseau et le module family.sql du serveur.")
                                return@withTimeoutOrNull
                            }
                            current.value = FamilyStatus(true, room, "Partage actif · actualisation toutes les 30 secondes")
                        }
                        delay(30_000)
                    }
                }
                if (current.value.active) current.value = FamilyStatus(message = "Partage terminé.")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { current.value = FamilyStatus(message = "Suivi interrompu.") }
            finally {
                withContext(NonCancellable) {
                    withTimeoutOrNull(5000) { runCatching { repo.family(room, writer, null, host) } }
                }
            }
        }
    }

    fun stop() {
        running?.cancel()
        current.value = FamilyStatus()
    }
}
