package fr.roadly.feature.settings

import android.content.Context
import java.text.Normalizer

internal fun String.searchKey() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").trim()

internal fun findSettings(context: Context, query: String): List<SettingsEntry> {
    val words = query.searchKey().split(Regex("\\s+"))
    return SettingsHomeGroups.flatMap { it.second }.flatMap { item ->
        if (item is SettingsEntry.Menu) item.menu.entries else listOf(item)
    }.distinct().filter { item ->
        val (title, subtitle, tags) = when (item) {
            is SettingsEntry.Menu -> return@filter false
            is SettingsEntry.Link -> Triple(item.title, item.subtitle, item.link.name)
            is SettingsEntry.Page -> with(item.page) {
                val aliases = when (this) {
                    SettingsPage.DISPLAY -> "amoled nuit jour luminosité thème carte couleur"
                    SettingsPage.ANDROID_AUTO -> "gemini volant ford sync tableau de bord"
                    SettingsPage.UPDATES -> "stable bêta nightly github apk téléchargement"
                    SettingsPage.DATA -> "cartes carte hors ligne connexion téléchargement stockage exporter importer confidentialité sauvegarde effacer"
                    SettingsPage.ROUTES -> "péage autoroute ferry trajet"
                    SettingsPage.VOICE -> "audio son volume annonces"
                    SettingsPage.SPEED -> "limitation vitesse"
                    else -> ""
                }
                Triple(title, subtitle, name + " " + aliases)
            }
        }
        val text = (context.getString(title) + " " + context.getString(subtitle) + " " + tags).searchKey()
        words.all { it in text }
    }
}
