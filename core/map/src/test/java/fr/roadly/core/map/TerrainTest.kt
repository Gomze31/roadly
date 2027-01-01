package fr.roadly.core.map

import org.junit.Assert.*
import org.junit.Test

class TerrainTest {
    @Test fun terrariumSamplesAndCompass() {
        assertEquals(0.0, Terrain.metres(0xff800000.toInt()), 0.0)
        assertEquals(-0.5, Terrain.metres(0xff7fff80.toInt()), 0.0)
        assertEquals(4810.0, Terrain.metres(0xff92ca00.toInt()), 0.0)
        val heights = requireNotNull(Terrain.skyline(200.0) { x, y ->
            when {
                x == 10 && y == 0 -> 302.0
                x == 0 && y == -40 -> 502.0
                else -> 100.0
            }
        })
        assertEquals(.05f, heights[0][0], .0001f)
        assertEquals(.1f, heights[1][90], .0001f)
        assertEquals(0f, heights[0][180], 0f)
        assertEquals(0f, heights[1][270], 0f)
        val mesh = Terrain.elevationMesh(200.0) { x, y ->
            if (x < 0) null else if (y == -48) 482.0 else 0.0
        }
        assertEquals(.05f, mesh.first()[0], .0001f)
        assertTrue(mesh.last()[270].isNaN())
        assertNull(Terrain.skyline(200.0) { _, _ -> null })
    }
}
