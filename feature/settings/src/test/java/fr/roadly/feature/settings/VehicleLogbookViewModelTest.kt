package fr.roadly.feature.settings

import fr.roadly.core.data.logbook.FuelFill
import fr.roadly.core.data.logbook.Logbook
import fr.roadly.core.data.logbook.MaintenanceItem
import fr.roadly.core.data.logbook.OdometerReading
import fr.roadly.core.data.logbook.VehicleLogbook
import fr.roadly.core.data.logbook.VehicleLogbookRepository
import fr.roadly.core.data.logbook.VehicleLogbookStatus
import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.Trip
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class VehicleLogbookViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeLogbook : VehicleLogbookRepository {
        val state = MutableStateFlow(VehicleLogbook())
        override val logbook: Flow<VehicleLogbook> = state
        override suspend fun setOdometer(km: Int?) = state.update { it.copy(odometer = km?.let { k -> OdometerReading(k, 1_000) }) }
        override suspend fun upsertMaintenance(item: MaintenanceItem) = state.update { Logbook.upsert(it, item) }
        override suspend fun removeMaintenance(id: String) = state.update { b -> b.copy(maintenance = b.maintenance.filterNot { it.id == id }) }
        override suspend fun addFill(fill: FuelFill) = state.update { Logbook.addFill(it, fill, 1_000) }
        override suspend fun removeFill(id: String) = state.update { b -> b.copy(fills = b.fills.filterNot { it.id == id }) }
        override suspend fun merge(incoming: VehicleLogbook) = state.update { Logbook.merge(it, incoming) }
    }

    private class FakeTrips : TripRepository {
        override val trips = MutableStateFlow<List<Trip>>(emptyList())
        override suspend fun byId(id: Long): Trip? = null
        override suspend fun save(trip: Trip): Long = 0
        override suspend fun delete(id: Long) = Unit
        override suspend fun clear() = Unit
    }

    private class FakeVehicle(initial: VehicleProfile?) : VehicleProfileRepository {
        override val profile = MutableStateFlow(initial)
        override suspend fun save(profile: VehicleProfile) { this.profile.value = profile }
        override suspend fun clear() { profile.value = null }
    }

    private val logbook = FakeLogbook()
    private val trips = FakeTrips()
    private fun vm(vehicle: FakeVehicle = FakeVehicle(null)) = VehicleLogbookViewModel(logbook, VehicleLogbookStatus(logbook, trips) { 1_000L }, vehicle)
    private fun day(iso: String) = LocalDate.parse(iso).toEpochDay()

    @Test fun `free text inputs are parsed strictly`() {
        assertEquals(82_000, LogbookInput.km("82 000"))
        assertEquals(82_000, LogbookInput.km("82 000"))
        assertNull(LogbookInput.km("82,5"))
        assertNull(LogbookInput.km("-3"))
        assertNull(LogbookInput.km(""))
        assertNull(LogbookInput.km("99999999999"))
        assertNull(LogbookInput.km((Logbook.MAX_KM + 1).toString()))
        assertNull(LogbookInput.positiveInt("0", 240))
        assertEquals(24, LogbookInput.positiveInt("24", 240))
        assertNull(LogbookInput.positiveInt("241", 240))
        assertEquals(6.4, LogbookInput.decimal("6,4", 500.0)!!, 1e-9)
        assertNull(LogbookInput.decimal("-1", 500.0))
        assertNull(LogbookInput.decimal("NaN", 500.0))
        assertNull(LogbookInput.decimal("501", 500.0))
        assertNull(LogbookInput.decimal("abc", 500.0))
        assertEquals(day("2026-12-09"), LogbookInput.date("09/12/2026"))
        assertEquals(day("2026-12-09"), LogbookInput.date("9-12-2026"))
        assertEquals(day("2026-12-09"), LogbookInput.date("09122026"))
        assertNull(LogbookInput.date("31/02/2026"))
        assertNull(LogbookInput.date("09/12/26"))
        assertNull(LogbookInput.date("12/2026"))
        assertNull(LogbookInput.date("01/01/1960"))
        assertEquals("09/12/2026", LogbookInput.date(day("2026-12-09")))
    }

    @Test fun `an unusable fill is refused and nothing is stored`() = runTest(dispatcher) {
        val vm = vm()
        assertFalse(vm.addFill(null, 10_000, 40.0, 70.0, true))
        assertFalse(vm.addFill(day("2026-10-01"), null, 40.0, 70.0, true))
        assertFalse(vm.addFill(day("2026-10-01"), 10_000, 0.0, 70.0, true))
        assertFalse(vm.addFill(day("2026-10-01"), 10_000, 40.0, null, true))
        assertTrue(logbook.state.value.fills.isEmpty())
        assertTrue(vm.addFill(day("2026-10-01"), 10_000, 40.0, 70.0, true))
        assertEquals(1, logbook.state.value.fills.size)
    }

    @Test fun `a deleted fill can be restored`() = runTest(dispatcher) {
        val vm = vm()
        vm.addFill(day("2026-10-01"), 10_000, 40.0, 70.0, true)
        val fill = logbook.state.value.fills.single()
        vm.removeFill(fill)
        assertTrue(logbook.state.value.fills.isEmpty())
        assertEquals(LogbookUndo.Fill(fill), vm.undo.value)
        vm.undoRemove()
        assertEquals(listOf(fill), logbook.state.value.fills)
        assertNull(vm.undo.value)
    }

    @Test fun `a removed reminder can be restored and an invalid one is refused`() = runTest(dispatcher) {
        val vm = vm()
        assertFalse(vm.saveMaintenance(vm.newCustomItem("   ")))
        val item = vm.newCustomItem("Liquide de frein").copy(intervalMonths = 24)
        assertTrue(vm.saveMaintenance(item))
        vm.removeMaintenance(item)
        assertTrue(logbook.state.value.maintenance.isEmpty())
        vm.undoRemove()
        assertEquals(listOf(item), logbook.state.value.maintenance)
    }

    @Test fun `odometer input`() = runTest(dispatcher) {
        val vm = vm()
        assertFalse(vm.setOdometer("abc"))
        assertNull(logbook.state.value.odometer)
        assertTrue(vm.setOdometer("82 000"))
        assertEquals(82_000, logbook.state.value.odometer?.km)
        assertTrue(vm.setOdometer(""))
        assertNull(logbook.state.value.odometer)
    }

    @Test fun `the measured consumption is offered only with a profile and applied only on request`() = runTest(dispatcher) {
        val profile = VehicleProfile(VehicleType.SEDAN, FuelType.DIESEL, 5.0, 1.8)
        val vehicle = FakeVehicle(profile)
        val vm = vm(vehicle)
        backgroundScope.launch { vm.ui.collect {} }
        assertNull(vm.ui.value.suggestedConsumption)
        vm.addFill(day("2026-10-01"), 10_000, 45.0, 80.0, true)
        vm.addFill(day("2026-10-10"), 10_400, 20.0, 36.0, false)
        vm.addFill(day("2026-10-20"), 10_800, 32.0, 56.0, true)
        assertEquals(6.5, vm.ui.value.suggestedConsumption!!, 1e-9)
        assertEquals(false, vm.ui.value.electric)
        assertEquals(profile, vehicle.profile.value)   // rien n'est modifié sans action explicite
        vm.useMeasuredConsumption()
        assertEquals(profile.copy(consumptionPer100 = 6.5), vehicle.profile.value)
        assertNull(vm.ui.value.suggestedConsumption)   // déjà la valeur du profil : plus rien à proposer

        // Sans profil : aucune proposition (ni type ni énergie inventés).
        val bare = vm(FakeVehicle(null))
        backgroundScope.launch { bare.ui.collect {} }
        assertNull(bare.ui.value.suggestedConsumption)
        assertNull(bare.ui.value.electric)
        assertEquals(6.5, bare.ui.value.stats.averagePer100Km!!, 1e-9)
    }
}
