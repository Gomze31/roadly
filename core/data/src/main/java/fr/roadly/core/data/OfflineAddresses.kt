package fr.roadly.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.roadly.core.model.*
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineAddresses @Inject constructor(@ApplicationContext private val context: Context) {
    private val lock = Mutex()
    private val http by lazy { OkHttpClient.Builder().followRedirects(false).build() }
    private val root get() = File(context.noBackupFilesDir, "ban")
    private fun target(code: String): File {
        require(valid(code))
        return File(root, "$code.db")
    }
    suspend fun installed() = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().filter { it.extension == "db" && valid(it.nameWithoutExtension) }
            .associate { it.nameWithoutExtension to it.length() }.toSortedMap()
    }
    suspend fun remove(code: String) = withContext(Dispatchers.IO) { lock.withLock { check(target(code).delete()) } }

    suspend fun download(code: String, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        require(valid(code))
        val url = "https://adresse.data.gouv.fr/data/ban/adresses/latest/csv/adresses-$code.csv.gz"
        http.newCall(Request.Builder().url(url).build()).execute().use {
            check(it.code == 200)
            install(code, requireNotNull(it.body).byteStream(), progress)
        }
    }

    internal suspend fun install(code: String, stream: InputStream, progress: (Int) -> Unit) = lock.withLock {
        val dest = target(code)
        root.mkdirs()
        val tmp = File.createTempFile("ban", ".part", root)
        try {
            SQLiteDatabase.openOrCreateDatabase(tmp, null).use { db ->
                db.execSQL("CREATE VIRTUAL TABLE addr USING fts4(words, street, city, lat, lon, notindexed=street, notindexed=city, notindexed=lat, notindexed=lon)")
                db.beginTransaction()
                try {
                    var n = 0
                    db.compileStatement("INSERT INTO addr VALUES (?,?,?,?,?)").use { stmt ->
                        GZIPInputStream(stream).bufferedReader().useLines { lines ->
                            val rows = lines.iterator()
                            val header = rows.next().split(';')
                            require(header.getOrNull(12) == "lon" && header.getOrNull(13) == "lat" && header.getOrNull(4) == "nom_voie")
                            for (line in rows) {
                                if (n % 2048 == 0) { currentCoroutineContext().ensureActive(); progress(n) }
                                val a = line.split(';', limit = 15)
                                if (a.size < 14 || a.take(14).any { '"' in it }) continue
                                val lat = a[13].toDoubleOrNull() ?: continue
                                val lon = a[12].toDoubleOrNull() ?: continue
                                if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || a[4].isBlank()) continue
                                val name = (a[2] + a[3] + " " + a[4]).trim()
                                val city = a[5] + " " + a[7]
                                stmt.bindString(1, words("$name $city"))
                                stmt.bindString(2, name)
                                stmt.bindString(3, city)
                                stmt.bindDouble(4, lat)
                                stmt.bindDouble(5, lon)
                                stmt.executeInsert()
                                n++
                            }
                        }
                    }
                    check(n > 0)
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
            currentCoroutineContext().ensureActive()
            Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            Unit
        } finally { tmp.delete() }
    }

    suspend fun find(query: String, near: GeoPoint?, limit: Int): List<Place> = withContext(Dispatchers.IO) {
        val tokens = words(query).split(' ').filter { it.isNotBlank() && it !in ignored }.take(12)
        if (tokens.isEmpty() || tokens.none { it.length >= 2 && it.any(Char::isLetter) }) return@withContext emptyList()
        val pattern = tokens.joinToString(" ") { if (it.last().isDigit()) it else "$it*" }
        val matches = mutableListOf<Place>()
        for (code in installed().keys) {
            ensureActive()
            try {
                SQLiteDatabase.openDatabase(target(code).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    db.rawQuery("SELECT rowid,street,city,lat,lon FROM addr WHERE words MATCH ? LIMIT 30", arrayOf(pattern)).use { cursor ->
                        while (cursor.moveToNext()) {
                            matches += Place("ban-local-$code-" + cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                                GeoPoint(cursor.getDouble(3),cursor.getDouble(4)), PlaceKind.ADDRESS, "ban-local")
                        }
                    }
                }
            } catch (_: android.database.sqlite.SQLiteException) { continue }
        }
        matches.sortedBy { near?.distanceTo(it.point) ?: 0.0 }.take(limit.coerceIn(1,50))
    }

    companion object {
        private val separators = Regex("[^a-z0-9]+")
        private val marks = Regex("\\p{M}+")
        private val ignored = setOf("a","au","de","la","du","les","des","france")
        fun valid(code: String) = code in setOf("2A","2B","971","972","973","974","976") ||
            (code.length == 2 && code.all { it in '0'..'9' } && code.toInt() in 1..95 && code != "20")
        fun words(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(marks,"").replace(separators," ").trim()
    }
}
