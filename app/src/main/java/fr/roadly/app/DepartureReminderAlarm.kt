package fr.roadly.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import fr.roadly.core.data.di.ApplicationScope
import fr.roadly.core.data.repository.DepartureReminder
import fr.roadly.core.data.repository.DepartureReminderScheduler
import fr.roadly.core.data.repository.DepartureReminders
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NavigationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Alarme du rappel « Il est temps de partir ». Alarme inexacte (`setAndAllowWhileIdle`) : aucune permission d'alarme exacte,
 * le système peut la servir avec quelques minutes de retard — le texte est calculé au déclenchement, pas à la pose.
 */
@Singleton
class AlarmDepartureReminderScheduler @Inject constructor(@ApplicationContext private val context: Context) : DepartureReminderScheduler {
    override fun schedule(reminder: DepartureReminder) {
        context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.notifyAtEpochMs, pending())
    }

    override fun cancel() {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending())
        context.getSystemService(NotificationManager::class.java)?.cancel(DepartureReminderNotification.NOTIFICATION_ID)
    }

    /** Intent explicite vers le récepteur de l'application (non exporté), immuable. */
    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE, Intent(context, DepartureReminderReceiver::class.java).setAction(DepartureReminderReceiver.ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object { const val REQUEST_CODE = 4301 }
}

/** Alarme servie : affiche la notification du rappel en attente (s'il existe encore) et le retire. */
class DepartureReminderReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun reminders(): DepartureReminders
        @ApplicationScope fun scope(): CoroutineScope
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val app = context.applicationContext
        val deps = EntryPointAccessors.fromApplication(app, Dependencies::class.java)
        val result = goAsync()
        deps.scope().launch {
            try {
                deps.reminders().takeForNotification()?.let { (reminder, minutes) -> DepartureReminderNotification.show(app, reminder, minutes) }
            } finally {
                result.finish()
            }
        }
    }

    companion object { const val ACTION = "fr.roadly.action.DEPARTURE_REMINDER" }
}

object DepartureReminderNotification {
    const val CHANNEL_ID = "departure_reminder"
    const val NOTIFICATION_ID = 4302
    private val clock = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRANCE)

    /** « Départ dans 10 min pour Domicile — arrivée prévue 18 h 30 » ; l'arrivée n'est citée que si elle est connue, « ≈ » si estimée. */
    fun text(context: Context, reminder: DepartureReminder, minutesLeft: Int, zone: ZoneId = ZoneId.systemDefault()): String {
        val name = reminder.destinationName.ifBlank { context.getString(R.string.departure_reminder_destination) }
        val departure = if (minutesLeft >= 1) context.getString(R.string.departure_reminder_in, minutesLeft, name) else context.getString(R.string.departure_reminder_now, name)
        val arrival = reminder.arriveAtEpochMs?.let { clock.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: return departure
        return context.getString(if (reminder.arrivalEstimated) R.string.departure_reminder_arrival_estimated else R.string.departure_reminder_arrival, departure, arrival)
    }

    fun show(context: Context, reminder: DepartureReminder, minutesLeft: Int) {
        // Permission retirée entre-temps : rien à afficher (la bascule de l'accueil l'explique à la pose).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, context.getString(R.string.departure_reminder_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        val body = text(context, reminder, minutesLeft)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(fr.roadly.core.navigation.R.drawable.ic_stat_navigation)
            .setContentTitle(context.getString(R.string.departure_reminder_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openRoute(context, reminder))
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    /**
     * Appui : écran d'itinéraires vers la destination, par le même chemin qu'un lien `geo:` (`ExternalIntents`), donc avec les
     * mêmes validations. Intent explicite vers l'activité de l'application, immuable.
     */
    private fun openRoute(context: Context, reminder: DepartureReminder): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(geoUri(reminder))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, NOTIFICATION_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun geoUri(reminder: DepartureReminder): Uri = Uri.parse(geoUriText(reminder))

    /** `geo:0,0?q=lat,lon(nom)` : forme lue par `ExternalIntents.parse` (testée avec lui). */
    internal fun geoUriText(reminder: DepartureReminder): String {
        val p = reminder.destination
        val coords = String.format(Locale.ROOT, "%.6f,%.6f", p.lat, p.lon)
        val q = if (reminder.destinationName.isBlank()) coords else "$coords(${reminder.destinationName})"
        return "geo:0,0?q=" + URLEncoder.encode(q, "UTF-8")
    }
}

/** Démarrage d'un guidage (écran d'itinéraires, voix, reprise, Android Auto) : on est parti, le rappel n'a plus lieu d'être. */
@Singleton
class DepartureReminderGuidanceWatcher @Inject constructor(
    private val session: NavigationSession,
    private val reminders: DepartureReminders,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            session.state.map { it is NavigationState.Guiding }.distinctUntilChanged().filter { it }.collect { reminders.cancel() }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DepartureReminderAlarmModule {
    @Binds abstract fun departureReminderScheduler(impl: AlarmDepartureReminderScheduler): DepartureReminderScheduler
}
