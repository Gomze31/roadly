package fr.roadly.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fr.roadly.core.data.di.ApplicationScope
import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rappel « Il est temps de partir » : notification locale à [notifyAtEpochMs], soit [DepartureReminderPolicy.LEAD_MS] avant
 * le départ [departAtEpochMs] vers [destinationName]. [plan] est le plan (« Partir à » / « Arriver à ») dont il découle :
 * le rappel ne vaut que pour lui.
 */
data class DepartureReminder(
    val destinationName: String,
    val destination: GeoPoint,
    val departAtEpochMs: Long,
    /** Arrivée prévue ; null = durée du trajet inconnue (« Partir à » sans estimation) : aucune heure n'est alors annoncée. */
    val arriveAtEpochMs: Long?,
    /** Vrai si l'arrivée est déduite d'une durée estimée (« Partir à ») ; faux si c'est l'heure demandée (« Arriver à »). */
    val arrivalEstimated: Boolean,
    val notifyAtEpochMs: Long,
    val plan: DeparturePlan,
)

/** Résultat du calcul d'un rappel. */
sealed interface ReminderSchedule {
    data class Ok(val reminder: DepartureReminder) : ReminderSchedule
    /** L'heure du rappel est déjà passée (départ dans moins de dix minutes, ou passé). */
    data object TooSoon : ReminderSchedule
    /** « Arriver à » sans durée de trajet connue : l'heure de départ ne peut pas être calculée, rien n'est inventé. */
    data object DurationUnknown : ReminderSchedule
}

/** Règles du rappel de départ (pures, testées sur JVM). */
object DepartureReminderPolicy {
    /** Avance de la notification sur le départ. */
    const val LEAD_MS = 10 * 60_000L
    /** Au-delà, une durée de trajet n'est pas crédible : traitée comme inconnue. */
    const val MAX_TRAVEL_SECONDS = 48 * 3_600.0
    /** Alarme servie en retard (appareil en veille, redémarrage) : passé ce délai après le départ, la notification n'a plus de sens. */
    const val LATE_GRACE_MS = 5 * 60_000L
    const val MAX_NAME = 80

    /**
     * Rappel pour [plan] vers [destination]. « Partir à » : départ = heure choisie, arrivée = départ + [travelSeconds] si connue.
     * « Arriver à » : départ = heure d'arrivée − [travelSeconds] (obligatoire).
     */
    fun schedule(destinationName: String, destination: GeoPoint, plan: DeparturePlan, travelSeconds: Double?, nowMs: Long): ReminderSchedule {
        val travelMs = travelSeconds?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_TRAVEL_SECONDS }?.let { (it * 1000).toLong() }
        val departAt = if (plan.arrive) plan.epochMs - (travelMs ?: return ReminderSchedule.DurationUnknown) else plan.epochMs
        val notifyAt = departAt - LEAD_MS
        if (notifyAt <= nowMs) return ReminderSchedule.TooSoon
        val arriveAt = if (plan.arrive) plan.epochMs else travelMs?.let { departAt + it }
        return ReminderSchedule.Ok(
            DepartureReminder(destinationName.trim().take(MAX_NAME), destination, departAt, arriveAt, arrivalEstimated = !plan.arrive, notifyAt, plan),
        )
    }

    /** Le rappel survit-il au plan courant ? Seulement si c'est exactement celui dont il découle (modifié ou effacé : annulé). */
    fun keptWith(reminder: DepartureReminder, plan: DeparturePlan?): Boolean = plan == reminder.plan

    /** Un rappel dont le départ est passé ne sert plus (relu après un arrêt du processus). */
    fun expired(reminder: DepartureReminder, nowMs: Long): Boolean = reminder.departAtEpochMs <= nowMs

    /**
     * Au déclenchement de l'alarme : minutes restantes avant le départ à annoncer (0 = « il est temps de partir »),
     * ou null si l'alarme arrive trop tard pour être utile.
     */
    fun minutesLeftAtFire(reminder: DepartureReminder, nowMs: Long): Int? {
        val left = reminder.departAtEpochMs - nowMs
        if (left < -LATE_GRACE_MS) return null
        return ((left.coerceAtLeast(0) + 30_000L) / 60_000L).toInt()
    }
}

/** Rappel en attente, conservé hors du processus. */
interface DepartureReminderStore {
    val reminder: Flow<DepartureReminder?>
    suspend fun save(reminder: DepartureReminder)
    suspend fun clear()
}

/** Alarme système du rappel. L'implémentation (application) utilise une alarme inexacte : aucune permission n'est requise. */
interface DepartureReminderScheduler {
    fun schedule(reminder: DepartureReminder)
    /** Retire l'alarme et la notification éventuellement affichée. */
    fun cancel()
}

