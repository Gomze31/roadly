package fr.roadly.feature.search

import fr.roadly.core.geocoding.OpeningHours
import fr.roadly.core.geocoding.OpeningStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class OpeningHoursTextTest {
    // Mardi 3 juin 2025.
    private fun tue(h: Int, m: Int = 0) = LocalDateTime.of(2025, 6, 3, h, m)
    private fun line(hours: String, now: LocalDateTime) = OpeningHoursText.line(OpeningHours.status(hours, now)!!, now)

    @Test fun `clock is spoken the French way`() {
        assertEquals("19 h", OpeningHoursText.clock(LocalTime.of(19, 0)))
        assertEquals("8 h 30", OpeningHoursText.clock(LocalTime.of(8, 30)))
        assertEquals("8 h 05", OpeningHoursText.clock(LocalTime.of(8, 5)))
        assertEquals("minuit", OpeningHoursText.clock(LocalTime.MIDNIGHT))
    }

    @Test fun `open until, closed until today, tomorrow or a named day`() {
        val h = "Mo-Fr 08:30-19:00"
        assertEquals(HoursLine(HoursKind.OPEN_UNTIL, "19 h"), line(h, tue(12)))
        assertEquals(HoursLine(HoursKind.CLOSED_UNTIL, "8 h 30"), line(h, tue(7)))
        assertEquals(HoursLine(HoursKind.CLOSED_UNTIL_TOMORROW, "8 h 30"), line(h, tue(20)))
        // Vendredi soir : réouverture lundi.
        assertEquals(HoursLine(HoursKind.CLOSED_UNTIL_DAY, "8 h 30", "lundi"), line(h, tue(20).plusDays(3)))
        assertEquals(true, line(h, tue(12)).open)
        assertEquals(false, line(h, tue(20)).open)
    }

    @Test fun `closing after midnight is said without the day, a far closing names it`() {
        assertEquals(HoursLine(HoursKind.OPEN_UNTIL, "2 h"), line("Mo-Su 18:00-02:00", tue(23)))
        assertEquals(HoursLine(HoursKind.OPEN_UNTIL, "minuit"), line("Mo-Su 18:00-24:00", tue(23)))
        assertEquals(HoursLine(HoursKind.OPEN_UNTIL_DAY, "18 h", "jeudi"), line("Tu 08:00-24:00; We 00:00-24:00; Th 00:00-18:00", tue(12)))
    }

    @Test fun `always open, never open and raw text`() {
        assertEquals(HoursLine(HoursKind.ALWAYS_OPEN), line("24/7", tue(3)))
        assertEquals(HoursLine(HoursKind.CLOSED), line("off", tue(3)))
        val raw = line("Mo-Sa 08:00-20:00; PH off", tue(12))
        assertEquals(HoursLine(HoursKind.RAW, raw = "Mo-Sa 08:00-20:00; PH off"), raw)
        assertNull("jamais « ouvert » dans le doute", raw.open)
        assertEquals(OpeningStatus.Unparsed("Mo-Sa 08:00-20:00; PH off"), OpeningHours.status("Mo-Sa 08:00-20:00; PH off", tue(12)))
    }
}
