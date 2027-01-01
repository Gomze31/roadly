package fr.roadly.feature.voice

import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.model.ReportKind
import fr.roadly.feature.voice.VoiceIntent.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandParserTest {
    @Test fun trafficAndDetours() {
        org.junit.Assert.assertEquals(VoiceIntent.Traffic, VoiceCommandParser.parse("Combien de retard ?"))
        check(VoiceCommandParser.parse("Je veux arriver avant 18 h 35") == VoiceIntent.Deadline(1115))
        check(VoiceCommandParser.parse("Coût aller-retour") == VoiceIntent.ReturnCost)
        check(VoiceCommandParser.parse("Préviens-moi dix minutes avant l’arrivée") == VoiceIntent.Reminder(true))
        check(VoiceCommandParser.parse("Ajoute une boulangerie sur ma route") is VoiceIntent.FindStop)
        check(VoiceCommandParser.parse("Confirme l’étape") == VoiceIntent.ConfirmStop)
        check(VoiceCommandParser.parse("Trouve-moi une station-service sur mon trajet") is VoiceIntent.FindStop)
        check(VoiceCommandParser.parse("Trouve-moi un parking près de ma destination") is VoiceIntent.FindStop)
        org.junit.Assert.assertEquals(VoiceIntent.Lanes, VoiceCommandParser.parse("Quelle voie prendre ?"))
        org.junit.Assert.assertEquals(VoiceIntent.Comparison, VoiceCommandParser.parse("Suis-je en avance ?"))
        org.junit.Assert.assertEquals(VoiceIntent.Traffic, VoiceCommandParser.parse("Combien de temps je vais perdre dans les bouchons ?"))
        org.junit.Assert.assertEquals(VoiceIntent.Detour(true), VoiceCommandParser.parse("Accepte le détour"))
        org.junit.Assert.assertEquals(VoiceIntent.Detour(false), VoiceCommandParser.parse("Garde mon trajet"))
    }
    private fun p(s: String) = VoiceCommandParser.parse(s)

    @Test fun `going home and to work`() {
        listOf("Rentrer à la maison", "rentre à la maison", "Emmène-moi à la maison", "Ramène-moi chez moi", "maison", "On va chez moi").forEach {
            assertEquals(it, VoiceIntent.Navigate(Target.Home), p(it))
        }
        listOf("Emmène-moi au travail", "Va au boulot", "au bureau", "je vais au travail").forEach {
            assertEquals(it, VoiceIntent.Navigate(Target.Work), p(it))
        }
    }

    @Test fun `free destinations are kept for geocoding`() {
        assertEquals(VoiceIntent.Navigate(Target.Query("capitole de toulouse")), p("Emmène-moi au Capitole de Toulouse"))
        assertEquals(VoiceIntent.Navigate(Target.Query("gare matabiau")), p("Navigue vers la gare Matabiau"))
        assertEquals(VoiceIntent.Navigate(Target.Query("12 rue de la paix paris")), p("Je voudrais aller au 12 rue de la Paix, Paris"))
        assertEquals(VoiceIntent.Navigate(Target.Query("bordeaux")), p("Itinéraire pour Bordeaux"))
    }

    @Test fun `questions about what lies ahead on the route`() {
        listOf("Quelle est la prochaine limitation ?", "c'est quoi la limitation suivante", "prochaine limite de vitesse", "la limitation change quand").forEach {
            assertEquals(it, VoiceIntent.NextSpeedLimit, p(it))
        }
        listOf("Y a-t-il un péage ?", "est-ce qu'il y a des péages sur la route", "combien de péages", "où est le prochain péage", "y a-t-il un péage en flux libre").forEach {
            assertEquals(it, VoiceIntent.TollsAhead, p(it))
        }
        listOf("Y a-t-il des zones de danger ?", "combien de zones de danger", "où est la prochaine zone de danger", "est-ce qu'il y a des radars").forEach {
            assertEquals(it, VoiceIntent.DangerZonesAhead, p(it))
        }
        listOf("Résumé du trajet", "fais-moi un résumé de la route", "récapitulatif de l'itinéraire", "qu'est-ce qui m'attend").forEach {
            assertEquals(it, VoiceIntent.RouteSummary, p(it))
        }
    }

    @Test fun `a question about the route is not taken for an order or a report`() {
        // La limitation en cours reste la question d'origine.
        assertEquals(VoiceIntent.SpeedLimit, p("Quelle est la limitation ?"))
        // Éviter les péages reste un ordre, même tourné en question.
        assertEquals(VoiceIntent.Avoid(AvoidOption.TOLLS, true), p("Y a-t-il un itinéraire sans péage ?"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.TOLLS, true), p("Évite les péages"))
        // Une affirmation reste un signalement ; seule la question interroge le trajet.
        assertEquals(VoiceIntent.Report(ReportKind.HAZARD), p("Il y a un danger"))
        assertEquals(VoiceIntent.Report(ReportKind.HAZARD), p("Signale une zone de danger"))
        // Les autres questions gardent leur sens.
        assertEquals(VoiceIntent.ArrivalTime, p("Quand est-ce qu'on arrive ?"))
        assertEquals(VoiceIntent.NextInstruction, p("Quelle est la prochaine sortie ?"))
        assertEquals(VoiceIntent.Remaining, p("Combien de kilomètres il reste ?"))
    }

    @Test fun `avoid options switch on and off`() {
        assertEquals(VoiceIntent.Avoid(AvoidOption.TOLLS, true), p("Évite les péages"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.TOLLS, true), p("itinéraire sans péage"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.HIGHWAYS, true), p("évite l'autoroute"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.TUNNELS, true), p("pas de tunnels"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.FERRIES, true), p("évite les ferries"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.TOLLS, false), p("autorise les péages"))
        assertEquals(VoiceIntent.Avoid(AvoidOption.HIGHWAYS, false), p("n'évite plus les autoroutes"))
    }

    @Test fun `reports map to community report kinds`() {
        assertEquals(VoiceIntent.Report(ReportKind.ACCIDENT), p("Signale un accident"))
        assertEquals(VoiceIntent.Report(ReportKind.JAM), p("il y a un bouchon"))
        assertEquals(VoiceIntent.Report(ReportKind.ROADWORK), p("signaler des travaux"))
        assertEquals(VoiceIntent.Report(ReportKind.CLOSED), p("signale une route fermée"))
        assertEquals(VoiceIntent.Report(ReportKind.POTHOLE), p("attention nid de poule"))
        assertEquals(VoiceIntent.Report(ReportKind.OBSTACLE), p("il y a un objet sur la route"))
        assertEquals(VoiceIntent.Report(ReportKind.WEATHER), p("signale du verglas"))
    }

    @Test fun `trip questions`() {
        assertEquals(VoiceIntent.ArrivalTime, p("À quelle heure j'arrive ?"))
        assertEquals(VoiceIntent.ArrivalTime, p("Quand est-ce qu'on arrive"))
        assertEquals(VoiceIntent.Remaining, p("Combien de kilomètres il reste ?"))
        assertEquals(VoiceIntent.Remaining, p("c'est encore loin ?"))
        assertEquals(VoiceIntent.NextInstruction, p("C'est quoi la prochaine direction"))
        assertEquals(VoiceIntent.NextInstruction, p("je tourne où ?"))
        assertEquals(VoiceIntent.SpeedLimit, p("Quelle est la limitation ?"))
        assertEquals(VoiceIntent.Recalculate, p("Trouve un autre itinéraire"))
    }

    @Test fun `nearby places`() {
        assertEquals(VoiceIntent.Nearby(PoiCategory.FUEL), p("Trouve une station essence"))
        assertEquals(VoiceIntent.Nearby(PoiCategory.FUEL), p("Je dois faire le plein, trouve une station"))
        assertEquals(VoiceIntent.Nearby(PoiCategory.PARKING), p("Où est-ce que je peux me garer, trouve un parking"))
        assertEquals(VoiceIntent.Nearby(PoiCategory.CHARGING), p("cherche une borne de recharge"))
        assertEquals(VoiceIntent.Nearby(PoiCategory.REST_AREA), p("trouve une aire de repos"))
        assertEquals(VoiceIntent.Nearby(PoiCategory.RESTAURANT), p("je veux manger, trouve un restaurant"))
    }

    @Test fun `voice, stop and help`() {
        assertEquals(VoiceIntent.Mute(true), p("coupe la voix"))
        assertEquals(VoiceIntent.Mute(true), p("silence"))
        assertEquals(VoiceIntent.Mute(false), p("remets la voix"))
        assertEquals(VoiceIntent.StopGuidance, p("Arrête le guidage"))
        assertEquals(VoiceIntent.StopGuidance, p("stop"))
        assertEquals(VoiceIntent.Help, p("Qu'est-ce que je peux dire ?"))
    }

    @Test fun `anything else is reported as not understood`() {
        assertTrue(p("raconte-moi une blague") is VoiceIntent.Unknown)
        assertTrue(p("") is VoiceIntent.Unknown)
    }
}
