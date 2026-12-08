package fr.roadly.feature.trips

import android.util.Xml
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Trip
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Point d'une trace GPX : position, et ce que le fichier dit de plus (heure, vitesse en m/s, altitude en m), null si absent. */
data class GpxPoint(val point: GeoPoint, val timeMs: Long? = null, val speedMps: Double? = null, val elevationM: Double? = null)

/** Contenu utile d'un fichier GPX : nom (métadonnées, sinon trace ou route) et points dans l'ordre du fichier. */
data class GpxDocument(val name: String?, val points: List<GpxPoint>)

enum class GpxFailure { TOO_LARGE, TOO_MANY_POINTS, INVALID, EMPTY }

sealed interface GpxParseResult {
    data class Track(val document: GpxDocument) : GpxParseResult
    data class Failure(val reason: GpxFailure) : GpxParseResult
}

/**
 * Lecture d'un GPX choisi par l'utilisateur : fichier non fiable par nature. Taille bornée ([MAX_BYTES]), nombre de points borné
 * ([MAX_POINTS]), aucune DTD (un `<!DOCTYPE>` rend le fichier invalide : ni entité interne ni entité externe n'est jamais
 * résolue), profondeur et textes bornés, coordonnées hors plage ignorées. Points retenus : `trkpt`, sinon `rtept`, sinon `wpt`.
 */
object GpxParser {
    const val MAX_BYTES = 5L * 1024 * 1024
    const val MAX_POINTS = 200_000
    private const val MAX_DEPTH = 64
    private const val MAX_TEXT = 256
    private const val MAX_NAME = 80
    private val pointTags = setOf("trkpt", "rtept", "wpt")
    private val nameParents = setOf("metadata", "trk", "rte")

    fun parse(
        input: InputStream,
        newParser: () -> XmlPullParser = { Xml.newPullParser() },
        maxBytes: Long = MAX_BYTES,
        maxPoints: Int = MAX_POINTS,
    ): GpxParseResult {
        val bounded = BoundedInputStream(input, maxBytes)
        return try {
            read(bounded, newParser(), maxPoints)
        } catch (e: Exception) {
            // Analyseur XML : toute erreur (XML mal formé, flux coupé, fichier binaire) est un fichier refusé, jamais un plantage.
            GpxParseResult.Failure(if (bounded.exceeded) GpxFailure.TOO_LARGE else if (bounded.count == 0L) GpxFailure.EMPTY else GpxFailure.INVALID)
        }
    }

    private fun read(input: BoundedInputStream, parser: XmlPullParser, maxPoints: Int): GpxParseResult {
        fun fail(reason: GpxFailure) = GpxParseResult.Failure(reason)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        val trk = ArrayList<GpxPoint>()
        val rte = ArrayList<GpxPoint>()
        val wpt = ArrayList<GpxPoint>()
        var accepted = 0
        val stack = ArrayList<String>()
        var rootSeen = false
        var metadataName: String? = null
        var trackName: String? = null
        var pointKind: String? = null
        var pointDepth = 0
        var position: GeoPoint? = null
        var time: Long? = null
        var speed: Double? = null
        var elevation: Double? = null
        var capture: StringBuilder? = null
        while (true) {
            when (parser.nextToken()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.DOCDECL -> return fail(GpxFailure.INVALID)
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    if (stack.isEmpty() && (rootSeen || tag != "gpx")) return fail(GpxFailure.INVALID)
                    if (stack.size >= MAX_DEPTH) return fail(GpxFailure.INVALID)
                    rootSeen = true
                    val parent = stack.lastOrNull()
                    stack += tag
                    capture = null
                    if (pointKind == null) {
                        if (tag in pointTags) {
                            pointKind = tag
                            pointDepth = stack.size
                            position = coordinates(parser.getAttributeValue(null, "lat"), parser.getAttributeValue(null, "lon"))
                            time = null; speed = null; elevation = null
                        } else if (tag == "name" && parent in nameParents) capture = StringBuilder()
                    } else if (tag == "speed" || ((tag == "time" || tag == "ele") && stack.size == pointDepth + 1)) capture = StringBuilder()
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> capture?.let { sb ->
                    // Entité inconnue (aucune DTD n'est lue) : texte nul, le fichier est refusé.
                    val text = parser.text ?: return fail(GpxFailure.INVALID)
                    val room = MAX_TEXT - sb.length
                    if (room > 0) sb.append(text, 0, minOf(text.length, room))
                }
                XmlPullParser.END_TAG -> {
                    if (stack.isEmpty()) return fail(GpxFailure.INVALID)
                    val tag = stack.removeAt(stack.lastIndex)
                    val text = capture?.toString()?.trim()
                    capture = null
                    if (pointKind != null) {
                        if (stack.size + 1 == pointDepth) {
                            position?.let { p ->
                                if (++accepted > maxPoints) return fail(GpxFailure.TOO_MANY_POINTS)
                                val target = when (pointKind) { "trkpt" -> trk; "rtept" -> rte; else -> wpt }
                                target += GpxPoint(p, time, speed, elevation)
                            }
                            pointKind = null
                            position = null
                        } else if (text != null) when (tag) {
                            "time" -> time = parseTime(text)
                            "ele" -> elevation = text.toDoubleOrNull()?.takeIf { it in -500.0..9_000.0 }
                            "speed" -> speed = text.toDoubleOrNull()?.takeIf { it in 0.0..150.0 }
                        }
                    } else if (tag == "name" && text != null) {
                        val clean = cleanName(text)
                        if (clean != null) { if (stack.lastOrNull() == "metadata") metadataName = metadataName ?: clean else trackName = trackName ?: clean }
                    }
                }
                else -> Unit
            }
        }
        if (!rootSeen) return fail(if (input.count == 0L) GpxFailure.EMPTY else GpxFailure.INVALID)
        val points = when { trk.isNotEmpty() -> trk; rte.isNotEmpty() -> rte; else -> wpt }
        if (points.isEmpty()) return fail(GpxFailure.EMPTY)
        return GpxParseResult.Track(GpxDocument(metadataName ?: trackName, points))
    }

