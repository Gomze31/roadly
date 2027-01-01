package fr.roadly.feature.settings

import org.junit.Test

class EngineReadingTest {
    @Test fun rangeRequiresTankAndAValidReading() {
        check(estimatedRange(255, 45.0, 7.5) == 600)
        check(estimatedRange(128, 45.0, 7.5) == 301)
        check(estimatedRange(null, 45.0, 7.5) == null)
        check(estimatedRange(255, 45.0, 0.0) == null)
    }

    @Test fun engineHeadersAndAmbiguity() {
        check(engineReading("7E8 04 41 0C 0F A0 00 00 00", "0C") == 1000)
        check(engineReading("18 DA F1 10 03 41 05 7D", "05") == 85)
        check(engineReading("7E8 03 41 0C 0F A0", "0C") == null)
        check(engineReading("7E9 03 41 2F FF", "2F") == null)
        check(engineReading("412FFF\r412F0D", "2F") == null)
    }

    @Test fun readOnlyElmFrames() {
        check(engineReading("010C\r41 0C 0F A0\r", "0C") == 1000)
        check(engineReading("41057D", "05") == 85)
        check(engineReading("414230D4", "42") == 12500)
        check(engineReading("412FFF", "2F") == 255)
        check(engineReading("415E0014", "5E") == 20)
        check(storedCodes("03\r43 02 01 33 C1 21") == listOf("P0133", "U0121"))
        check(storedCodes("43000000000000") == emptyList<String>())
        check(storedCodes("43030133") == null)
        check(storedCodes("NO DATA") == null)
        check(engineReading("NO DATA", "05") == null)
        check(engineReading("410C00", "0C") == null)
        check(engineReading("410C0000", "05") == null)
    }
}
