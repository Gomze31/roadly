package fr.roadly.core.data.repository

/**
 * Réglage « Moment des annonces » : facteur appliqué aux distances d'annonce des manœuvres ([factor] > 1 = plus tôt).
 * [key] est la valeur enregistrée ; une valeur inconnue (fichier d'une autre version) revient à [NORMAL].
 */
enum class AnnouncementTiming(val key: String, val factor: Double) {
    EARLIER("earlier", 1.3),
    NORMAL("normal", 1.0),
    LATER("later", 0.75);

    companion object {
        fun fromKey(key: String?): AnnouncementTiming = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}