    private fun localName(name: String?): String = name.orEmpty().substringAfterLast(':').lowercase(Locale.ROOT)

    /** Coordonnées valides seulement : nombres finis, latitude dans ±90, longitude dans ±180. */
    private fun coordinates(lat: String?, lon: String?): GeoPoint? {
        val la = lat?.trim()?.toDoubleOrNull() ?: return null
        val lo = lon?.trim()?.toDoubleOrNull() ?: return null
        return if (la in -90.0..90.0 && lo in -180.0..180.0) GeoPoint(la, lo) else null
    }

    private fun parseTime(text: String): Long? =
        runCatching { Instant.parse(text).toEpochMilli() }.getOrNull() ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()

    /** Nom affichable : une ligne, sans caractère de contrôle, longueur bornée ; null s'il ne reste rien. */
    private fun cleanName(text: String): String? =
        text.map { if (it.isISOControl()) ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim().ifEmpty { null }

    /** Flux qui refuse de lire au-delà de [max] octets ([exceeded] dit alors pourquoi la lecture a échoué). */
    private class BoundedInputStream(private val source: InputStream, private val max: Long) : InputStream() {
        var count = 0L
            private set
        var exceeded = false
            private set

        override fun read(): Int {
            val b = source.read()
            if (b >= 0) advance(1)
            return b
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = source.read(buffer, offset, length)
            if (n > 0) advance(n)
            return n
        }

        private fun advance(n: Int) {
            count += n
            if (count > max) { exceeded = true; throw IOException("GPX trop volumineux") }
        }

        override fun close() = source.close()
    }
}

/**
 * Écriture d'un trajet enregistré en GPX 1.1 : une trace, un point par position enregistrée avec son heure et, si elle a été
 * enregistrée, sa vitesse (m/s, dans `<extensions>`). Roadly n'enregistre pas l'altitude : aucune balise `<ele>` n'est inventée.
 */
object GpxWriter {
    private val nameDate = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.FRANCE)
    private val fileDate = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT)

    /** Nom de la trace : date de départ puis destination. */
    fun trackName(trip: Trip, zone: ZoneId = ZoneId.systemDefault()): String {
        val date = nameDate.format(Instant.ofEpochMilli(trip.startedAtEpochMs).atZone(zone))
        return if (trip.destinationName.isBlank()) date else "$date · ${trip.destinationName}"
    }

    /** Nom de fichier proposé au sélecteur de documents (date seule : jamais de texte libre dans un nom de fichier). */
    fun fileName(trip: Trip, zone: ZoneId = ZoneId.systemDefault()): String =
        "roadly-${fileDate.format(Instant.ofEpochMilli(trip.startedAtEpochMs).atZone(zone))}.gpx"

    fun write(trip: Trip, out: Appendable, zone: ZoneId = ZoneId.systemDefault()) {
        val name = escape(trackName(trip, zone))
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"Roadly\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        out.append("  <metadata><name>").append(name).append("</name><time>").append(Instant.ofEpochMilli(trip.startedAtEpochMs).toString()).append("</time></metadata>\n")
        out.append("  <trk><name>").append(name).append("</name><trkseg>\n")
        for (p in trip.points) {
            out.append("    <trkpt lat=\"").append(String.format(Locale.ROOT, "%.7f", p.point.lat))
            out.append("\" lon=\"").append(String.format(Locale.ROOT, "%.7f", p.point.lon)).append("\">")
            out.append("<time>").append(Instant.ofEpochMilli(trip.startedAtEpochMs + p.tMs).toString()).append("</time>")
            p.speedKmh?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                out.append("<extensions><speed>").append(String.format(Locale.ROOT, "%.2f", it / 3.6)).append("</speed></extensions>")
            }
            out.append("</trkpt>\n")
        }
        out.append("  </trkseg></trk>\n</gpx>\n")
    }

    /** Texte XML sûr : les cinq caractères réservés sont échappés, les caractères interdits en XML 1.0 sont retirés. */
    internal fun escape(text: String): String = buildString(text.length + 16) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == '&'.code -> append("&amp;")
                cp == '<'.code -> append("&lt;")
                cp == '>'.code -> append("&gt;")
                cp == '"'.code -> append("&quot;")
                cp == '\''.code -> append("&apos;")
                cp == 0x9 || cp == 0xA || cp == 0xD || cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF -> appendCodePoint(cp)
            }
        }
    }
}
