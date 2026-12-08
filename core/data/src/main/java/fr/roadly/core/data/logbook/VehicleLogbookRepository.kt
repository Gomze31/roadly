package fr.roadly.core.data.logbook

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fr.roadly.core.data.repository.TripRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carnet du véhicule (entretien et pleins). Enregistré sur ce téléphone seulement : aucun envoi, aucune notification.
 * Toute écriture passe par les bornes de [Logbook] ; une valeur invalide est ignorée.
 */
interface VehicleLogbookRepository {
    val logbook: Flow<VehicleLogbook>
    /** Relevé du compteur saisi maintenant ; null l'efface (kilométrage inconnu). */
    suspend fun setOdometer(km: Int?)
    suspend fun upsertMaintenance(item: MaintenanceItem)
    suspend fun removeMaintenance(id: String)
    /** Ajoute le plein, ou le remet en place après une suppression annulée (même identifiant). */
    suspend fun addFill(fill: FuelFill)
    suspend fun removeFill(id: String)
    /** Import d'une sauvegarde : ajoute et met à jour, ne supprime rien. */
    suspend fun merge(incoming: VehicleLogbook)
}

@Singleton
class DataStoreVehicleLogbookRepository(
    private val store: DataStore<Preferences>,
    private val nowMs: () -> Long,
) : VehicleLogbookRepository {
    @Inject constructor(store: DataStore<Preferences>) : this(store, System::currentTimeMillis)

    private val key = stringPreferencesKey("vehicle.logbook")

    override val logbook: Flow<VehicleLogbook> = store.data.map { Logbook.decode(it[key]) }

    private suspend fun update(transform: (VehicleLogbook) -> VehicleLogbook) {
        store.edit { p -> p[key] = Logbook.encode(transform(Logbook.decode(p[key]))) }
    }

    override suspend fun setOdometer(km: Int?) = update { book ->
        when {
            km == null -> book.copy(odometer = null)
            km in 0..Logbook.MAX_KM -> book.copy(odometer = OdometerReading(km, nowMs()))
            else -> book
        }
    }

    override suspend fun upsertMaintenance(item: MaintenanceItem) = update { Logbook.upsert(it, item) }
    override suspend fun removeMaintenance(id: String) = update { book -> book.copy(maintenance = book.maintenance.filterNot { it.id == id }) }
    override suspend fun addFill(fill: FuelFill) = update { Logbook.addFill(it, fill, nowMs()) }
    override suspend fun removeFill(id: String) = update { book -> book.copy(fills = book.fills.filterNot { it.id == id }) }
    override suspend fun merge(incoming: VehicleLogbook) = update { Logbook.merge(it, incoming) }
}

/** Carnet prêt à afficher : le kilométrage relevé est prolongé par la distance des trajets enregistrés (lecture seule). */
@Singleton
class VehicleLogbookStatus(
    logbook: VehicleLogbookRepository,
    trips: TripRepository,
    private val nowMs: () -> Long,
) {
    @Inject constructor(logbook: VehicleLogbookRepository, trips: TripRepository) : this(logbook, trips, System::currentTimeMillis)

    val snapshot: Flow<LogbookSnapshot> = combine(logbook.logbook, trips.trips) { book, list -> Logbook.snapshot(book, list, nowMs()) }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VehicleLogbookModule {
    @Binds abstract fun vehicleLogbook(impl: DataStoreVehicleLogbookRepository): VehicleLogbookRepository
}
