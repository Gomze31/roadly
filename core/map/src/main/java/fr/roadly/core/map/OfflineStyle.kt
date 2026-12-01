package fr.roadly.core.map

import android.content.Context
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.module.http.HttpRequestUtil

/**
 * Le téléchargement hors connexion de MapLibre ne lit un style que par HTTP : avec un style embarqué (`asset://`), la région
 * restait à 0 % (« Unable to parse resourceUrl asset://… », constaté sur le HONOR). Le style embarqué reçoit donc une adresse
 * `https://style.roadly.invalid/…` ([downloadUrl]) que [OfflineStyleBridge] sert depuis les assets, sans requête réseau
 * (`.invalid` est un domaine réservé qui ne se résout jamais). Les tuiles, polices et sprites que ce style référence sont
 * ceux de la carte affichée : une fois en cache hors connexion, ils servent au style `asset://` tel quel.
 */
object OfflineStyle {
    const val ASSET_SCHEME = "asset://"
    const val HOST = "style.roadly.invalid"
    private const val STYLE_DIR = "styles/"

    /** Adresse du style pour une région hors connexion : stable pour un style embarqué, inchangée pour un style distant. */
    fun downloadUrl(styleUrl: String): String =
        if (styleUrl.startsWith(ASSET_SCHEME)) "https://$HOST/" + styleUrl.removePrefix(ASSET_SCHEME).trimStart('/') else styleUrl

    /** Chemin d'asset à servir pour cette requête ; null = requête ordinaire, ou chemin refusé (seuls les fichiers `.json` du dossier `styles`). */
    fun assetPath(host: String, encodedPath: String): String? {
        if (host != HOST) return null
        val path = encodedPath.trimStart('/')
        val name = path.removePrefix(STYLE_DIR)
        val ok = path.startsWith(STYLE_DIR) && name.endsWith(".json") && '/' !in name && '%' !in name && ".." !in name
        return path.takeIf { ok }
    }
}

/** Installe le client HTTP de MapLibre qui sert les styles embarqués à [OfflineStyle.HOST] ; à appeler une fois, au démarrage. */
object OfflineStyleBridge {
    fun install(context: Context) {
        val assets = context.applicationContext.assets
        val client = OkHttpClient.Builder()
            // Même réglage que le client par défaut de MapLibre.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 })
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url.host != OfflineStyle.HOST) return@addInterceptor chain.proceed(request)
                // Hôte réservé : jamais de réseau, même pour un chemin refusé (404).
                val bytes = OfflineStyle.assetPath(request.url.host, request.url.encodedPath)
                    ?.let { path -> runCatching { assets.open(path).use { it.readBytes() } }.getOrNull() }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(if (bytes != null) 200 else 404).message(if (bytes != null) "OK" else "Not Found")
                    .body((bytes ?: ByteArray(0)).toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        HttpRequestUtil.setOkHttpClient(client)
    }
}
