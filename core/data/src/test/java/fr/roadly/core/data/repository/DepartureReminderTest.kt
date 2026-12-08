package fr.roadly.core.data.repository

import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DepartureReminderTest {
    private val home = GeoPoint(48.85, 2.35)
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L

    private class FakeStore(initial: DepartureReminder? = null) : DepartureReminderStore {
        val state = MutableStateFlow(initial)
        override val reminder = state
        override suspend fun save(reminder: DepartureReminder) { state.value = reminder }
        override suspend fun clear() { state.value = null }
    }

    private class FakeScheduler : DepartureReminderScheduler {
        val scheduled = mutableListOf<DepartureReminder>()
        var cancels = 0
        override fun schedule(reminder: DepartureReminder) { scheduled += reminder }
        override fun cancel() { cancels++ }
    }

    private fun ok(plan: DeparturePlan, travelSeconds: Double?, now: Long = t0) =
        (DepartureReminderPolicy.schedule("Domicile", home, plan, travelSeconds, now) as ReminderSchedule.Ok).reminder

    // ── Calcul ──

    @Test fun `leave-at notifies ten minutes before the chosen time and estimates the arrival`() {
        val r = ok(DeparturePlan(t0 + 60 * min, arrive = false), travelSeconds = 1_800.0)
        assertEquals(t0 + 60 * min, r.departAtEpochMs)
        assertEquals(t0 + 50 * min, r.notifyAtEpochMs)
        assertEquals(t0 + 90 * min, r.arriveAtEpochMs)
        assertTrue(r.arrivalEstimated)
    }

    @Test fun `leave-at without a known duration announces no arrival`() {
        val r = ok(DeparturePlan(t0 + 60 * min, arrive = false), travelSeconds = null)
        assertEquals(t0 + 50 * min, r.notifyAtEpochMs)
        assertNull(r.arriveAtEpochMs)
    }

    @Test fun `arrive-by departs one travel time earlier and keeps the requested arrival`() {
        val r = ok(DeparturePlan(t0 + 120 * min, arrive = true), travelSeconds = 1_800.0)
        assertEquals(t0 + 90 * min, r.departAtEpochMs)
        assertEquals(t0 + 80 * min, r.notifyAtEpochMs)
        assertEquals(t0 + 120 * min, r.arriveAtEpochMs)
        assertFalse(r.arrivalEstimated)
    }

    @Test fun `arrive-by without a credible duration cannot be computed`() {
        val plan = DeparturePlan(t0 + 120 * min, arrive = true)
        for (bad in listOf(null, 0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY, 49 * 3_600.0)) {
            assertEquals(ReminderSchedule.DurationUnknown, DepartureReminderPolicy.schedule("Domicile", home, plan, bad, t0))
        }
    }

    @Test fun `a departure in ten minutes or less is too soon`() {
        assertEquals(ReminderSchedule.TooSoon, DepartureReminderPolicy.schedule("Domicile", home, DeparturePlan(t0 + 10 * min, false), null, t0))
        assertEquals(ReminderSchedule.TooSoon, DepartureReminderPolicy.schedule("Domicile", home, DeparturePlan(t0 + 30 * min, true), 1_500.0, t0))
        assertTrue(DepartureReminderPolicy.schedule("Domicile", home, DeparturePlan(t0 + 11 * min, false), null, t0) is ReminderSchedule.Ok)
    }

    @Test fun `the destination name is bounded`() {
        assertEquals(DepartureReminderPolicy.MAX_NAME, (DepartureReminderPolicy.schedule("x".repeat(500), home, DeparturePlan(t0 + 60 * min, false), null, t0) as ReminderSchedule.Ok).reminder.destinationName.length)
    }

    @Test fun `minutes announced when the alarm fires`() {
        val r = ok(DeparturePlan(t0 + 60 * min, arrive = false), null)
        assertEquals(10, DepartureReminderPolicy.minutesLeftAtFire(r, r.notifyAtEpochMs))
        assertEquals(7, DepartureReminderPolicy.minutesLeftAtFire(r, r.notifyAtEpochMs + 3 * min))
        assertEquals(0, DepartureReminderPolicy.minutesLeftAtFire(r, r.departAtEpochMs + 2 * min))
        assertNull(DepartureReminderPolicy.minutesLeftAtFire(r, r.departAtEpochMs + 6 * min))
    }

    // ── Codec ──

    @Test fun `codec round trip and rejection of unreadable values`() {
        val r = ok(DeparturePlan(t0 + 120 * min, arrive = true), 1_800.0)
        assertEquals(r, DepartureReminderCodec.decode(DepartureReminderCodec.encode(r)))
        assertNull(DepartureReminderCodec.decode(null))
        assertNull(DepartureReminderCodec.decode("{oops"))
        assertNull(DepartureReminderCodec.decode(DepartureReminderCodec.encode(r.copy(destination = GeoPoint(95.0, 2.0)))))
        assertNull(DepartureReminderCodec.decode(DepartureReminderCodec.encode(r.copy(notifyAtEpochMs = r.departAtEpochMs + 1))))
    }

    // ── Pose et annulation ──

    private fun TestScope.reminders(store: FakeStore, scheduler: FakeScheduler, planner: DeparturePlanner, now: Long = t0) =
        DepartureReminders(store, scheduler, planner, backgroundScope, now = { now }).also { runCurrent() }

    @Test fun `arming stores and schedules the reminder of the current plan`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        planner.set(plan)
        val reminders = reminders(store, scheduler, planner)
        val r = ok(plan, 1_800.0)
        assertTrue(reminders.arm(r))
        assertEquals(r, store.state.value)
        assertEquals(listOf(r), scheduler.scheduled)
    }

    @Test fun `arming is refused for another plan or a past time`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        val reminders = reminders(store, scheduler, planner)
        assertFalse(reminders.arm(ok(plan, null))) // aucun plan
        planner.set(plan)
        assertFalse(reminders.arm(ok(plan, null).copy(notifyAtEpochMs = t0 - 1)))
        assertNull(store.state.value)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test fun `changing the plan cancels the reminder`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        planner.set(plan)
        val reminders = reminders(store, scheduler, planner)
        reminders.arm(ok(plan, null))
        planner.set(DeparturePlan(t0 + 90 * min, false)); runCurrent()
        assertNull(store.state.value)
        assertEquals(1, scheduler.cancels)
    }

    @Test fun `clearing the plan at departure cancels the reminder`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, true)
        planner.set(plan)
        val reminders = reminders(store, scheduler, planner)
        reminders.arm(ok(plan, 600.0))
        planner.clear(); runCurrent()
        assertNull(store.state.value)
        assertEquals(1, scheduler.cancels)
    }

    @Test fun `setting the same plan again keeps the reminder`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        planner.set(plan)
        val reminders = reminders(store, scheduler, planner)
        val r = ok(plan, null)
        reminders.arm(r)
        planner.set(plan.copy()); runCurrent()
        assertEquals(r, store.state.value)
        assertEquals(0, scheduler.cancels)
    }

    @Test fun `explicit cancel - toggle off or guidance start - removes the alarm`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        planner.set(plan)
        val reminders = reminders(store, scheduler, planner)
        reminders.arm(ok(plan, null))
        reminders.cancel()
        assertNull(store.state.value)
        assertEquals(1, scheduler.cancels)
        assertEquals(plan, planner.plan.value) // le plan, lui, reste
    }

    @Test fun `a stored reminder survives process death - plan restored and alarm set again`() = runTest {
        val plan = DeparturePlan(t0 + 60 * min, true)
        val r = ok(plan, 600.0)
        val store = FakeStore(r); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        reminders(store, scheduler, planner)
        assertEquals(plan, planner.plan.value)
        assertEquals(listOf(r), scheduler.scheduled)
        assertEquals(r, store.state.value)
    }

    @Test fun `a stored reminder whose departure has passed is dropped at restart`() = runTest {
        val plan = DeparturePlan(t0 + 60 * min, false)
        val store = FakeStore(ok(plan, null)); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        reminders(store, scheduler, planner, now = t0 + 61 * min)
        assertNull(store.state.value)
        assertNull(planner.plan.value)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test fun `firing consumes the reminder once`() = runTest {
        val store = FakeStore(); val scheduler = FakeScheduler(); val planner = DeparturePlanner()
        val plan = DeparturePlan(t0 + 60 * min, false)
        planner.set(plan)
        val r = ok(plan, null)
        val reminders = reminders(store, scheduler, planner, now = r.notifyAtEpochMs)
        store.save(r)
        assertEquals(r to 10, reminders.takeForNotification())
        assertNull(reminders.takeForNotification())
        assertNull(store.state.value)
    }
}
