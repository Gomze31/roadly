package fr.roadly.core.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Dernière commande reçue par la session, quelle que soit l’application émettrice. */
enum class CarRequest {
    NONE, RESOLVING, CHOOSE, PREVIEW, SEARCH, LOCATING, ROUTING, STARTED, ADDED, CONTROL, UNSUPPORTED, FAILED
}

/** État de transmission à Android Auto. Le véhicule ne confirme pas le rendu. */
enum class CarDirections { IDLE, WAITING, SENT, INTERRUPTED }

/**
 * L'écran Android Auto de Roadly est affiché. Le téléphone est alors souvent verrouillé ou sur une autre application : sans
 * service de premier plan `location`, Android suspend la position (demande « inactive ») et la carte de la voiture reste figée.
 * [NavigationService] reste donc au premier plan tant que cet état est vrai.
 */
@Singleton
class CarScreenPresence @Inject constructor() {
    // Un seul destinataire au premier plan. Pas de rejeu après déconnexion.
    private var phoneReceiver: ((String) -> Unit)? = null
    private var phoneSearch: ((String) -> Unit)? = null
    fun bindNavigation(receiver: (String) -> Unit, search: ((String) -> Unit)? = null) {
        phoneReceiver = receiver
        phoneSearch = search
    }

    /** VIEW sans intention de navigation reste une recherche. Aucun remplacement du trajet. */
    fun handOffSearch(action: String?, data: String?): Boolean {
        val receive = phoneSearch ?: return false
        if (!active.value || action != "android.intent.action.VIEW" || data == null || data.length > 2000 ||
            data.any(Char::isISOControl) || !data.startsWith("geo:0,0?")) return false
        val params = data.substringAfter('?').split('&')
        if ("entry=assistant" !in params || params.any { it.substringBefore('=') !in setOf("entry", "q", "z") } ||
            params.count { it.startsWith("q=") && it.length > 2 } != 1) return false
        receive(data)
        return true
    }
    fun unbindNavigation(receiver: (String) -> Unit): Boolean {
        if (phoneReceiver !== receiver) return false
        phoneReceiver = null
        phoneSearch = null
        return true
    }

    // L’assistant peut temporairement masquer la carte. Une session vivante décide du délai.
    private var hiddenReceiver: ((String) -> Boolean)? = null
    fun whileHidden(receiver: ((String) -> Boolean)?) { hiddenReceiver = receiver }

    fun relayHiddenAssistant(action: String?, data: String?): Boolean {
        if (active.value || data == null || data.length > 2000 || data.any(Char::isISOControl) ||
            action !in setOf("androidx.car.app.action.NAVIGATE", "android.intent.action.NAVIGATE") ||
            !data.startsWith("geo:") || "entry=assistant" !in data.substringAfter('?', "").split('&')) return false
        return hiddenReceiver?.invoke(data) == true
    }

    fun handOff(action: String?, data: String?): Boolean {
        val receive = phoneReceiver ?: return false
        if (!active.value || data == null || data.length > 2000 || data.any { it.isISOControl() }) return false
        val uri = when {
            action in setOf("androidx.car.app.action.NAVIGATE", "android.intent.action.NAVIGATE") &&
                data.startsWith("geo:") -> data
            action == "android.intent.action.VIEW" && data.startsWith("geo:") &&
                data.substringAfter('?', "").split('&').filter { it.startsWith("intent=") }.singleOrNull() in
                    setOf("intent=navigation", "intent=add_a_stop", "intent=directions") -> data
            action in setOf("android.intent.action.VIEW", "androidx.car.app.action.NAVIGATE", "android.intent.action.NAVIGATE") &&
                data.startsWith("google.navigation:") ->
                "geo:0,0?" + data.substringAfter(':').removePrefix("?")
            else -> return false
        }
        if (uri.substringBefore('?') == "geo:0,0" && !Regex("[?&]q=[^&]+").containsMatchIn(uri)) return false
        receive(uri)
        return true
    }

    private val _events = MutableStateFlow<List<String>>(emptyList())
    val events = _events.asStateFlow()
    private fun record(text: String) {
        val time = java.time.LocalTime.now().withNano(0)
        _events.value = (_events.value + "$time  $text").takeLast(32)
    }
    fun clearHistory() { lastTurn = null; _turns.value = emptyList(); _events.value = emptyList(); received(CarRequest.NONE) }
    fun diagnostic() = (listOf("Roadly · Android Auto", "Envois ${sent.value} · interruptions ${interruptions.value}") +
        listOf("Surface secondaire active · ${cluster.value > 0}", packet.value ?: "Aucune manœuvre") + turns.value + events.value + "Affichage Ford à confirmer visuellement.").joinToString("\n")

    private val _phoneCommand = MutableStateFlow(false)
    val phoneCommand = _phoneCommand.asStateFlow()
    fun commandFromPhone(value: Boolean) {
        _phoneCommand.value = value
        record(if (value) "Commande via le téléphone" else "Commande via Android Auto")
    }

    private val _cluster = MutableStateFlow(0)
    val cluster = _cluster.asStateFlow()
    fun clusterChanged(attached: Boolean) {
        _cluster.value = (_cluster.value + if (attached) 1 else -1).coerceAtLeast(0)
        record(if (attached) "Surface du combiné connectée" else "Surface du combiné libérée")
        if (attached && directions.value != CarDirections.IDLE) resend?.invoke()
    }

