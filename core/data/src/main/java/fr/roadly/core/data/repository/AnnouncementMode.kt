package fr.roadly.core.data.repository

/**
 * Réglage « Ce que Roadly annonce » quand la voix est activée : toutes les consignes, les dangers seulement, ou des bips sans
 * voix. « Rien » est le réglage « Guidage vocal » coupé, qui fait aussi taire les bips.
 * [key] est la valeur enregistrée ; une valeur inconnue (fichier d'une autre version) revient à [ALL].
 */
enum class AnnouncementMode(val key: String) {
    ALL("all"),
    DANGERS_ONLY("dangers"),
    BEEPS_ONLY("beeps");

    companion object {
        fun fromKey(key: String?): AnnouncementMode = entries.firstOrNull { it.key == key } ?: ALL
    }
}
