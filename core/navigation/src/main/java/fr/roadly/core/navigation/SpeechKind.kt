package fr.roadly.core.navigation

import fr.roadly.core.data.repository.AnnouncementMode

/**
 * Nature d'une annonce de la session, pour le réglage « Ce que Roadly annonce ».
 * [DANGER] : ce qui demande de lever le pied ou de regarder (zone de danger, passage à niveau, ralentisseur, virage serré,
 * baisse de limitation, GPS perdu). [GUIDANCE] : tout le reste (manœuvres, recalcul, péage, pause, arrivée).
 */
enum class SpeechKind { GUIDANCE, DANGER }

/** Ce que devient une annonce : dite, remplacée par un bip, ou passée sous silence. */
enum class SpeechDecision { SPEAK, BEEP, SILENT }

/** Seul endroit où le mode d'annonce se traduit en décision ; le guidage et la conduite libre y passent tous les deux. */
fun AnnouncementMode.decide(kind: SpeechKind): SpeechDecision = when (this) {
    AnnouncementMode.ALL -> SpeechDecision.SPEAK
    AnnouncementMode.DANGERS_ONLY -> if (kind == SpeechKind.DANGER) SpeechDecision.SPEAK else SpeechDecision.SILENT
    AnnouncementMode.BEEPS_ONLY -> if (kind == SpeechKind.DANGER) SpeechDecision.BEEP else SpeechDecision.SILENT
}