    // Diagnostic en mémoire, sans texte dicté, coordonnées ni identifiant personnel.
    private val _request = MutableStateFlow(CarRequest.NONE)
    val request = _request.asStateFlow()
    fun received(value: CarRequest) {
        if (value == CarRequest.NONE) _phoneCommand.value = false
        if (value != CarRequest.NONE) record(when (value) {
            CarRequest.RESOLVING -> "Résolution de la destination"
            CarRequest.LOCATING -> "Attente du GPS"
            CarRequest.ROUTING -> "Lieu identifié · calcul du trajet"
            CarRequest.STARTED -> "Guidage lancé"
            CarRequest.ADDED -> "Étape ajoutée"
            CarRequest.PREVIEW -> "Aperçu du trajet"
            CarRequest.CHOOSE -> "Sélection nécessaire"
            CarRequest.SEARCH -> "Recherche simple"
            CarRequest.CONTROL -> "Commande du guidage"
            CarRequest.UNSUPPORTED -> "Demande non prise en charge"
            else -> "Échec de la demande"
        })
        _request.value = value
    }

    private val _directions = MutableStateFlow(CarDirections.IDLE)
    val directions = _directions.asStateFlow()
    private val _sent = MutableStateFlow(0)
    val sent = _sent.asStateFlow()
    private val _interruptions = MutableStateFlow(0)
    val interruptions = _interruptions.asStateFlow()

    // Seule la session principale la plus récente peut piloter le guidage.
    private var generation = 0L
    private var revoke: (() -> Unit)? = null
    private var reconnect: (() -> Unit)? = null
    fun reconnectDirections() {
        if (active.value && directions.value != CarDirections.IDLE) {
            record("Resynchronisation demandée")
            reconnect?.invoke()
        }
    }

    fun requestDetails(assistant: Boolean, kind: String) {
        record((if (assistant) "Entrée assistant déclarée" else "Entrée externe") + " · " +
            when (kind) {
                "directions" -> "aperçu"
                "add_a_stop" -> "étape"
                else -> "navigation"
            })
    }

    private var resend: (() -> Unit)? = null
    private val _packet = MutableStateFlow<String?>(null)
    val packet = _packet.asStateFlow()
    private val _turns = MutableStateFlow<List<String>>(emptyList())
    val turns = _turns.asStateFlow()
    private var lastTurn: String? = null
    fun packetSent(description: String, signature: String = description) {
        _packet.value = description
        if (signature != lastTurn) {
            lastTurn = signature
            _turns.value = (_turns.value + description).takeLast(6)
        }
    }
    fun carHost(level: Int) = record("Android Auto · API voiture $level")
    fun hostStopped() = record("Arrêt demandé par Android Auto")
    fun deferredVoice() = record("Commande téléphone en attente du retour de la carte")
    fun discardedVoice() = record("Commande expirée ou remplacée")
    fun recovery() = record("Nouvelle synchronisation automatique après interruption")
    fun resendDirections() { if (active.value) { record("Renvoi manuel"); resend?.invoke() } }
    fun ownsSession(id: Long) = id == generation && revoke != null

    private var clusterNavigation: ((String) -> Unit)? = null

    fun fromCluster(uri: String) {
        if (!active.value || uri.length > 2000 || uri.any(Char::isISOControl) ||
            !(uri.startsWith("geo:") || uri.startsWith("google.navigation:"))) return
        val receive = clusterNavigation ?: return
        record("Navigation relayée depuis la session du combiné")
        receive(uri)
    }

    fun closeSession(id: Long) {
        if (!ownsSession(id)) return
        hiddenReceiver = null
        clusterNavigation = null
        revoke = null
        resend = null
        reconnect = null
    }

    fun startSession(onReplaced: () -> Unit = {}, onResend: () -> Unit = {}, onReconnect: () -> Unit = {}, onClusterNavigation: ((String) -> Unit)? = null): Long {
        hiddenReceiver = null
        generation++
        record("Nouvelle session")
        revoke?.invoke()
        clusterNavigation = onClusterNavigation
        revoke = onReplaced
        resend = onResend
        reconnect = onReconnect
        lastTurn = null
        _turns.value = emptyList()
        _packet.value = null
        received(CarRequest.NONE)
        _sent.value = 0
        _interruptions.value = 0
        _directions.value = CarDirections.IDLE
        return generation
    }

    fun fallback() = record("Refus de l’hôte · nouvel essai sans images ni voies")

    fun report(value: CarDirections) {
        if (value == CarDirections.SENT) _sent.value++
        if (value == CarDirections.INTERRUPTED) _interruptions.value++
        if (_directions.value != value) record(when (value) {
            CarDirections.INTERRUPTED -> "Transmission interrompue"
            CarDirections.SENT -> "Direction transmise à Android Auto"
            CarDirections.WAITING -> "En attente de la manœuvre"
            CarDirections.IDLE -> "Guidage terminé"
        })
        _directions.value = value
    }

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun set(active: Boolean) { _active.value = active }
}
