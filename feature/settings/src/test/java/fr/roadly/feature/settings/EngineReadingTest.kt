package fr.roadly.feature.settings

import org.junit.Test

class EngineReadingTest {
    @Test fun readOnlyElmFrames() {
        check(engineReading("010C\r41 0C 0F A0\r", "0C") == 1000)
        check(engineReading("41057D", "05") == 85)
        check(engineReading("NO DATA", "05") == null)
        check(engineReading("410C00", "0C") == null)
        check(engineReading("410C0000", "05") == null)
    }
}
