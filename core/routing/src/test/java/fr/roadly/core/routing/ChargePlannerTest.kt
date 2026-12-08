package fr.roadly.core.routing

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargePlannerTest {
    /** Tronçons (km, km/h) ; à 90 km/h le facteur de consommation électrique vaut 1,0. */
    private fun route(vararg legs: Pair<Double, Double>): Route {
        val km = legs.sumOf { it.first }
        return Route(
            "r", RouteCosting.FASTEST, km * 1000, legs.sumOf { it.first / it.second * 3600 }, listOf(GeoPoint(43.6, 1.4), GeoPoint(43.2, 2.3)),
            legs.map { (k, v) -> Maneuver(ManeuverType.CONTINUE, "x", null, k * 1000, k / v * 3600, 0, null) }, false, "fake",
        )
    }

    private fun charger(id: String, km: Double, kw: Int, detourKm: Double = 0.0, down: Boolean = false) =
        ChargeCandidate(id, "Borne $id", km * 1000, kw, detourKm * 1000, down)

    /** 18 kWh/100 km, 60 kWh, départ à 80 % (48 kWh) : 233 km avant d'entamer la réserve de 10 % (6 kWh). */
    private fun plan(route: Route, chargers: List<ChargeCandidate>, vehicleKw: Double? = null) =
        ChargePlanner.plan(EvRange.profile(route, 18.0)!!, 18.0, 60.0, 80, chargers, vehicleKw)

    @Test fun `no plan when the arrival charge already respects the reserve`() {
        assertEquals(ChargePlan.NotNeeded, plan(route(100.0 to 90.0), listOf(charger("a", 50.0, 150))))
        // 233 km : 48 − 41,94 kWh = 10,1 % ; 234 km : sous la réserve.
        assertEquals(ChargePlan.NotNeeded, plan(route(233.0 to 90.0), emptyList()))
        assertEquals(ChargePlan.Infeasible, plan(route(234.0 to 90.0), emptyList()))
    }

    @Test fun `one stop - as far as the reserve allows, the last stop only charges what the arrival needs`() {
        val p = plan(route(400.0 to 90.0), listOf(charger("near", 100.0, 150), charger("slow", 200.0, 50), charger("far", 220.0, 150), charger("beyond", 240.0, 300))) as ChargePlan.Stops
        val s = p.stops.single()
        assertEquals("far", s.candidate.id)
        assertEquals(14, s.arrivalPct)            // 48 − 39,6 = 8,4 kWh
        assertEquals(69, s.targetPct)             // 180 km restants (32,4 kWh) + réserve 10 % + marge 5 % = 41,4 kWh
        assertEquals(33.0, s.addedKwh, 1e-6)
        assertEquals(100.0, s.powerKw, 0.0)       // 150 kW plafonnés à 100 kW : véhicule inconnu
        assertEquals(20, s.minutes)               // 33 kWh à 100 kW = 19,8 min
        assertEquals(15, p.arrivalPct)
        assertEquals(20, p.totalMinutes)
    }

    @Test fun `the most powerful charger near the end of the range is preferred, and a known vehicle limit is used`() {
        val chargers = listOf(charger("power", 205.0, 300), charger("far", 220.0, 50))
        val p = plan(route(400.0 to 90.0), chargers) as ChargePlan.Stops
        assertEquals(listOf("power"), p.stops.map { it.candidate.id })
        val limited = plan(route(400.0 to 90.0), chargers, vehicleKw = 50.0) as ChargePlan.Stops
        // À puissance retenue égale (50 kW), la plus lointaine.
        assertEquals(listOf("far"), limited.stops.map { it.candidate.id })
        assertEquals(50.0, limited.stops.single().powerKw, 0.0)
    }

    @Test fun `two stops charge to 80 percent, with the time added up`() {
        val p = plan(route(650.0 to 90.0), listOf(charger("a", 200.0, 150), charger("b", 420.0, 150))) as ChargePlan.Stops
        assertEquals(listOf("a", "b"), p.stops.map { it.candidate.id })
        assertEquals(listOf(20, 14), p.stops.map { it.arrivalPct })
        assertEquals(listOf(80, 80), p.stops.map { it.targetPct })
        assertEquals(listOf(22, 24), p.stops.map { it.minutes })   // 36 kWh et 39,6 kWh à 100 kW
        assertEquals(46, p.totalMinutes)
        assertEquals(11, p.arrivalPct)                             // 48 − 41,4 = 6,6 kWh
    }

    @Test fun `preferring power never costs an extra stop`() {
        // Par « power » (210 km), il faudrait trois arrêts ; par « far » (230 km), deux suffisent.
        val chargers = listOf(charger("power", 210.0, 300), charger("far", 230.0, 50), charger("c", 400.0, 150), charger("b", 450.0, 150), charger("d", 600.0, 150))
        val p = plan(route(650.0 to 90.0), chargers) as ChargePlan.Stops
        assertEquals(listOf("far", "b"), p.stops.map { it.candidate.id })
    }

    @Test fun `no plan is faked when no known charger is within reach`() {
        assertEquals(ChargePlan.Infeasible, plan(route(400.0 to 90.0), listOf(charger("too-far", 300.0, 150))))
        // Atteignable, mais trop loin de l'arrivée même à 80 % : 380 km restants.
        assertEquals(ChargePlan.Infeasible, plan(route(400.0 to 90.0), listOf(charger("too-early", 20.0, 150))))
        // Détour compris, la borne ferait entamer la réserve : 230 km + 5 km d'aller.
        assertEquals(ChargePlan.Infeasible, plan(route(400.0 to 90.0), listOf(charger("detour", 230.0, 150, detourKm = 10.0))))
    }

    @Test fun `out of service chargers are skipped`() {
        val p = plan(route(400.0 to 90.0), listOf(charger("ok", 180.0, 50), charger("down", 220.0, 300, down = true))) as ChargePlan.Stops
        val s = p.stops.single()
        assertEquals("ok", s.candidate.id)
        assertEquals(26, s.arrivalPct)   // 48 − 32,4 = 15,6 kWh
        assertEquals(80, s.targetPct)    // 220 km restants : il faudrait 81 %, plafonné à 80 %
        assertEquals(39, s.minutes)      // 32,4 kWh à 50 kW = 38,9 min
        assertEquals(14, p.arrivalPct)
        assertEquals(ChargePlan.Infeasible, plan(route(400.0 to 90.0), listOf(charger("down", 220.0, 300, down = true))))
    }

    @Test fun `the reserve is respected on every leg, motorway speed and detours included`() {
        val r = route(40.0 to 50.0, 500.0 to 130.0, 60.0 to 80.0, 250.0 to 110.0)
        val profile = EvRange.profile(r, 18.0)!!
        val chargers = (1..27).map { charger("c$it", it * 30.0, if (it % 3 == 0) 150 else 50, detourKm = (it % 4) * 1.0, down = it % 5 == 0) }
        val p = ChargePlanner.plan(profile, 18.0, 60.0, 80, chargers) as ChargePlan.Stops
        assertTrue("plusieurs arrêts : ${p.stops.size}", p.stops.size >= 3)
        assertTrue(p.stops.none { it.candidate.outOfService })
        assertEquals(p.stops.map { it.candidate.alongM }.sorted(), p.stops.map { it.candidate.alongM })
        // Recalcul indépendant, tronçon par tronçon.
        var energy = 48.0
        var pos = 0.0
        for (s in p.stops) {
            val half = s.candidate.detourM / 2 / 100_000.0 * 18.0
            energy -= profile.kwhAt(s.candidate.alongM) - profile.kwhAt(pos) + half
            assertTrue("réserve entamée avant ${s.candidate.id} : $energy kWh", energy >= 6.0 - 1e-6)
            assertTrue(s.arrivalPct >= ChargePlanner.RESERVE_PCT)
            assertTrue(s.targetPct <= ChargePlanner.TARGET_PCT && s.targetPct > s.arrivalPct)
            assertEquals(energy + s.addedKwh, 60.0 * s.targetPct / 100, 0.31)   // charge visée affichée, arrondie au %
            assertTrue(s.minutes >= s.addedKwh / s.powerKw * 60 - 1e-6)
            energy += s.addedKwh - half
            pos = s.candidate.alongM
        }
        energy -= profile.totalKwh - profile.kwhAt(pos)
        assertTrue("réserve entamée à l'arrivée : $energy kWh", energy >= 6.0 - 1e-6)
        assertEquals(energy / 60.0 * 100, p.arrivalPct.toDouble(), 0.5)
        assertTrue(p.arrivalPct >= ChargePlanner.RESERVE_PCT)
    }

    @Test fun `absurd inputs give no plan at all`() {
        val profile = EvRange.profile(route(400.0 to 90.0), 18.0)!!
        assertNull(ChargePlanner.plan(profile, 18.0, 0.0, 80, emptyList()))
        assertNull(ChargePlanner.plan(profile, 0.0, 60.0, 80, emptyList()))
        assertNull(ChargePlanner.plan(profile, 18.0, 60.0, 130, emptyList()))
        assertNull(EvRange.profile(route(400.0 to 90.0), 0.0))
        // Bornes aux données invalides : ignorées, jamais d'exception.
        val odd = listOf(charger("nan", Double.NaN, 150), charger("zero", 200.0, 0), charger("after", 900.0, 150), charger("neg", 200.0, 150, detourKm = -3.0))
        assertEquals(ChargePlan.Infeasible, ChargePlanner.plan(profile, 18.0, 60.0, 80, odd))
    }

    @Test fun `the energy profile matches the arrival estimate and charges motorway kilometres more`() {
        val r = route(100.0 to 90.0, 100.0 to 130.0)
        val profile = EvRange.profile(r, 18.0)!!
        assertEquals(EvRange.arrival(r, 18.0, 60.0, 80)!!.usedKwh, profile.totalKwh, 1e-9)
        assertEquals(200_000.0, profile.totalM, 1e-6)
        assertEquals(18.0, profile.kwhAt(100_000.0), 1e-9)
        assertEquals(18.0 + 50 * 0.18 * 1.45, profile.kwhAt(150_000.0), 1e-9)
        assertEquals(0.0, profile.kwhAt(-5.0), 0.0)
        assertEquals(profile.totalKwh, profile.kwhAt(1e9), 0.0)
    }
}
