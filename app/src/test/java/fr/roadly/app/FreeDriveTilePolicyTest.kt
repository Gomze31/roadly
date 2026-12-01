package fr.roadly.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeDriveTilePolicyTest {
    @Test fun `the tile is lit only while free drive runs`() {
        assertTrue(FreeDriveTilePolicy.lit(freeDriveActive = true))
        assertFalse(FreeDriveTilePolicy.lit(freeDriveActive = false))
    }

    @Test fun `a tap stops a running free drive, otherwise it opens the application`() {
        assertEquals(FreeDriveTilePolicy.Tap.STOP, FreeDriveTilePolicy.onTap(freeDriveActive = true))
        assertEquals(FreeDriveTilePolicy.Tap.OPEN, FreeDriveTilePolicy.onTap(freeDriveActive = false))
    }
}
