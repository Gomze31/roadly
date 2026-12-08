package fr.roadly.core.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import fr.roadly.core.data.db.RoadlyDatabase
import fr.roadly.core.data.logbook.DataStoreVehicleLogbookRepository
import fr.roadly.core.data.logbook.FuelFill
import fr.roadly.core.data.logbook.Logbook
import fr.roadly.core.data.logbook.MaintenanceItem
import fr.roadly.core.data.logbook.OdometerReading
import fr.roadly.core.data.logbook.VehicleLogbook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** DataStore en mémoire (le `DataStore` fichier échoue sous Windows au second `edit`). */
private class MemoryStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val lock = Mutex()
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        lock.withLock { transform(state.value).also { state.value = it } }
}

/** Le carnet du véhicule dans la sauvegarde : aller-retour, compatibilité avec les anciens documents, refus des entrées hors normes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupLogbookTest {
    private lateinit var phone: RoadlyDatabase
    private lateinit var reinstalled: RoadlyDatabase

    @Before fun setUp() {
        phone = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RoadlyDatabase::class.java).allowMainThreadQueries().build()
        reinstalled = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RoadlyDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { phone.close(); reinstalled.close() }

    private fun logbookRepository() = DataStoreVehicleLogbookRepository(MemoryStore()) { 5_000L }
    private fun repository(db: RoadlyDatabase, logbook: DataStoreVehicleLogbookRepository?) =
        RoomBackupRepository(db.favoriteDao(), db.tripDao(), "0.1.215", Dispatchers.Unconfined, { 777L }, logbook = logbook)

    private val service = MaintenanceItem("SERVICE", "SERVICE", null, 20_000, 80_000, 12, 15_000)
    private val custom = MaintenanceItem("abc", "CUSTOM", "Liquide de frein", 19_800, null, 24, null)
    private val fillA = FuelFill("a", 20_300, 10_000, 40.0, 70.0)
    private val fillB = FuelFill("b", 20_320, 10_600, 36.5, 64.1, full = false)

    private fun json(logbook: String) = """{"format":"roadly-backup","formatVersion":1,"logbook":$logbook}""".toByteArray()

    @Test fun `the logbook comes back after a reinstall`() = runBlocking {
        val before = logbookRepository()
        before.setOdometer(82_000); before.upsertMaintenance(service); before.upsertMaintenance(custom); before.addFill(fillA); before.addFill(fillB)
        val out = ByteArrayOutputStream()
        val exported = (repository(phone, before).export { out } as BackupResult.Done).value
        assertEquals(ExportSummary(favorites = 0, trips = 0, maintenance = 2, fills = 2), exported)

        val after = logbookRepository()
        val imported = (repository(reinstalled, after).import { out.toByteArray().inputStream() } as BackupResult.Done).value
        assertEquals(ImportSummary(0, 0, 0, 0, maintenance = 2, fills = 2), imported)
        assertEquals(before.logbook.first(), after.logbook.first())
        assertEquals(VehicleLogbook(OdometerReading(82_000, 5_000), listOf(service, custom), listOf(fillA, fillB)), after.logbook.first())

        // Second import : rien n'est dupliqué.
        repository(reinstalled, after).import { out.toByteArray().inputStream() }
        assertEquals(before.logbook.first(), after.logbook.first())
    }

    @Test fun `an empty logbook adds nothing to the document`() = runBlocking {
        val out = ByteArrayOutputStream()
        repository(phone, logbookRepository()).export { out }
        assertFalse(out.toString(Charsets.UTF_8).contains("logbook"))
        assertNull((BackupCodec.decode(out.toByteArray()) as BackupResult.Done).value.document.logbook)
    }

    @Test fun `a backup written before the logbook existed still imports and leaves the logbook alone`() = runBlocking {
        val old = """{"format":"roadly-backup","formatVersion":1,"exportedAtMs":5,"favorites":[],"trips":[]}""".toByteArray()
        val logbook = logbookRepository()
        logbook.upsertMaintenance(service)
        val result = (repository(reinstalled, logbook).import { old.inputStream() } as BackupResult.Done).value
        assertEquals(ImportSummary(0, 0, 0, 0), result)
        assertEquals(listOf(service), logbook.logbook.first().maintenance)
    }

    @Test fun `invalid rows are dropped and counted`() {
        val doc = json(
            """{"odometer":{"km":-4,"atEpochMs":1},
                "maintenance":[{"id":"SERVICE","kind":"SERVICE","intervalKm":15000},{"id":"x","kind":"BOGUS"},{"id":"y","kind":"CUSTOM","label":"Ok","intervalMonths":99999}],
                "fills":[{"id":"a","epochDay":20300,"odometerKm":10000,"quantity":40.0,"totalEur":70.0},
                         {"id":"b","epochDay":20300,"odometerKm":10000,"quantity":1e9,"totalEur":70.0},
                         {"id":"a","epochDay":20301,"odometerKm":10100,"quantity":5.0,"totalEur":9.0},
                         {"id":"c","epochDay":99999999,"odometerKm":10000,"quantity":40.0,"totalEur":70.0}]}""",
        )
        val decoded = (BackupCodec.decode(doc) as BackupResult.Done).value
        assertEquals(6, decoded.rejectedRows)
        val book = decoded.document.logbook!!
        assertNull(book.odometer)
        assertEquals(listOf("SERVICE"), book.maintenance.map { it.id })
        assertEquals(listOf(fillA), book.fills)
    }

    @Test fun `an oversized logbook is refused`() {
        val fills = (0..Logbook.MAX_FILLS).joinToString(",") { """{"id":"f$it","epochDay":20300,"odometerKm":$it,"quantity":40.0,"totalEur":70.0}""" }
        assertEquals(BackupResult.Failed(BackupError.TOO_LARGE), BackupCodec.decode(json("""{"fills":[$fills]}""")))
        val items = (0..Logbook.MAX_MAINTENANCE).joinToString(",") { """{"id":"m$it","kind":"CUSTOM","label":"e$it"}""" }
        assertEquals(BackupResult.Failed(BackupError.TOO_LARGE), BackupCodec.decode(json("""{"maintenance":[$items]}""")))
        // À la limite exacte : accepté.
        val atCap = (1..Logbook.MAX_FILLS).joinToString(",") { """{"id":"f$it","epochDay":20300,"odometerKm":$it,"quantity":40.0,"totalEur":70.0}""" }
        assertTrue(BackupCodec.decode(json("""{"fills":[$atCap]}""")) is BackupResult.Done)
    }

    @Test fun `a malformed logbook is not a backup, and nothing is imported`() = runBlocking {
        assertEquals(BackupResult.Failed(BackupError.NOT_A_BACKUP), BackupCodec.decode(json("""{"fills":[{"id":"a"}]}""")))
        assertEquals(BackupResult.Failed(BackupError.NOT_A_BACKUP), BackupCodec.decode(json(""""texte"""")))
        assertEquals(BackupResult.Failed(BackupError.NOT_A_BACKUP), BackupCodec.decode(json("""{"fills":[{"id":"a","epochDay":1,"odometerKm":"abc","quantity":1.0,"totalEur":1.0}]}""")))
        val logbook = logbookRepository()
        val result = repository(reinstalled, logbook).import { json("""{"fills":[{"id":"a"}]}""").inputStream() }
        assertEquals(BackupResult.Failed(BackupError.NOT_A_BACKUP), result)
        assertEquals(VehicleLogbook(), logbook.logbook.first())
    }
}
