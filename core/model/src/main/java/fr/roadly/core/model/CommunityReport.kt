package fr.roadly.core.model

/** Types de signalement (mêmes noms que l'enum SQL `report_kind`). */
enum class ReportKind { ACCIDENT, JAM, OBSTACLE, CLOSED, ROADWORK, WEATHER, POTHOLE, WORK_LIGHT, HAZARD }

/** Signalement actif renvoyé par le service communautaire. */
data class CommunityReport(
    val id: String,
    val kind: ReportKind,
    val point: GeoPoint,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val confirmations: Int,
    val denials: Int,
    /** Émis par cet appareil (pas de vote possible). */
    val mine: Boolean,
) {
    /** Incident d'une source officielle (Bison Futé) présenté comme un signalement : il ne se confirme ni ne se dément. */
    val official: Boolean get() = id.startsWith(OFFICIAL_ID_PREFIX)

    fun confidence(nowMs: Long): String = when {
        expiresAtEpochMs <= nowMs -> "Expiré"
        official -> "Source officielle"
        denials >= 2 && denials >= confirmations -> "Présence contestée"
        nowMs - createdAtEpochMs > 30 * 60_000L -> "À revérifier"
        confirmations >= 3 && denials == 0 -> "Confirmé plusieurs fois"
        confirmations > denials -> "Confirmé par la communauté"
        else -> "À confirmer"
    }

    companion object {
        const val OFFICIAL_ID_PREFIX = "bf:"
    }
}
