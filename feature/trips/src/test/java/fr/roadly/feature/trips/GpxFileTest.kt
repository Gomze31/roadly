package fr.roadly.feature.trips

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TripPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** Lecture et écriture GPX avec l'analyseur XML réel d'Android (Robolectric), celui qui lit les fichiers sur l'appareil. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GpxFileTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val start = 1_780_000_000_000L

    private fun trip(name: String, points: List<TripPoint>) = Trip(1, start, start + 60_000, name, 1_000.0, 60, 50.0, null, true, points)

    private fun parse(text: String, maxBytes: Long = GpxParser.MAX_BYTES, maxPoints: Int = GpxParser.MAX_POINTS) =
        GpxParser.parse(text.byteInputStream(), maxBytes = maxBytes, maxPoints = maxPoints)

    private fun track(text: String): GpxDocument = (parse(text) as GpxParseResult.Track).document

    private fun failure(result: GpxParseResult): GpxFailure = (result as GpxParseResult.Failure).reason

    @Test fun `a written trip reads back with the same points, times and speeds`() {
        val points = listOf(
            TripPoint(0, GeoPoint(48.8566140, 2.3522219), 0.0),
            TripPoint(5_000, GeoPoint(48.8570000, 2.3530000), 36.0),
            TripPoint(12_500, GeoPoint(-33.8688200, 151.2092960), null),
        )
        val gpx = buildString { GpxWriter.write(trip("Gare de Lyon", points), this, paris) }
        val doc = track(gpx)
        assertEquals(GpxWriter.trackName(trip("Gare de Lyon", points), paris), doc.name)
        assertEquals(3, doc.points.size)
        points.zip(doc.points).forEach { (written, read) ->
            assertEquals(written.point.lat, read.point.lat, 1e-7)
            assertEquals(written.point.lon, read.point.lon, 1e-7)
            assertEquals(start + written.tMs, read.timeMs)
            assertNull("aucune altitude n'est enregistrée, aucune n'est écrite", read.elevationM)
        }
        assertEquals(0.0, doc.points[0].speedMps!!, 1e-9)
        assertEquals(10.0, doc.points[1].speedMps!!, 1e-9)
        assertNull("vitesse non enregistrée : rien n'est inventé", doc.points[2].speedMps)
        assertTrue(gpx.contains("version=\"1.1\"") && gpx.contains("creator=\"Roadly\""))
    }

    @Test fun `reserved characters in the destination name are escaped and survive the round trip`() {
        val name = "Chez <Léa> & \"Tom\" l'ami \u0001]]>"
        val t = trip(name, listOf(TripPoint(0, GeoPoint(45.0, 5.0), 10.0)))
        val gpx = buildString { GpxWriter.write(t, this, paris) }
        assertFalse(gpx.contains("<Léa>"))
        assertFalse(gpx.contains("& "))
        assertFalse(gpx.contains("\"Tom\""))
        assertFalse(gpx.contains('\u0001'))
        assertTrue(gpx.contains("&lt;Léa&gt; &amp; &quot;Tom&quot; l&apos;ami"))
        val doc = track(gpx)
        assertTrue(doc.name!!.endsWith("Chez <Léa> & \"Tom\" l'ami ]]>"))
        assertEquals(1, doc.points.size)
    }

    @Test fun `escape handles every reserved character and drops forbidden ones`() {
        assertEquals("&lt;&amp;&quot;&gt;&apos;", GpxWriter.escape("<&\">'"))
        assertEquals("ab", GpxWriter.escape("a\u0000\u0008￿b"))
        assertEquals("a\tb 😀", GpxWriter.escape("a\tb 😀"))
    }

    @Test fun `file name carries the local start date only`() {
        val name = GpxWriter.fileName(trip("../../etc <x>", emptyList()), paris)
        assertTrue(Regex("""roadly-\d{4}-\d{2}-\d{2}-\d{4}\.gpx""").matches(name))
    }

    @Test fun `track points win over route points and waypoints`() {
        val gpx = """<gpx><wpt lat="1" lon="1"/><rte><name>Route</name><rtept lat="2" lon="2"/></rte>
            <trk><name>Trace</name><trkseg><trkpt lat="3" lon="3"><ele>120.5</ele><time>2026-05-01T10:00:00+02:00</time></trkpt><trkpt lat="4" lon="4"/></trkseg></trk></gpx>"""
        val doc = track(gpx)
        assertEquals(listOf(GeoPoint(3.0, 3.0), GeoPoint(4.0, 4.0)), doc.points.map { it.point })
        assertEquals(120.5, doc.points[0].elevationM!!, 1e-9)
        assertEquals(java.time.Instant.parse("2026-05-01T08:00:00Z").toEpochMilli(), doc.points[0].timeMs)
        assertEquals("Route", doc.name)
    }

    @Test fun `route points then waypoints are used when there is no track`() {
        assertEquals(listOf(GeoPoint(2.0, 2.0)), track("""<gpx><wpt lat="1" lon="1"/><rte><rtept lat="2" lon="2"/></rte></gpx>""").points.map { it.point })
        assertEquals(listOf(GeoPoint(1.0, 1.5)), track("""<gpx xmlns="http://www.topografix.com/GPX/1/1"><wpt lat="1" lon="1.5"><name>Col</name></wpt></gpx>""").points.map { it.point })
    }

    @Test fun `out of range and non numeric coordinates are ignored`() {
        val gpx = """<gpx><trk><trkseg>
            <trkpt lat="91" lon="2"/><trkpt lat="48" lon="181"/><trkpt lat="1e400" lon="2"/><trkpt lat="NaN" lon="2"/>
            <trkpt lat="abc" lon="2"/><trkpt lon="2"/><trkpt lat="999999999999999999999" lon="-999999999"/>
            <trkpt lat="48.5" lon="2.5"><extensions><gpxtpx:speed>9999</gpxtpx:speed></extensions><ele>1e30</ele></trkpt>
        </trkseg></trk></gpx>"""
        val doc = track(gpx)
        assertEquals(listOf(GeoPoint(48.5, 2.5)), doc.points.map { it.point })
        assertNull(doc.points[0].speedMps)
        assertNull(doc.points[0].elevationM)
    }

    @Test fun `a file with only invalid points is reported empty`() {
        assertEquals(GpxFailure.EMPTY, failure(parse("""<gpx><trk><trkseg><trkpt lat="900" lon="900"/></trkseg></trk></gpx>""")))
        assertEquals(GpxFailure.EMPTY, failure(parse("<gpx></gpx>")))
    }

    @Test fun `an empty file is refused`() {
        assertEquals(GpxFailure.EMPTY, failure(parse("")))
    }

    @Test fun `files that are not gpx are refused`() {
        assertEquals(GpxFailure.INVALID, failure(parse("pas du gpx")))
        assertEquals(GpxFailure.INVALID, failure(parse("""<kml><trkpt lat="1" lon="1"/></kml>""")))
        assertEquals(GpxFailure.INVALID, failure(parse("""<gpx><trk><trkseg><trkpt lat="1" lon="1"></trkseg></trk></gpx>""")))
        assertEquals(GpxFailure.INVALID, failure(GpxParser.parse(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F, -1, -2).inputStream())))
    }

    @Test fun `a doctype is refused, internal entities are never expanded`() {
        val bomb = """<?xml version="1.0"?>
            <!DOCTYPE gpx [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;"><!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;">]>
            <gpx><metadata><name>&c;</name></metadata><trk><trkseg><trkpt lat="1" lon="1"/></trkseg></trk></gpx>"""
        assertEquals(GpxFailure.INVALID, failure(parse(bomb)))
    }

    @Test fun `an external entity is never read`() {
        val secret = java.io.File.createTempFile("roadly-secret", ".txt").apply { writeText("TOP-SECRET"); deleteOnExit() }
        val xxe = """<?xml version="1.0"?>
            <!DOCTYPE gpx [<!ENTITY xxe SYSTEM "${secret.toURI()}">]>
            <gpx><trk><name>&xxe;</name><trkseg><trkpt lat="1" lon="1"/></trkseg></trk></gpx>"""
        assertEquals(GpxFailure.INVALID, failure(parse(xxe)))
        // Même sans DOCTYPE, une entité inconnue dans un texte lu rend le fichier invalide.
        assertEquals(GpxFailure.INVALID, failure(parse("""<gpx><trk><name>&xxe;</name><trkseg><trkpt lat="1" lon="1"/></trkseg></trk></gpx>""")))
    }

    @Test fun `a file over the size limit is refused`() {
        val gpx = "<gpx><trk><trkseg>" + """<trkpt lat="1" lon="1"/>""".repeat(200) + "</trkseg></trk></gpx>"
        assertEquals(GpxFailure.TOO_LARGE, failure(parse(gpx, maxBytes = 1_000)))
        assertEquals(200, (parse(gpx, maxBytes = gpx.length.toLong()) as GpxParseResult.Track).document.points.size)
    }

    @Test fun `a track over the point limit is refused`() {
        val gpx = "<gpx><trk><trkseg>" + """<trkpt lat="1" lon="1"/>""".repeat(11) + "</trkseg></trk></gpx>"
        assertEquals(GpxFailure.TOO_MANY_POINTS, failure(parse(gpx, maxPoints = 10)))
        assertEquals(11, (parse(gpx, maxPoints = 11) as GpxParseResult.Track).document.points.size)
    }

    @Test fun `absurd nesting is refused and long names are cut`() {
        assertEquals(GpxFailure.INVALID, failure(parse("<gpx>" + "<a>".repeat(100) + "</a>".repeat(100) + "</gpx>")))
        val doc = track("""<gpx><metadata><name>${"x".repeat(5_000)}</name></metadata><wpt lat="1" lon="1"/></gpx>""")
        assertEquals(80, doc.name!!.length)
    }
}
