package fr.roadly.feature.voice

import fr.roadly.core.model.ReportKind
import fr.roadly.core.model.RoutePreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class VoiceRepliesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun ms(h: Int, m: Int) = LocalDateTime.of(2026, 11, 9, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test fun `times, durations and distances are written to be spoken`() {
        assertEquals("14 heures 3", VoiceReplies.spokenClock(ms(14, 3), zone))
        assertEquals("9 heures", VoiceReplies.spokenClock(ms(9, 0), zone))
        assertEquals("18 minutes", VoiceReplies.spokenDuration(18 * 60.0))
        assertEquals("1 minute", VoiceReplies.spokenDuration(20.0))
        assertEquals("1 heure 5", VoiceReplies.spokenDuration(65 * 60.0))
        assertEquals("2 heures", VoiceReplies.spokenDuration(120 * 60.0))
        assertEquals("600 mètres", VoiceReplies.spokenDistance(604.0))
        assertEquals("23 kilomètres", VoiceReplies.spokenDistance(22_800.0))
        // Entre 1 et 10 km : une décimale seulement quand elle dit quelque chose.
        assertEquals("3,5 kilomètres", VoiceReplies.spokenDistance(3_500.0))
        assertEquals("3 kilomètres", VoiceReplies.spokenDistance(3_000.0))
        assertEquals("1 kilomètre", VoiceReplies.spokenDistance(1_000.0))
    }

    private fun outlook(
        profile: Boolean = true, next: fr.roadly.core.navigation.SpeedLimitChange? = null, booths: Int = 0, boothM: Double? = null,
        gantries: Int = 0, gantryM: Double? = null, zones: Int = 0, zoneM: Double? = null, lights: Int = 0,
    ) = fr.roadly.core.navigation.RouteOutlook(profile, next, booths, boothM, gantries, gantryM, zones, zoneM, lights)

    @Test fun `next speed limit answer`() {
        assertEquals("Limitation à 70 kilomètres heure dans 800 mètres.", VoiceReplies.nextLimit(outlook(next = fr.roadly.core.navigation.SpeedLimitChange(70, 804.0))))
        assertEquals("Aucun changement de limitation connu sur le reste du trajet.", VoiceReplies.nextLimit(outlook()))
        assertEquals(VoiceReplies.NO_PROFILE, VoiceReplies.nextLimit(outlook(profile = false)))
    }

    @Test fun `tolls answer names barriers and free-flow gantries apart`() {
        assertEquals("Aucun péage connu sur le reste du trajet.", VoiceReplies.tolls(outlook()))
        assertEquals("Il reste 1 gare de péage. Elle est dans 20 kilomètres.", VoiceReplies.tolls(outlook(booths = 1, boothM = 20_000.0)))
        assertEquals(
            "Il reste 2 gares de péage et 1 portique en flux libre, à payer en ligne. Le prochain péage est dans 3,5 kilomètres.",
            VoiceReplies.tolls(outlook(booths = 2, boothM = 9_000.0, gantries = 1, gantryM = 3_500.0)),
        )
        assertEquals("Il reste 2 portiques en flux libre, à payer en ligne. Le prochain est dans 600 mètres.", VoiceReplies.tolls(outlook(gantries = 2, gantryM = 604.0)))
        assertEquals("sans profil : inconnu, pas « aucun »", VoiceReplies.NO_PROFILE, VoiceReplies.tolls(outlook(profile = false)))
    }

    @Test fun `danger zones answer never gives more than a zone and a distance`() {
        assertEquals("Aucune zone de danger connue sur le reste du trajet.", VoiceReplies.dangerZones(outlook()))
        assertEquals("1 zone de danger sur le reste du trajet, dans 3 kilomètres.", VoiceReplies.dangerZones(outlook(zones = 1, zoneM = 3_000.0)))
        assertEquals("3 zones de danger sur le reste du trajet. La prochaine est dans 800 mètres.", VoiceReplies.dangerZones(outlook(zones = 3, zoneM = 800.0)))
        assertEquals("Vous êtes dans une zone de danger. C'est la dernière du trajet.", VoiceReplies.dangerZones(outlook(zones = 1, zoneM = 0.0)))
        assertEquals("Vous êtes dans une zone de danger. Il en reste 2 autres ensuite.", VoiceReplies.dangerZones(outlook(zones = 3, zoneM = 0.0)))
        // Les zones ne dépendent pas du profil du tracé.
        assertEquals("1 zone de danger sur le reste du trajet, dans 3 kilomètres.", VoiceReplies.dangerZones(outlook(profile = false, zones = 1, zoneM = 3_000.0)))
    }

    @Test fun `route summary gathers what is left`() {
        assertEquals(
            "Il reste 80 kilomètres, environ 1 heure 9. 1 péage, 2 zones de danger, 12 carrefours à feux.",
            VoiceReplies.summary(80_000.0, 69 * 60.0, outlook(booths = 1, boothM = 1.0, zones = 2, zoneM = 1.0, lights = 12)),
        )
        assertEquals("Il reste 5 kilomètres, environ 8 minutes. Aucun péage, aucune zone de danger, 1 carrefour à feux.", VoiceReplies.summary(5_000.0, 8 * 60.0, outlook(lights = 1)))
        assertEquals(
            "Il reste 5 kilomètres, environ 8 minutes. 1 zone de danger. Péages et limitations inconnus pour cet itinéraire.",
            VoiceReplies.summary(5_000.0, 8 * 60.0, outlook(profile = false, zones = 1, zoneM = 1.0)),
        )
    }

    @Test fun `trip answers`() {
        assertEquals("Arrivée prévue à 14 heures 3, dans 18 minutes.", VoiceReplies.arrival(ms(14, 3), 18 * 60.0, zone))
        assertEquals("Il reste 600 mètres, environ 2 minutes.", VoiceReplies.remaining(600.0, 120.0))
        assertEquals("Dans 200 mètres : Tournez à droite sur la rue de Metz.", VoiceReplies.next(198.0, "Tournez à droite sur la rue de Metz."))
        assertEquals("Limitation à 50 kilomètres heure.", VoiceReplies.speedLimit(50))
        assertEquals("La limitation n'est pas connue ici.", VoiceReplies.speedLimit(null))
    }

    @Test fun `avoid options are applied and the arrival change is announced`() {
        assertEquals(RoutePreferences(avoidTunnels = true), VoiceReplies.apply(RoutePreferences(), AvoidOption.TUNNELS, true))
        assertEquals(RoutePreferences(), VoiceReplies.apply(RoutePreferences(avoidTolls = true), AvoidOption.TOLLS, false))
        assertEquals("J'évite les péages. 7 minutes de plus.", VoiceReplies.avoidDone(AvoidOption.TOLLS, true, 7))
        assertEquals("J'évite les autoroutes. Même heure d'arrivée.", VoiceReplies.avoidDone(AvoidOption.HIGHWAYS, true, 0))
        assertEquals("Les péages sont de nouveau autorisés. 1 minute de moins.", VoiceReplies.avoidDone(AvoidOption.TOLLS, false, -1))
        assertEquals("J'évite les tunnels. Ce sera appliqué à vos prochains itinéraires.", VoiceReplies.avoidDone(AvoidOption.TUNNELS, true, null))
    }

    @Test fun `reports thank the driver`() {
        assertEquals("Signalement envoyé : accident. Merci !", VoiceReplies.reported(ReportKind.ACCIDENT))
        assertEquals("Signalement envoyé : route fermée. Merci !", VoiceReplies.reported(ReportKind.CLOSED))
    }
}
