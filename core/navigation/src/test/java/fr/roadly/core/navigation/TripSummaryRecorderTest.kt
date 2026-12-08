package fr.roadly.core.navigation

import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Trip
import fr.roadly.core.model.VehicleProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Résumé « Votre trajet » porté par l'enregistreur : en mémoire seulement, jamais dans le trajet enregistré. */
@OptIn(ExperimentalCoroutinesApi::class)
class TripSummaryRecorderTest {
    @get:Rule val folder = TemporaryFolder()

    private val saved = mutableListOf<Trip>()
    private val trips = object : TripRepository {
        override val trips: Flow<List<Trip>> = flowOf(emptyList())
        override suspend fun byId(id: Long): Trip? = null
        override suspend fun save(trip: Trip): Long { saved += trip; return saved.size.toLong() }
        override suspend fun delete(id: Long) = Unit
        override suspend fun clear() = Unit
    }
    private val vehicles = object : VehicleProfileRepository {
        override val profile = flowOf<VehicleProfile?>(null)
        override suspend fun save(profile: VehicleProfile) = Unit
        override suspend fun clear() = Unit
    }

    private fun TestScope.recorder() = RoomTripRecorder(trips, vehicles, FileTripCheckpointStore(folder.root), backgroundScope).also { runCurrent() }

    private val metersPerDegree = 6_371_000.0 * Math.PI / 180.0

    /** Roule plein nord à 10 m/s, un fix par seconde, à partir de [t0] ; rend l'instant du dernier fix. */
    private fun RoomTripRecorder.drive(seconds: Int, t0: Long, fromM: Double = 0.0): Long {
        var t = t0
        for (i in 0..seconds) {
            onFix(LocationFix(GeoPoint(45.0 + (fromM + i * 10.0) / metersPerDegree, 2.0), 0f, 10f, 5f, t, t), t)
            t += 1_000L
        }
        return t - 1_000L
    }

    @Test fun `le resume suit le trajet en cours puis reste disponible apres la fin`() = runTest {
        val r = recorder()
        assertNull(r.liveSummary(0L))
        r.begin("Lyon", 1_000_000L)
        r.drive(10, 1_000_000L)
        // 100 m : trop court, comme pour l'historique.
        assertNull(r.liveSummary(1_010_000L))
        val end = r.drive(49, 1_011_000L, fromM = 110.0)
        val live = r.liveSummary(end)!!
        assertEquals(1_000_000L, live.startedAtMs)
        assertEquals(600.0, live.stats.distanceM, 1.0)
        assertEquals(60_000L, live.stats.movingMs)
        assertEquals(36.0, live.stats.averageMovingKmh!!, 0.1)
        assertEquals(36.0, live.stats.maxSpeedKmh!!, 0.01)
        assertNull(r.lastSummary.value)
        r.end(arrived = true, nowMs = end)
        assertEquals(live, r.lastSummary.value)
        assertNull(r.liveSummary(end))
        assertEquals(1, saved.size)
    }

    @Test fun `un nouveau trajet efface le resume precedent et un trajet trop court n'en laisse pas`() = runTest {
        val r = recorder()
        r.begin("Lyon", 1_000_000L)
        val end = r.drive(60, 1_000_000L)
        r.end(arrived = false, nowMs = end)
        assertEquals(600.0, r.lastSummary.value!!.stats.distanceM, 1.0)
        r.begin("Conduite libre", 2_000_000L)
        assertNull(r.lastSummary.value)
        r.drive(5, 2_000_000L)
        r.end(arrived = false, nowMs = 2_005_000L)
        assertNull(r.lastSummary.value)
    }
}
