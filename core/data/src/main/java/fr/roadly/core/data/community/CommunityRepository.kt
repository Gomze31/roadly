package fr.roadly.core.data.community

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.BoundingBox
import fr.roadly.core.model.CommunityProfile
import fr.roadly.core.model.CommunityReport
import fr.roadly.core.model.LeaderboardEntry
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.ReportKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Service communautaire : signalements entre conducteurs. Sans configuration, tout renvoie `ProviderUnavailable`. */
enum class ConvoySignal(val text: String) {
    JOIN("A rejoint le convoi"), BREAK("Pause à la prochaine aire"), WAIT("Je vous attends"),
    CATCH_UP("Je vous rejoins"), ARRIVED("Bien arrivé"), LEAVE("A quitté le convoi")
}
data class ConvoyMessage(val author: String, val signal: ConvoySignal, val time: Long)

data class FamilyPoint(val point: GeoPoint, val etaMs: Long, val atMs: Long)

interface CommunityRepository {
    suspend fun family(code: String, writer: String? = null, fix: FamilyPoint? = null, server: String): Outcome<FamilyPoint?> =
        Outcome.Failure(AppError.ProviderUnavailable("Suivi"))
    val familyServer: Flow<String> get() = kotlinx.coroutines.flow.flowOf("")
    suspend fun convoy(room: String, member: String, signal: ConvoySignal?): Outcome<List<ConvoyMessage>> =
        Outcome.Failure(AppError.ProviderUnavailable("Convoi"))
    val isConfigured: Flow<Boolean>
    suspend fun report(kind: ReportKind, at: GeoPoint, headingDeg: Float?): Outcome<CommunityReport>
    suspend fun nearby(box: BoundingBox): Outcome<List<CommunityReport>>
    suspend fun vote(reportId: String, confirm: Boolean): Outcome<CommunityReport>
    /** Profil de cet appareil (pseudonyme, points serveur). */
    suspend fun profile(): Outcome<CommunityProfile>
    /** Classement public par points (≤ 100). */
    suspend fun leaderboard(limit: Int = 50): Outcome<List<LeaderboardEntry>>
}

