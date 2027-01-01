package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import java.io.File
import org.junit.Test

class RoadNetworkTest {
    @Test fun tilesIncludeBothSidesOfMeridianAndSouthernHemisphere() {
        check(RoadNetwork.tile(GeoPoint(43.6, 1.44)) == "E0_N40")
        check(RoadNetwork.tile(GeoPoint(44.84, -0.58)) == "W5_N40")
        check(RoadNetwork.tile(GeoPoint(-21.1, 55.5)) == "E55_S25")
    }

    @Test fun binaryPatchReconstructsTheNewIndex() = kotlinx.coroutines.runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("roadly-delta").toFile()
        try {
            // RD5 minimal avec 25 sous-zones vides, en-têtes de deux millésimes différents.
            fun emptySegment(name: String, version: Long) = File(dir, name).also { f ->
                java.io.DataOutputStream(f.outputStream()).use { stream ->
                    repeat(25) { stream.writeLong(if (it == 0) (version shl 48) or 200L else 200L) }
                }
            }
            val old = emptySegment("old.rd5", 1)
            val latest = emptySegment("new.rd5", 2)
            val patch = File(dir, "change.df5")
            val result = File(dir, "result.rd5")
            btools.mapaccess.Rd5DiffTool.diff2files(old, latest, patch)
            RoadNetwork.applyPatch(old, patch, result) {}
            check(result.readBytes().contentEquals(latest.readBytes()))
        } finally { dir.deleteRecursively() }
    }

    @Test fun corruptPatchNeverChangesTheOriginal() = kotlinx.coroutines.runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("roadly-test").toFile()
        try {
            val original = File(dir, "base.rd5").apply { writeBytes(ByteArray(240)) }
            val patch = File(dir, "bad.df5").apply { writeText("broken") }
            val out = File(dir, "candidate.rd5")
            check(runCatching { RoadNetwork.applyPatch(original, patch, out) {} }.isFailure)
            check(original.readBytes().contentEquals(ByteArray(240)))
        } finally { dir.deleteRecursively() }
    }

    @Test fun toulouseWithLocalData() {
        val path = System.getenv("ROADLY_RD5_TEST")
        org.junit.Assume.assumeTrue(!path.isNullOrBlank())
        val folder = File(requireNotNull(path))
        val profile = File("src/main/assets/brouter/car-vario.brf")
        val json = checkNotNull(RoadNetwork.calculate(folder, profile,
            GeoPoint(43.604103,1.443589), GeoPoint(43.6111,1.4536)))
        val route = checkNotNull(decodeLocalRoute(json, GeoPoint(43.604103,1.443589), GeoPoint(43.6111,1.4536)))
        check(route.maneuvers.size > 2)
        check(route.maneuvers.last().type == fr.roadly.core.model.ManeuverType.ARRIVE)
        check("voicehints" in json)
        val via = GeoPoint(43.60692,1.44713)
        val start = GeoPoint(43.604103,1.443589)
        val end = GeoPoint(43.6111,1.4536)
        val multi = checkNotNull(RoadNetwork.calculate(folder, profile, start, end, listOf(via),
            fr.roadly.core.model.RoutePreferences(avoidHighways = true, avoidTolls = true)))
        val planned = checkNotNull(decodeLocalRoute(multi, start, end))
        check(planned.geometry.minOf { it.distanceTo(via) } < 150)
        check(RoadNetwork.corridor(planned.geometry) == listOf("E0_N40"))
    }
}
