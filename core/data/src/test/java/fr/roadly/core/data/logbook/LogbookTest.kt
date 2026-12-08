package fr.roadly.core.data.logbook

import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class LogbookTest {
    private fun day(iso: String) = LocalDate.parse(iso).toEpochDay()
    private fun item(kind: MaintenanceKind = MaintenanceKind.SERVICE, lastDay: String? = null, lastKm: Int? = null, months: Int? = null, km: Int? = null) =
        MaintenanceItem(kind.name, kind.name, null, lastDay?.let(::day), lastKm, months, km)
    private fun fill(id: String, date: String, odo: Int, qty: Double, eur: Double, full: Boolean = true) = FuelFill(id, day(date), odo, qty, eur, full)
    private fun trip(startedAt: Long, km: Double, mode: TravelMode = TravelMode.CAR) =
        Trip(1, startedAt, startedAt + 1, "x", km * 1000, 60, 50.0, null, true, emptyList(), mode)

    // ── Échéances ───────────────────────────────────────────────────────────

    @Test fun `due date is the last done date plus the interval in months`() {
        val due = Logbook.due(item(MaintenanceKind.TECHNICAL_INSPECTION, lastDay = "2025-03-15", months = 24), day("2026-12-09"), null)
        assertEquals(day("2027-03-15"), due.dueEpochDay)
        assertEquals(96L, due.daysLeft)
        assertEquals(DueStatus.OK, due.status)
    }

    @Test fun `thirty days before the date is soon, the day after is late`() {
        val it = item(lastDay = "2026-01-10", months = 12)
        assertEquals(DueStatus.OK, Logbook.due(it, day("2026-12-10"), null).status)
        assertEquals(DueStatus.SOON, Logbook.due(it, day("2026-12-11"), null).status)
        assertEquals(DueStatus.SOON, Logbook.due(it, day("2027-01-10"), null).status)
        assertEquals(DueStatus.LATE, Logbook.due(it, day("2027-01-11"), null).status)
    }

    @Test fun `due mileage is the last mileage plus the interval`() {
        val it = item(lastKm = 80_000, km = 15_000)
        assertEquals(Due(null, 95_000, null, 1_001, DueStatus.OK), Logbook.due(it, 0, 93_999))
        assertEquals(DueStatus.SOON, Logbook.due(it, 0, 94_000).status)
        assertEquals(DueStatus.SOON, Logbook.due(it, 0, 95_000).status)
        assertEquals(DueStatus.LATE, Logbook.due(it, 0, 95_001).status)
    }

    @Test fun `whichever of date and mileage comes first decides`() {
        val it = item(lastDay = "2026-06-01", lastKm = 80_000, months = 12, km = 15_000)
        assertEquals(DueStatus.OK, Logbook.due(it, day("2026-12-09"), 85_000).status)
        assertEquals(DueStatus.LATE, Logbook.due(it, day("2026-12-09"), 96_000).status)
        assertEquals(DueStatus.LATE, Logbook.due(it, day("2027-07-01"), 85_000).status)
    }

    @Test fun `nothing is computed from missing data`() {
        assertEquals(Due(null, null, null, null, DueStatus.UNKNOWN), Logbook.due(item(), 100, 50_000))
        assertEquals(DueStatus.UNKNOWN, Logbook.due(item(lastDay = "2026-01-01"), 100, 50_000).status)
        assertEquals(DueStatus.UNKNOWN, Logbook.due(item(months = 12, km = 10_000), 100, 50_000).status)
        // Échéance kilométrique connue, kilométrage courant inconnu : pas de statut.
        val due = Logbook.due(item(lastKm = 80_000, km = 15_000), 100, null)
        assertEquals(95_000, due.dueKm)
        assertNull(due.kmLeft)
        assertEquals(DueStatus.UNKNOWN, due.status)
    }

    @Test fun `month ends are clamped`() {
        assertEquals(day("2027-02-28"), Logbook.due(item(lastDay = "2026-08-31", months = 6), 0, null).dueEpochDay)
    }

    // ── Kilométrage ─────────────────────────────────────────────────────────

    @Test fun `odometer adds car trips recorded after the reading`() {
        val reading = OdometerReading(82_000, atEpochMs = 10_000)
        assertNull(Logbook.odometer(null, listOf(trip(20_000, 12.0))))
        assertEquals(Odometer(82_000, estimated = false), Logbook.odometer(reading, listOf(trip(5_000, 40.0))))
        val trips = listOf(trip(5_000, 40.0), trip(20_000, 12.4), trip(30_000, 30.3, TravelMode.MOTORCYCLE), trip(40_000, 8.0, TravelMode.ELECTRIC_SCOOTER), trip(50_000, 5.0, TravelMode.BICYCLE))
        assertEquals(Odometer(82_043, estimated = true), Logbook.odometer(reading, trips))
    }

    @Test fun `snapshot lists the five standard reminders then custom ones and counts what needs attention`() {
        val book = VehicleLogbook(
            odometer = OdometerReading(95_500, 0),
            maintenance = listOf(
                MaintenanceItem("abc", "CUSTOM", "Liquide de frein", day("2024-01-01"), null, 24, null),
                item(MaintenanceKind.SERVICE, lastKm = 80_000, km = 15_000),
                item(MaintenanceKind.INSURANCE, lastDay = "2026-01-01", months = 12),
            ),
        )
        val now = LocalDate.parse("2026-12-09").atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val snap = Logbook.snapshot(book, emptyList(), now, ZoneOffset.UTC)
        assertEquals(listOf("TECHNICAL_INSPECTION", "SERVICE", "INSURANCE", "TYRES", "TIMING_BELT", "abc"), snap.maintenance.map { it.first.id })
        assertEquals(listOf(DueStatus.UNKNOWN, DueStatus.LATE, DueStatus.SOON, DueStatus.UNKNOWN, DueStatus.UNKNOWN, DueStatus.LATE), snap.maintenance.map { it.second.status })
        assertEquals(2, snap.late)
        assertEquals(1, snap.soon)
    }

    // ── Consommation ────────────────────────────────────────────────────────

    @Test fun `consumption needs two full fills`() {
        assertEquals(FuelStats(emptyList(), null, null, emptyList()), Logbook.fuelStats(emptyList()))
        val one = Logbook.fuelStats(listOf(fill("a", "2026-10-01", 10_000, 40.0, 70.0)))
        assertTrue(one.segments.isEmpty())
        assertNull(one.averagePer100Km)
        assertNull(one.costPerKmEur)
        assertNull(Logbook.profileConsumption(one))
    }

    @Test fun `consumption between two full fills counts the partial fills in between`() {
        val stats = Logbook.fuelStats(listOf(
            fill("d", "2026-10-20", 10_800, 32.0, 56.0),                // complet : 800 km avec 20 + 32 L
            fill("a", "2026-10-01", 10_000, 45.0, 80.0),                // complet de départ (sa quantité ne compte pas)
            fill("c", "2026-10-10", 10_400, 20.0, 36.0, full = false),  // partiel
            fill("b", "2026-09-20", 9_500, 15.0, 27.0, full = false),   // partiel avant le premier complet : ignoré
        ))
        assertEquals(1, stats.segments.size)
        val s = stats.segments.single()
        assertEquals(800, s.distanceKm)
        assertEquals(52.0, s.quantity, 1e-9)
        assertEquals(92.0, s.costEur, 1e-9)
        assertEquals(6.5, s.per100Km, 1e-9)
        assertEquals(6.5, stats.averagePer100Km!!, 1e-9)
        assertEquals(0.115, stats.costPerKmEur!!, 1e-9)
        assertEquals(6.5, Logbook.profileConsumption(stats)!!, 1e-9)
    }

    @Test fun `average is weighted by distance and a trailing partial fill waits for the next full one`() {
        val stats = Logbook.fuelStats(listOf(
            fill("a", "2026-08-01", 10_000, 40.0, 70.0),
            fill("b", "2026-08-15", 10_500, 30.0, 54.0),   // 6,0 L/100 sur 500 km
            fill("c", "2026-09-01", 11_500, 70.0, 126.0),  // 7,0 L/100 sur 1 000 km
            fill("d", "2026-09-10", 11_900, 10.0, 18.0, full = false),
        ))
        assertEquals(6.0, stats.segments[0].per100Km, 1e-9)
        assertEquals(7.0, stats.segments[1].per100Km, 1e-9)
        assertEquals(100.0 / 1500 * 100, stats.averagePer100Km!!, 1e-9)
        assertEquals(180.0 / 1500, stats.costPerKmEur!!, 1e-9)
        assertEquals(6.7, Logbook.profileConsumption(stats)!!, 1e-9)
        assertEquals(listOf(YearMonth.of(2026, 9) to 144.0, YearMonth.of(2026, 8) to 124.0), stats.monthlySpend)
    }

    @Test fun `inconsistent odometers give no figure rather than a wrong one`() {
        val stats = Logbook.fuelStats(listOf(fill("a", "2026-08-01", 10_000, 40.0, 70.0), fill("b", "2026-08-15", 9_000, 30.0, 54.0)))
        assertTrue(stats.segments.isEmpty())
        assertNull(stats.averagePer100Km)
        // Mesure absurde (2 L pour 10 000 km) : rien n'est proposé au profil.
        val absurd = Logbook.fuelStats(listOf(fill("a", "2026-08-01", 10_000, 40.0, 70.0), fill("b", "2026-08-15", 20_000, 2.0, 4.0)))
        assertNull(Logbook.profileConsumption(absurd))
    }

    // ── Bornes et stockage ──────────────────────────────────────────────────

    @Test fun `invalid rows are refused`() {
        assertFalse(Logbook.isValid(fill("a", "2026-08-01", 10_000, 0.0, 70.0)))
        assertFalse(Logbook.isValid(fill("a", "2026-08-01", 10_000, Double.NaN, 70.0)))
        assertFalse(Logbook.isValid(fill("a", "2026-08-01", -1, 40.0, 70.0)))
        assertFalse(Logbook.isValid(fill("a", "2026-08-01", 10_000, 40.0, -1.0)))
        assertFalse(Logbook.isValid(fill("a", "2026-08-01", 10_000, 40.0, Double.POSITIVE_INFINITY)))
        assertFalse(Logbook.isValid(fill("", "2026-08-01", 10_000, 40.0, 70.0)))
        assertFalse(Logbook.isValid(FuelFill("a", -1, 10_000, 40.0, 70.0)))
        assertNull(Logbook.sanitize(MaintenanceItem("x", "UNKNOWN_KIND")))
        assertNull(Logbook.sanitize(MaintenanceItem("x", "CUSTOM", "   ")))
        assertNull(Logbook.sanitize(MaintenanceItem("x", "SERVICE")))            // une échéance d'office porte l'identifiant de son type
        assertNull(Logbook.sanitize(MaintenanceItem("SERVICE", "CUSTOM", "Faux")))
        assertNull(Logbook.sanitize(item(months = 0)))
        assertNull(Logbook.sanitize(item(km = Logbook.MAX_INTERVAL_KM + 1)))
        assertNull(Logbook.sanitize(item(lastKm = -5)))
        assertEquals("a".repeat(Logbook.MAX_LABEL_CHARS), Logbook.sanitize(MaintenanceItem("x", "CUSTOM", "a".repeat(500)))!!.label)
    }

    @Test fun `storage round trip, and a damaged value is an empty logbook`() {
        val book = VehicleLogbook(
            OdometerReading(82_000, 1_000),
            listOf(item(lastDay = "2026-01-01", lastKm = 80_000, months = 12, km = 15_000), MaintenanceItem("abc", "CUSTOM", "Liquide de frein")),
            listOf(fill("a", "2026-08-01", 10_000, 40.0, 70.0), fill("b", "2026-08-15", 10_500, 30.5, 54.2, full = false)),
        )
        assertEquals(book, Logbook.decode(Logbook.encode(book)))
        assertEquals(VehicleLogbook(), Logbook.decode(null))
        assertEquals(VehicleLogbook(), Logbook.decode("{not json"))
        assertEquals(VehicleLogbook(), Logbook.decode("[1,2]"))
    }

    @Test fun `fills are capped, keeping the most recent`() {
        val many = (0 until Logbook.MAX_FILLS + 5).map { FuelFill("f$it", it.toLong(), it, 10.0, 20.0) }
        val clean = Logbook.sanitize(VehicleLogbook(fills = many))
        assertEquals(Logbook.MAX_FILLS, clean.fills.size)
        assertEquals("f5", clean.fills.first().id)
    }

    @Test fun `a fill dated today moves the odometer reading forward, never backward`() {
        val zone = ZoneOffset.UTC
        val now = LocalDate.parse("2026-12-09").atTime(12, 0).toInstant(zone).toEpochMilli()
        val start = VehicleLogbook(odometer = OdometerReading(82_000, 5))
        assertEquals(OdometerReading(82_300, now), Logbook.addFill(start, fill("a", "2026-12-09", 82_300, 40.0, 70.0), now, zone).odometer)
        assertEquals(OdometerReading(82_000, 5), Logbook.addFill(start, fill("a", "2026-12-09", 81_000, 40.0, 70.0), now, zone).odometer)
        assertEquals(OdometerReading(82_000, 5), Logbook.addFill(start, fill("a", "2026-11-01", 82_300, 40.0, 70.0), now, zone).odometer)
        assertEquals(start, Logbook.addFill(start, fill("a", "2026-12-09", 82_300, -1.0, 70.0), now, zone))
    }

    @Test fun `merge adds and updates without deleting`() {
        val current = VehicleLogbook(
            OdometerReading(90_000, 2_000),
            listOf(item(MaintenanceKind.SERVICE, lastKm = 80_000, km = 15_000), item(MaintenanceKind.TYRES, lastKm = 60_000, km = 40_000)),
            listOf(fill("a", "2026-08-01", 10_000, 40.0, 70.0), fill("b", "2026-08-15", 10_500, 30.0, 54.0)),
        )
        val incoming = VehicleLogbook(
            OdometerReading(85_000, 1_000),
            listOf(item(MaintenanceKind.SERVICE, lastKm = 70_000, km = 15_000), item(MaintenanceKind.INSURANCE, lastDay = "2026-01-01", months = 12)),
            listOf(fill("b", "2026-08-15", 10_500, 31.0, 55.0), fill("c", "2026-09-01", 11_000, 33.0, 60.0)),
        )
        val merged = Logbook.merge(current, incoming)
        assertEquals(OdometerReading(90_000, 2_000), merged.odometer)   // le relevé le plus récent l'emporte
        assertEquals(setOf("SERVICE", "TYRES", "INSURANCE"), merged.maintenance.map { it.id }.toSet())
        assertEquals(70_000, merged.maintenance.first { it.id == "SERVICE" }.lastDoneKm)
        assertEquals(listOf("a", "b", "c"), merged.fills.map { it.id })
        assertEquals(31.0, merged.fills.first { it.id == "b" }.quantity, 1e-9)
    }
}