/** PostgREST `rest/v1/rpc/<fonction>` du schéma `backend/supabase/schema.sql` ; en-têtes `apikey` + `Authorization: Bearer <anon>`. */
@Singleton
class SupabaseCommunityRepository @Inject constructor(
    private val api: ApiClient,
    private val configRepo: CommunityConfigRepository,
    private val json: Json,
) : CommunityRepository {
    override val isConfigured: Flow<Boolean> = configRepo.config.map { it.isConfigured }

    override val familyServer = configRepo.config.map { if (it.isConfigured) it.supabaseUrl else "" }

    override suspend fun family(code: String, writer: String?, fix: FamilyPoint?, server: String): Outcome<FamilyPoint?> {
        if (server.isBlank() || (writer == null && fix != null)) return Outcome.Failure(AppError.ProviderUnavailable("Suivi"))
        val body = buildJsonObject {
            put("p_room", code)
            if (writer != null) {
                put("p_owner", writer)
                if (fix != null) {
                    put("p_lat", kotlin.math.round(fix.point.lat * 1000) / 1000)
                    put("p_lon", kotlin.math.round(fix.point.lon * 1000) / 1000)
                    put("p_eta", fix.etaMs)
                }
            }
        }
        return when (val result = rpc("family_position", body, server)) {
            is Outcome.Failure -> result
            is Outcome.Success -> try {
                val rows = json.parseToJsonElement(result.value).jsonArray
                if (rows.isEmpty()) Outcome.Success(null) else {
                    val o = rows.single().jsonObject
                    val lat = o.getValue("latitude").jsonPrimitive.content.toDouble()
                    val lon = o.getValue("longitude").jsonPrimitive.content.toDouble()
                    require(lat in -90.0..90.0 && lon in -180.0..180.0)
                    Outcome.Success(FamilyPoint(GeoPoint(lat, lon), o.getValue("eta_ms").jsonPrimitive.content.toLong(),
                        OffsetDateTime.parse(o.getValue("sent_at").jsonPrimitive.content).toInstant().toEpochMilli()))
                }
            } catch (_: Exception) { Outcome.Failure(AppError.Parse("Suivi")) }
        }
    }

    private suspend fun rpc(name: String, body: JsonObject, expected: String? = null): Outcome<String> {
        val cfg = configRepo.config.first()
        if (!cfg.isConfigured || (expected != null && expected != cfg.supabaseUrl)) return Outcome.Failure(AppError.ProviderUnavailable(SERVICE))
        val url = "${cfg.supabaseUrl}/rest/v1/rpc/$name".toHttpUrlOrNull() ?: return Outcome.Failure(AppError.ProviderUnavailable(SERVICE))
        return api.postJson(url, body.toString(), mapOf("apikey" to cfg.anonKey, "Authorization" to "Bearer ${cfg.anonKey}"))
    }

    override suspend fun convoy(room: String, member: String, signal: ConvoySignal?): Outcome<List<ConvoyMessage>> {
        val body = buildJsonObject {
            put("p_room", room)
            put("p_member", member)
            put("p_signal", signal?.name)
        }
        return when (val result = rpc("convoy_messages", body)) {
            is Outcome.Failure -> result
            is Outcome.Success -> try {
                Outcome.Success(json.parseToJsonElement(result.value).jsonArray.mapNotNull { item ->
                    val o = item.jsonObject
                    val author = o["author"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val kind = ConvoySignal.entries.firstOrNull { it.name == o["signal"]?.jsonPrimitive?.contentOrNull } ?: return@mapNotNull null
                    val at = o["sent_at"]?.jsonPrimitive?.contentOrNull?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() } ?: return@mapNotNull null
                    ConvoyMessage(author, kind, at)
                })
            } catch (_: Exception) { Outcome.Failure(AppError.Parse("Convoi")) }
        }
    }

    override suspend fun report(kind: ReportKind, at: GeoPoint, headingDeg: Float?): Outcome<CommunityReport> {
        val device = configRepo.deviceId()
        val body = buildJsonObject {
            put("p_kind", kind.name); put("p_lat", at.lat); put("p_lon", at.lon); put("p_device", device)
            if (headingDeg != null) put("p_heading", Math.floorMod(headingDeg.toInt(), 360)) else put("p_heading", null as Int?)
        }
        return when (val r = rpc("create_report", body)) {
            is Outcome.Failure -> Outcome.Failure(mapError(r.error))
            is Outcome.Success -> parseOne(r.value, device)
        }
    }

    override suspend fun nearby(box: BoundingBox): Outcome<List<CommunityReport>> {
        val device = configRepo.deviceId()
        val base = buildJsonObject { put("south", box.south); put("west", box.west); put("north", box.north); put("east", box.east) }
        // Schéma du 2026-11-16 : p_device marque ses propres signalements (« mine ») sans que le serveur renvoie l'identifiant des
        // auteurs. Un serveur plus ancien ne connaît pas ce paramètre (PostgREST : 404, fonction introuvable) : appel sans lui.
        val withDevice = buildJsonObject { base.forEach { (k, v) -> put(k, v) }; put("p_device", device) }
        val first = rpc("reports_in_box", withDevice)
        val result = if (first is Outcome.Failure && (first.error as? AppError.Http)?.code == 404) rpc("reports_in_box", base) else first
        return when (val r = result) {
            is Outcome.Failure -> Outcome.Failure(mapError(r.error))
            is Outcome.Success -> try {
                Outcome.Success(json.parseToJsonElement(r.value).jsonArray.mapNotNull { it.jsonObject.toReport(device) })
            } catch (e: Exception) { Outcome.Failure(AppError.Parse(e.message ?: SERVICE)) }
        }
    }

    override suspend fun vote(reportId: String, confirm: Boolean): Outcome<CommunityReport> {
        val device = configRepo.deviceId()
        val body = buildJsonObject { put("p_report", reportId); put("p_confirm", confirm); put("p_device", device) }
        return when (val r = rpc("vote_report", body)) {
            is Outcome.Failure -> Outcome.Failure(mapError(r.error))
            is Outcome.Success -> parseOne(r.value, device)
        }
    }

    override suspend fun profile(): Outcome<CommunityProfile> {
        val body = buildJsonObject { put("p_device", configRepo.deviceId()) }
        return when (val r = rpc("get_profile", body)) {
            is Outcome.Failure -> Outcome.Failure(mapError(r.error))
            is Outcome.Success -> try {
                val el = json.parseToJsonElement(r.value)
                val o = if (el is JsonArray) el.firstOrNull()?.jsonObject else el.jsonObject
                val name = o?.get("pseudonym")?.jsonPrimitive?.contentOrNull
                if (o == null || name == null) Outcome.Failure(AppError.Parse(SERVICE)) else Outcome.Success(CommunityProfile(name, o["points"]?.jsonPrimitive?.intOrNull ?: 0))
            } catch (e: Exception) { Outcome.Failure(AppError.Parse(e.message ?: SERVICE)) }
        }
    }

    override suspend fun leaderboard(limit: Int): Outcome<List<LeaderboardEntry>> {
        val body = buildJsonObject { put("p_limit", limit.coerceIn(1, 100)) }
        return when (val r = rpc("leaderboard", body)) {
            is Outcome.Failure -> Outcome.Failure(mapError(r.error))
            is Outcome.Success -> try {
                Outcome.Success(json.parseToJsonElement(r.value).jsonArray.mapNotNull { e ->
                    val o = e.jsonObject
                    val name = o["pseudonym"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    LeaderboardEntry(name, o["points"]?.jsonPrimitive?.intOrNull ?: 0, o["rank"]?.jsonPrimitive?.intOrNull ?: 0)
                })
            } catch (e: Exception) { Outcome.Failure(AppError.Parse(e.message ?: SERVICE)) }
        }
    }

    private fun parseOne(body: String, device: String): Outcome<CommunityReport> = try {
        val el = json.parseToJsonElement(body)
        val obj = if (el is JsonArray) el.firstOrNull()?.jsonObject else el.jsonObject
        obj?.toReport(device)?.let { Outcome.Success(it) } ?: Outcome.Failure(AppError.Parse(SERVICE))
    } catch (e: Exception) { Outcome.Failure(AppError.Parse(e.message ?: SERVICE)) }

    /** Erreurs métier PostgreSQL (`P0001` anti-spam, `P0003` propre signalement) → `RateLimited` / `NoResult` plutôt qu'un code HTTP brut. */
    private fun mapError(e: AppError): AppError = if (e is AppError.Http && e.code == 400) {
        when {
            e.body.contains("rate_limited") -> AppError.RateLimited
            e.body.contains("own_report") || e.body.contains("not_found") -> AppError.NoResult
            else -> e
        }
    } else e

    companion object {
        const val SERVICE = "communauté"

        internal fun JsonObject.toReport(device: String): CommunityReport? {
            val id = this["id"]?.jsonPrimitive?.contentOrNull ?: return null
            val kind = this["kind"]?.jsonPrimitive?.contentOrNull?.let { k -> ReportKind.entries.firstOrNull { it.name == k } } ?: return null
            val lat = this["lat"]?.jsonPrimitive?.doubleOrNull ?: return null
            val lon = this["lon"]?.jsonPrimitive?.doubleOrNull ?: return null
            return CommunityReport(
                id = id, kind = kind, point = GeoPoint(lat, lon),
                createdAtEpochMs = parseDate(this["created_at"]?.jsonPrimitive?.contentOrNull) ?: 0L,
                expiresAtEpochMs = parseDate(this["expires_at"]?.jsonPrimitive?.contentOrNull) ?: 0L,
                confirmations = this["confirmations"]?.jsonPrimitive?.intOrNull ?: 0,
                denials = this["denials"]?.jsonPrimitive?.intOrNull ?: 0,
                // « mine » calculé par le serveur ; ancien schéma : comparaison avec l'identifiant de l'auteur, s'il est renvoyé.
                mine = this["mine"]?.jsonPrimitive?.booleanOrNull ?: (this["device_id"]?.jsonPrimitive?.contentOrNull == device),
            ).takeIf { this["active"]?.jsonPrimitive?.booleanOrNull != false }
        }

        private fun parseDate(iso: String?): Long? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
    }
}
