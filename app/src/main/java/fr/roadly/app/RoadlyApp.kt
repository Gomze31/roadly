package fr.roadly.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import fr.roadly.core.data.di.ApplicationScope
import fr.roadly.core.data.vigilance.VigilanceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import javax.inject.Inject

@HiltAndroidApp
class RoadlyApp : Application() {
    @Inject lateinit var vigilance: dagger.Lazy<VigilanceRepository>
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope
    @Inject lateinit var departureReminderWatcher: DepartureReminderGuidanceWatcher

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        // Carte hors connexion : MapLibre ne télécharge un style que par HTTP, les styles embarqués lui sont servis en local.
        fr.roadly.core.map.OfflineStyleBridge.install(this)
        // Zones de vigilance : base locale remplie au premier lancement puis rafraîchie tous les 30 jours ; un échec réseau est silencieux.
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { vigilance.get().refreshIfStale(System.currentTimeMillis()) } }
        // Rappel « Il est temps de partir » : rétabli après un arrêt du processus, annulé dès qu'un guidage démarre.
        departureReminderWatcher.start()
    }
}