/** Stockage DataStore (JSON) ; une valeur illisible est traitée comme absente. */
@Singleton
class DataStoreDepartureReminderStore @Inject constructor(private val store: DataStore<Preferences>) : DepartureReminderStore {
    private val key = stringPreferencesKey("departure.reminder")
    override val reminder: Flow<DepartureReminder?> = store.data.map { p -> DepartureReminderCodec.decode(p[key]) }
    override suspend fun save(reminder: DepartureReminder) { store.edit { it[key] = DepartureReminderCodec.encode(reminder) } }
    override suspend fun clear() { store.edit { it.remove(key) } }
}

/** Codec JSON de [DepartureReminder] (testé sur JVM) : coordonnées et heures validées à la lecture. */
object DepartureReminderCodec {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Dto(
        val name: String = "", val lat: Double, val lon: Double, val depart: Long, val arrive: Long? = null, val est: Boolean = false,
        val notify: Long, val planAt: Long, val planArrive: Boolean,
    )

    fun encode(r: DepartureReminder): String = json.encodeToString(
        Dto(r.destinationName, r.destination.lat, r.destination.lon, r.departAtEpochMs, r.arriveAtEpochMs, r.arrivalEstimated, r.notifyAtEpochMs, r.plan.epochMs, r.plan.arrive),
    )

    fun decode(text: String?): DepartureReminder? {
        if (text.isNullOrBlank()) return null
        val d = runCatching { json.decodeFromString<Dto>(text) }.getOrNull() ?: return null
        if (d.lat !in -90.0..90.0 || d.lon !in -180.0..180.0) return null
        if (d.depart <= 0 || d.notify <= 0 || d.notify > d.depart || d.planAt <= 0) return null
        if (d.arrive != null && d.arrive < d.depart) return null
        return DepartureReminder(
            d.name.take(DepartureReminderPolicy.MAX_NAME), GeoPoint(d.lat, d.lon), d.depart, d.arrive, d.est, d.notify, DeparturePlan(d.planAt, d.planArrive),
        )
    }
}

/**
 * Rappel de départ : un seul à la fois, lié au plan de [DeparturePlanner].
 * - posé par [arm] (bascule « Me prévenir ») ;
 * - annulé dès que le plan change ou est effacé (l'écran d'itinéraires l'efface au départ), par [cancel] (bascule, démarrage
 *   d'un guidage) ou une fois la notification affichée ([takeForNotification]) ;
 * - conservé hors du processus : au redémarrage, le plan en mémoire est rétabli depuis le rappel et l'alarme reposée.
 */
@Singleton
class DepartureReminders(
    private val store: DepartureReminderStore,
    private val scheduler: DepartureReminderScheduler,
    private val planner: DeparturePlanner,
    scope: CoroutineScope,
    private val now: () -> Long,
) {
    @Inject constructor(
        store: DepartureReminderStore, scheduler: DepartureReminderScheduler, planner: DeparturePlanner, @ApplicationScope scope: CoroutineScope,
    ) : this(store, scheduler, planner, scope, System::currentTimeMillis)

    private val mutex = Mutex()

    /** Rappel en attente ; null = aucun. */
    val pending: Flow<DepartureReminder?> = store.reminder

    init {
        scope.launch {
            restore()
            planner.plan.collect { plan ->
                mutex.withLock {
                    val r = store.reminder.first()
                    if (r != null && !DepartureReminderPolicy.keptWith(r, plan)) drop()
                }
            }
        }
    }

    /** Après un arrêt du processus : rappel périmé effacé ; sinon plan rétabli (s'il n'y en a pas) et alarme reposée. */
    private suspend fun restore() = mutex.withLock {
        val r = store.reminder.first() ?: return@withLock
        if (DepartureReminderPolicy.expired(r, now())) { drop(); return@withLock }
        if (planner.plan.value == null) planner.set(r.plan)
        scheduler.schedule(r)
    }

    /** Pose [reminder] ; refusé (faux) s'il ne correspond plus au plan courant ou si son heure est passée. */
    suspend fun arm(reminder: DepartureReminder): Boolean = mutex.withLock {
        if (!DepartureReminderPolicy.keptWith(reminder, planner.plan.value) || reminder.notifyAtEpochMs <= now()) return@withLock false
        store.save(reminder)
        scheduler.schedule(reminder)
        true
    }

    suspend fun cancel() = mutex.withLock { drop() }

    /**
     * Alarme déclenchée : retire le rappel et renvoie ce qu'il faut annoncer (rappel, minutes avant le départ), ou null s'il n'y a
     * plus rien à annoncer (annulé entre-temps, ou alarme servie trop tard).
     */
    suspend fun takeForNotification(): Pair<DepartureReminder, Int>? = mutex.withLock {
        val r = store.reminder.first() ?: return@withLock null
        store.clear()
        DepartureReminderPolicy.minutesLeftAtFire(r, now())?.let { r to it }
    }

    private suspend fun drop() {
        store.clear()
        scheduler.cancel()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DepartureReminderModule {
    @Binds abstract fun departureReminderStore(impl: DataStoreDepartureReminderStore): DepartureReminderStore
}
