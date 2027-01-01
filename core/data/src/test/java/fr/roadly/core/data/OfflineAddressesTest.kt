package fr.roadly.core.data

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineAddressesTest {
    @Test fun downloadSearchReplaceAndRemove() = runBlocking {
        val store = OfflineAddresses(RuntimeEnvironment.getApplication())
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use {
            it.write("id;f;numero;rep;nom_voie;code_postal;insee;nom_commune;z;a;x;y;lon;lat;type\n")
            it.write("1;;12;;Rue de la Liberté;31000;;Toulouse;;;;;1.45;43.60;test\n")
        }
        check(!OfflineAddresses.valid("../") && OfflineAddresses.valid("2A"))
        store.install("31", bytes.toByteArray().inputStream()) {}
        check(store.find("12 rue liberte toul", null, 3).single().point.lon == 1.45)
        check(store.find("15 rue liberte", null, 3).isEmpty())
        check(runCatching { store.install("31", byteArrayOf(1).inputStream()) {} }.isFailure)
        check(store.find("12 rue liberté", null, 3).isNotEmpty())
        store.remove("31")
        check(store.installed().isEmpty())
    }

    @Test fun departmentalFile() = runBlocking {
        val file = System.getenv("ROADLY_BAN_TEST")
        org.junit.Assume.assumeTrue(!file.isNullOrBlank())
        val store = OfflineAddresses(RuntimeEnvironment.getApplication())
        java.io.File(requireNotNull(file)).inputStream().use { store.install("48", it) {} }
        check(store.find("Mende", null, 5).isNotEmpty())
        store.remove("48")
    }
}
