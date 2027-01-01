package fr.roadly.core.map

import android.content.Context
import btools.mapaccess.PhysicalFile
import btools.router.*
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.RoutePreferences
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.floor

/** Réseau routable indépendant des tuiles d’affichage. Aucune coordonnée dans les requêtes. */
object RoadNetwork {
    private val lock = Mutex()
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).build() }
    val areas = linkedMapOf(
        "W5_N45" to "Bretagne · Nantes · La Rochelle",
        "W5_N40" to "Bordeaux · Biarritz",
        "E0_N40" to "Toulouse · Montpellier · Perpignan",
        "E0_N45" to "Paris · Orléans · Lyon",
        "E5_N40" to "Marseille · Nice · Corse",
        "E5_N45" to "Grenoble · Strasbourg · Dijon",
        "E0_N50" to "Lille · Calais",
        "E5_N50" to "Frontière belge est",
        "W10_N45" to "Ouessant",
        "W55_N0" to "Guyane sud",
        "W55_N5" to "Guyane nord",
        "W65_N15" to "Guadeloupe · Saint-Martin",
        "W65_N10" to "Martinique",
        "E55_S25" to "La Réunion",
        "E45_S15" to "Mayotte est",
        "E40_S15" to "Mayotte ouest"
    )

    fun tile(p: GeoPoint): String {
        val x = floor(p.lon / 5).toInt() * 5
        val y = floor(p.lat / 5).toInt() * 5
        return (if (x < 0) "W${-x}" else "E$x") + (if (y < 0) "_S${-y}" else "_N$y")
    }

    private fun root(context: Context) = File(context.noBackupFilesDir, "routing")
    private fun segment(context: Context, area: String): File {
        require(area in areas)
        return File(root(context), "$area.rd5")
    }

    suspend fun inventory(context: Context) = withContext(Dispatchers.IO) {
        areas.keys.associateWith { segment(context, it).length() }
    }

    suspend fun remove(context: Context, area: String) = withContext(Dispatchers.IO) {
        lock.withLock { check(segment(context, area).delete()) }
    }

    private val transfers = Mutex()
    suspend fun download(context: Context, area: String, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        check(transfers.tryLock())
        try { transfer(context, area, progress) } finally { transfers.unlock() }
    }

    // Le nom du delta est défini par BRouter. Ce condensat identifie la version locale.
    internal suspend fun applyPatch(base: File, patch: File, output: File, progress: (Int) -> Unit) {
        val scope = currentCoroutineContext()
        scope.ensureActive()
        btools.mapaccess.Rd5DiffTool.recoverFromDelta(base, patch, output, object : btools.util.ProgressListener {
            override fun isCanceled() = !scope.isActive
            override fun updateProgress(task: String?, percent: Int) = progress(40 + percent.coerceIn(0, 100) / 2)
        })
        scope.ensureActive()
        check(output.length() in 200L..1_500_000_000L)
        check(PhysicalFile.checkFileIntegrity(output) == null)
    }

    private suspend fun updateFromPatch(file: File, tmp: File, progress: (Int) -> Unit): Boolean {
        if (!file.isFile) return false
        val directory = requireNotNull(file.parentFile)
        val patch = File.createTempFile("delta-", ".part", directory)
        try {
            val hash = btools.mapaccess.Rd5DiffManager.getMD5(file)
            val url = "https://brouter.de/brouter/segments4/diff/${file.nameWithoutExtension}/$hash.df5"
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { reply ->
                if (reply.code != 200) return false
                val body = requireNotNull(reply.body)
                val size = body.contentLength()
                if (size == 0L) {
                    progress(100)
                    return true
                }
                if (size !in 1 until file.length() || directory.usableSpace < file.length() + size + 100_000_000) return false
                val scope = currentCoroutineContext()
                body.byteStream().use { input ->
                    patch.outputStream().use { out ->
                        val buffer = ByteArray(65536)
                        var done = 0L
                        var last = -1
                        while (true) {
                            scope.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            done += n
                            check(done <= size)
                            out.write(buffer, 0, n)
                            val percent = (40 * done / size).toInt()
                            if (percent != last) { progress(percent); last = percent }
                        }
                        check(done == size)
                    }
                }
            }
            applyPatch(file, patch, tmp, progress)
            // Ne pas substituer une date de téléchargement au Last-Modified du fichier complet.
            tmp.setLastModified(0L)
            currentCoroutineContext().ensureActive()
            lock.withLock {
                check(file.isFile)
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            progress(100)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            return false
        } finally { patch.delete() }
    }

    private suspend fun transfer(context: Context, area: String, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val file = segment(context, area)
        file.parentFile!!.mkdirs()
        val tmp = File.createTempFile("rd5-", ".part", file.parentFile)
        try {
            if (updateFromPatch(file, tmp, progress)) return@withContext
            val request = Request.Builder().url("https://brouter.de/brouter/segments4/$area.rd5").apply {
                if (file.isFile && file.lastModified() > 0) {
                    val stamp = java.time.Instant.ofEpochMilli(file.lastModified()).atZone(java.time.ZoneOffset.UTC)
                    header("If-Modified-Since", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(stamp))
                }
            }.build()
            var modified = 0L
            client.newCall(request).execute().use { reply ->
                if (reply.code == 304 && file.isFile) return@withContext
                check(reply.code == 200)
                modified = reply.headers.getDate("Last-Modified")?.time ?: 0L
                val body = requireNotNull(reply.body)
                val total = body.contentLength()
                check(total in 200L..1_500_000_000L && file.parentFile!!.usableSpace > total + 100_000_000)
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var done = 0L
                        var last = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            done += n
                            check(done <= total)
                            output.write(buffer, 0, n)
                            val percent = (100 * done / total).toInt()
                            if (percent != last) { progress(percent); last = percent }
                        }
                        check(done == total)
                    }
                }
            }
            check(PhysicalFile.checkFileIntegrity(tmp) == null)
            tmp.setLastModified(modified)
            ensureActive()
            lock.withLock { Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        } finally { tmp.delete() }
        Unit
    }

    fun corridor(shape: List<GeoPoint>): List<String> = shape.mapTo(linkedSetOf(), ::tile).toList()

    suspend fun route(context: Context, a: GeoPoint, b: GeoPoint, via: List<GeoPoint> = emptyList(),
                      preferences: RoutePreferences = RoutePreferences()): fr.roadly.core.model.Route? = withContext(Dispatchers.IO) {
        val folder = root(context)
        if (via.size > 10 || preferences.avoidFerries || preferences.avoidTunnels) return@withContext null
        if ((via + a + b).any { !File(folder, tile(it) + ".rd5").isFile }) return@withContext null
        lock.withLock {
            try {
                for (file in listOf("car-vario.brf", "lookups.dat")) {
                    context.assets.open("brouter/$file").use { input ->
                        File(folder, file).outputStream().use { input.copyTo(it) }
                    }
                }
                calculate(folder, File(folder,"car-vario.brf"), a, b, via, preferences)?.let { decodeLocalRoute(it, a, b) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }

    internal fun calculate(folder: File, profile: File, a: GeoPoint, b: GeoPoint,
                           via: List<GeoPoint> = emptyList(), preferences: RoutePreferences = RoutePreferences()): String? {
        val rc = RoutingContext().apply {
            localFunction = profile.absolutePath
            keyValues = hashMapOf(
                "avoid_motorways" to if (preferences.avoidHighways) "1" else "0",
                "avoid_toll" to if (preferences.avoidTolls) "1" else "0",
                "avoid_unpaved" to if (preferences.avoidUnpaved) "1" else "0",
            )
            turnInstructionMode = 3
            memoryclass = 64
        }
        val chain = listOf(a) + via + b
        val nodes = RoutingParamCollector().readPositions(chain.map { it.lon }.toDoubleArray(), chain.map { it.lat }.toDoubleArray())
        val engine = RoutingEngine(null, null, folder, nodes, rc)
        engine.quite = true
        engine.doRun(25000L)
        if (engine.errorMessage != null) return null
        return FormatJson(rc).format(engine.foundTrack ?: return null)
    }
}
