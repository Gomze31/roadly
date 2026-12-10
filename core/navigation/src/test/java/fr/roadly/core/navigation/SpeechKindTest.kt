package fr.roadly.core.navigation

import fr.roadly.core.data.repository.AnnouncementMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechKindTest {
    @Test fun `each mode decides what becomes of a guidance and of a danger announcement`() {
        assertEquals(SpeechDecision.SPEAK, AnnouncementMode.ALL.decide(SpeechKind.GUIDANCE))
        assertEquals(SpeechDecision.SPEAK, AnnouncementMode.ALL.decide(SpeechKind.DANGER))
        assertEquals(SpeechDecision.SILENT, AnnouncementMode.DANGERS_ONLY.decide(SpeechKind.GUIDANCE))
        assertEquals(SpeechDecision.SPEAK, AnnouncementMode.DANGERS_ONLY.decide(SpeechKind.DANGER))
        assertEquals(SpeechDecision.SILENT, AnnouncementMode.BEEPS_ONLY.decide(SpeechKind.GUIDANCE))
        assertEquals(SpeechDecision.BEEP, AnnouncementMode.BEEPS_ONLY.decide(SpeechKind.DANGER))
    }

    @Test fun `an unknown stored key falls back to every announcement`() {
        assertEquals(AnnouncementMode.ALL, AnnouncementMode.fromKey(null))
        assertEquals(AnnouncementMode.ALL, AnnouncementMode.fromKey("nope"))
        assertEquals(AnnouncementMode.BEEPS_ONLY, AnnouncementMode.fromKey("beeps"))
    }
}
