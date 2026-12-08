package fr.roadly.core.geocoding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class OpeningHoursTest {
    // Semaine du lundi 2 juin 2025.
    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2025, 6, 1 + day, h, m, 42)
    private val mon = 1; private val tue = 2; private val fri = 5; private val sat = 6; private val sun = 7

    @Test fun `no hours means no status`() {
        assertNull(OpeningHours.status(null, at(mon, 10)))
        assertNull(OpeningHours.status("   ", at(mon, 10)))
    }

    @Test fun `24-7 is always open, also when written as ranges`() {
        assertEquals(OpeningStatus.AlwaysOpen, OpeningHours.status("24/7", at(sun, 3)))
        assertEquals(OpeningStatus.AlwaysOpen, OpeningHours.status("Mo-Su 00:00-24:00", at(tue, 12)))
        assertEquals(OpeningStatus.AlwaysOpen, OpeningHours.status("00:00-00:00", at(tue, 12)))
    }

    @Test fun `day ranges give the closing time, then the next opening`() {
        val h = "Mo-Fr 08:30-19:00; Sa 09:00-12:00"
        assertEquals(OpeningStatus.Open(at(tue, 19).withSecond(0)), OpeningHours.status(h, at(tue, 12)))
        assertEquals(OpeningStatus.Closed(at(tue, 8, 30).withSecond(0)), OpeningHours.status(h, at(mon, 19)))
        assertEquals(OpeningStatus.Closed(at(tue, 8, 30).withSecond(0)), OpeningHours.status(h, at(tue, 7)))
        // Samedi après-midi : fermé jusqu'au lundi (dimanche non déclaré = fermé).
        assertEquals(OpeningStatus.Closed(at(mon + 7, 8, 30).withSecond(0)), OpeningHours.status(h, at(sat, 15)))
        assertEquals(OpeningStatus.Open(at(sat, 12).withSecond(0)), OpeningHours.status(h, at(sat, 11, 59)))
        // L'heure de fermeture est exclue.
        assertTrue(OpeningHours.status(h, at(sat, 12)) is OpeningStatus.Closed)
    }

    @Test fun `several ranges in a day and a wrapping day range`() {
        val h = "Fr-Mo 08:00-12:00, 14:00-18:00"
        assertEquals(OpeningStatus.Open(at(mon, 12).withSecond(0)), OpeningHours.status(h, at(mon, 9)))
        assertEquals(OpeningStatus.Closed(at(mon, 14).withSecond(0)), OpeningHours.status(h, at(mon, 13)))
        assertEquals(OpeningStatus.Closed(at(fri, 8).withSecond(0)), OpeningHours.status(h, at(tue, 9)))
        assertEquals(OpeningStatus.Open(at(sun, 18).withSecond(0)), OpeningHours.status("Mo-Su : 14:00-18:00", at(sun, 15)))
    }

    @Test fun `a range across midnight stays open after midnight and closes the next day`() {
        val h = "Fr,Sa 22:00-02:00"
        assertEquals(OpeningStatus.Open(at(sat, 2).withSecond(0)), OpeningHours.status(h, at(fri, 23)))
        assertEquals(OpeningStatus.Open(at(sat, 2).withSecond(0)), OpeningHours.status(h, at(sat, 1)))
        assertEquals(OpeningStatus.Closed(at(sat, 22).withSecond(0)), OpeningHours.status(h, at(sat, 2)))
        // Nuit du samedi au dimanche : la plage du samedi se poursuit le dimanche.
        assertEquals(OpeningStatus.Open(at(sun, 2).withSecond(0)), OpeningHours.status(h, at(sun, 0, 30)))
        assertEquals(OpeningStatus.Closed(at(fri + 7, 22).withSecond(0)), OpeningHours.status(h, at(sun, 12)))
        // Dimanche soir vers lundi matin : la semaine se referme sur elle-même.
        assertEquals(OpeningStatus.Open(at(mon, 3).withSecond(0)), OpeningHours.status("Su 20:00-27:00", at(mon, 1)))
        // Plages qui se suivent sans interruption : la fermeture est celle de la dernière.
        assertEquals(OpeningStatus.Open(at(tue, 6).withSecond(0)), OpeningHours.status("Mo 18:00-24:00; Tu 00:00-06:00", at(mon, 20)))
    }

    @Test fun `off closes the named days and a later rule replaces an earlier one`() {
        val h = "Mo-Su 09:00-20:00; Su off"
        assertEquals(OpeningStatus.Closed(at(mon + 7, 9).withSecond(0)), OpeningHours.status(h, at(sun, 12)))
        assertEquals(OpeningStatus.Open(at(sat, 20).withSecond(0)), OpeningHours.status(h, at(sat, 12)))
        assertEquals(OpeningStatus.Closed(at(mon + 7, 9).withSecond(0)), OpeningHours.status("Mo-Sa 09:00-20:00; Su closed", at(sun, 12)))
        assertEquals(OpeningStatus.Closed(at(sun, 9).withSecond(0)), OpeningHours.status("Mo-Su 08:00-20:00; Su 09:00-12:00", at(sun, 8, 30)))
        assertEquals(OpeningStatus.Closed(null), OpeningHours.status("off", at(mon, 12)))
        assertEquals(OpeningStatus.Closed(null), OpeningHours.status("Mo-Su off", at(mon, 12)))
    }

    @Test fun `unsupported syntax is shown raw, never as open`() {
        for (raw in listOf(
            "Mo-Sa 08:00-20:00; PH off", "Mo-Fr 08:00-19:00, Sa 09:00-12:00", "sunrise-sunset", "Mo-Fr 08:00+", "Jun-Sep Mo-Su 10:00-19:00",
            "Mo-Fr 09:00-18:00 \"sur rendez-vous\"", "Mo-Fr 08:00-12:60", "24/7; Su off", "Mo-We-Fr 08:00-12:00", "sur rendez-vous", "week 1-26 Mo 08:00-12:00",
        )) assertEquals(raw, OpeningStatus.Unparsed(raw), OpeningHours.status(raw, at(tue, 10)))
    }

    @Test fun `raw text is cleaned and bounded`() {
        assertEquals(OpeningStatus.Unparsed("PH off"), OpeningHours.status("  PH \n\u0007 off ", at(tue, 10)))
        val long = "Mo 08:00-12:00; ".repeat(40)
        val s = OpeningHours.status(long, at(mon, 9)) as OpeningStatus.Unparsed
        assertTrue(s.raw.length <= OpeningHours.MAX_RAW)
    }
}
