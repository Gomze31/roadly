package fr.roadly.core.geocoding

import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Banc d'essai réel de la recherche (BAN et Photon en ligne), depuis le centre de Toulouse : pour chaque saisie, le lieu attendu
 * doit sortir en premier. Inactif sauf avec -ProadlyLive=true. Une pause sépare les saisies : Photon est un
 * service public à usage raisonnable, et il bloque l'adresse qui l'interroge en rafale.
 */
class SearchLiveTest {
    /** [query] doit faire sortir un lieu dont le nom contient [name] et dont le nom ou l'adresse contient [where]. */
    /** [kind] : nature attendue (« Supermarché »), quand le nom seul ne distingue pas l'établissement de ses annexes. */
    private data class Case(val query: String, val name: String, val where: String, val maxKmFromToulouse: Double = 30.0, val kind: String = "")

    private val cases = listOf(
        Case("carrefour labege", "carrefour", "labege", kind = "Supermarché"),
        Case("ikea toulouse", "ikea", "roques", kind = "Meubles"),
        Case("leclerc blagnac", "leclerc", "blagnac", kind = "Supermarché"),
        Case("decathlon colomiers", "decathlon", "colomiers", kind = "Sport"),
        Case("auchan balma", "auchan", "toulouse", kind = "Supermarché"), // Auchan Gramont : à la limite de Balma, adresse à Toulouse
        Case("leroy merlin balma", "leroy merlin", "balma", kind = "Bricolage"),
        Case("castorama saint orens", "castorama", "saint orens", kind = "Bricolage"),
        Case("lidl castanet", "lidl", "castanet", kind = "Supermarché"),
        Case("intermarche ramonville", "intermarche", "ramonville", kind = "Supermarché"),
        Case("mcdonald's labege", "mcdonald", "labege", kind = "Restauration rapide"),
        Case("leclerc saint orens", "leclerc", "saint orens", kind = "Supermarché"),
        Case("gifi saint orens", "gifi", "saint orens"),
        Case("action portet", "action", "portet"),
        Case("but toulouse", "but", "toulouse"),
        Case("conforama toulouse", "conforama", ""), // aucun Conforama dans Toulouse même : ceux de l'agglomération
        Case("cite de l'espace", "cite de l espace", "toulouse"),
        Case("stade ernest wallon", "ernest wallon", "toulouse"),
        Case("hopital purpan", "purpan", "toulouse"),
        Case("boulanger portet sur garonne", "boulanger", "portet"),
        Case("darty portet", "darty", "portet"),
        Case("cultura balma", "cultura", "balma"),
        Case("carrefour portet sur garonne", "carrefour", "portet", kind = "Supermarché"),
        Case("fnac toulouse", "fnac", "toulouse"),
        Case("ikea bordeaux", "ikea", "bordeaux", maxKmFromToulouse = 260.0, kind = "Rocade"), // Bordeaux-Lac, pas le point de vente du centre
        Case("mairie labege", "mairie", "labege", kind = "Mairie"),
        Case("carrefour toulouse", "carrefour", "toulouse", kind = "Supermarché"),
        Case("decathlon toulouse", "decathlon", "", kind = "Sport"),
        Case("leclerc roques", "leclerc", "roques", kind = "Supermarché"),
        Case("auchan toulouse", "auchan", "toulouse", kind = "Supermarché"),
        Case("pharmacie labege", "pharmacie", "labege", kind = "Pharmacie"),
        Case("boulangerie ramonville", "", "ramonville", kind = "Boulangerie"),
        Case("auchan voyages toulouse", "auchan voyages", "toulouse", kind = "Agence de voyages"),
        Case("carrefour purpan", "carrefour", "toulouse", kind = "Supermarché"),
        Case("leclerc drive roques", "leclerc drive", "roques"),
        Case("darty toulouse", "darty", "", kind = "Électronique"),
        Case("castorama toulouse", "castorama", "", kind = "Bricolage"),
        Case("super u toulouse", "super u", "", kind = "Supermarché"), // aucun Super U dans Toulouse même : ceux de l'agglomération
        Case("carrefour market purpan", "carrefour market", "toulouse"),
        Case("leclerc rouffiac", "leclerc", "rouffiac", kind = "Supermarché"),

        Case("gare de labege", "gare", "labege"),

        Case("gare matabiau", "matabiau", "toulouse"),
        Case("aeroport toulouse blagnac", "aeroport", "blagnac"),
        Case("zenith toulouse", "zenith", "toulouse"),
        Case("clinique pasteur toulouse", "pasteur", "toulouse"),
        Case("10 rue de metz toulouse", "10 rue de metz", "toulouse"),
        Case("place du capitole toulouse", "capitole", "toulouse"),
        Case("labege", "labege", "labege"),
    )

    @Test fun expectedPlaceComesFirst() = runBlocking {
        assumeTrue(System.getProperty("roadly.live") == "true")
        val dispatchers = object : DispatcherProvider {
            override val io = Dispatchers.IO; override val default = Dispatchers.Default; override val main = Dispatchers.Unconfined
        }
        val config = object : ProviderConfigRepository {
            override val config = flowOf(ProviderConfig.DEFAULT)
            override suspend fun override(config: ProviderConfig) = Unit
            override suspend fun reset() = Unit
        }
        val json = Json { ignoreUnknownKeys = true }
        // Les services publics refusent l'en-tête par défaut d'OkHttp : le banc s'annonce, sans rien d'identifiant.
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "Roadly-banc-de-recherche/1").build())
        }.build()
        val api = ApiClient(http, dispatchers)
        val geocoder = CompositeGeocoder(BanGeocodingProvider(api, config, json), PhotonGeocodingProvider(api, config, json))
        val toulouse = GeoPoint(43.6045, 1.4440)

        var misses = 0
        for (case in cases) {
            val places = (geocoder.search(case.query, toulouse) as? Outcome.Success)?.value.orEmpty()
            // Le bon lieu porte le nom attendu, cite la commune attendue et se trouve bien dans la région visée : citer « Balma »
            // depuis Sète ne compte pas.
            fun fits(i: Int): Boolean = places.getOrNull(i)?.let { p ->
                SearchRanking.normalize(p.name).contains(SearchRanking.normalize(case.name)) &&
                    SearchRanking.normalize(p.name + " " + SearchRanking.communeOf(p)).contains(SearchRanking.normalize(case.where)) &&
                    p.point.distanceTo(toulouse) <= case.maxKmFromToulouse * 1000.0 &&
                    SearchRanking.normalize(p.address.orEmpty()).contains(SearchRanking.normalize(case.kind))
            } == true
            val rank = places.indices.firstOrNull { fits(it) }
            val ok = rank == 0
            if (!ok) misses++
            println("${if (ok) "OK  " else "RATÉ"} ${case.query.padEnd(30)} attendu au rang ${rank?.plus(1) ?: "—"} sur ${places.size}")
            if (ok) places.first().let { p -> println("        → ${p.name} — ${p.address ?: ""} [${p.source}]") }
            places.take(if (ok) 0 else 6).forEachIndexed { i, p -> println("        ${i + 1}. ${p.name} — ${p.address ?: ""} [${p.source}]") }
            delay(PAUSE_MS)
        }
        println("Bilan : ${cases.size - misses} sur ${cases.size}")
        assertTrue("$misses saisie(s) ne font pas sortir le lieu attendu en premier", misses == 0)
    }

    private companion object {
        const val PAUSE_MS = 2_500L
    }
}
