package fr.roadly.core.scooter.regulation

import fr.roadly.core.scooter.segment.WayCategory

/** Règles vélo par code pays ISO 3166-1 alpha-2 ; la France est le pays par défaut. */
object BicycleRegulations {
    val DEFAULT: ScooterRegulation = FranceBicycleRegulation

    /** Pays sans règles intégrées : seules les interdictions explicites des données sont affirmées. */
    fun forCountry(code: String?): ScooterRegulation {
        if (code.isNullOrBlank() || code.uppercase() == "FR") return DEFAULT
        return UnsupportedCountryBicycleRegulation(code.uppercase())
    }
}

/**
 * Ce que les données disent explicitement pour un vélo, quel que soit le pays : tags OSM d'accès, autoroutes, escaliers,
 * travaux. Le tag `small_electric_vehicle` (trottinettes) n'est jamais lu ici. Null = rien de décisif.
 */
internal fun explicitBicycleAssessment(f: SegmentFacts): LegalAssessment? {
    val bike = f.bicycleAccess
    if (bike == "no") return LegalAssessment(LegalStatus.FORBIDDEN, "Interdit aux vélos (OSM bicycle=no)")
    if (bike == "use_sidepath") return LegalAssessment(LegalStatus.FORBIDDEN, "Piste latérale obligatoire (OSM bicycle=use_sidepath)")
    if (f.category == WayCategory.STEPS) return LegalAssessment(LegalStatus.NOT_RIDABLE, "Escaliers : vélo à porter")
    if (bike == "dismount") return LegalAssessment(LegalStatus.NOT_RIDABLE, "Pied à terre obligatoire (OSM bicycle=dismount)")
    if (f.category == WayCategory.CONSTRUCTION) return LegalAssessment(LegalStatus.FORBIDDEN, "Voie en travaux, fermée à la circulation (OSM)")
    if (f.roadClass == "motorway") return LegalAssessment(LegalStatus.FORBIDDEN, "Autoroute : interdite aux vélos")
    if (f.motorroad) return LegalAssessment(LegalStatus.FORBIDDEN, "Route express (OSM motorroad=yes) : interdite aux vélos")
    if (bike == "yes" || bike == "designated" || bike == "permissive") {
        return LegalAssessment(LegalStatus.ALLOWED, "Accès des vélos indiqué dans OSM (bicycle=$bike)")
    }
    if (f.generalAccess == "no" || f.generalAccess == "private") {
        return LegalAssessment(LegalStatus.FORBIDDEN, "Accès interdit ou privé (OSM access=${f.generalAccess})")
    }
    return null
}

/** Pays sans règles vélo intégrées : aucune autorisation n'est affirmée au-delà des tags explicites. */
class UnsupportedCountryBicycleRegulation(override val countryCode: String) : ScooterRegulation {
    override val displayName = "Pays $countryCode (règles vélo non intégrées)"
    override val maxSpeedKmh = Double.MAX_VALUE
    override val references = emptyList<String>()
    override fun assess(f: SegmentFacts): LegalAssessment = explicitBicycleAssessment(f)
        ?: LegalAssessment(LegalStatus.UNVERIFIED, "Réglementation vélo $countryCode non intégrée à Roadly : à vérifier localement")
}

/**
 * France — cycles (Code de la route) : la chaussée leur est ouverte, en agglomération comme en dehors, quelle que soit
 * la limitation ; autoroutes interdites (R421-2) ; trottoirs réservés aux piétons, sauf enfants de moins de huit ans
 * (R412-34) ; aires piétonnes à l'allure du pas (R431-9). La règle des trottinettes (R412-43-1 : 50 km/h au plus, pas de
 * chaussée hors agglomération) ne s'applique pas aux vélos et n'est pas consultée ici.
 */
object FranceBicycleRegulation : ScooterRegulation {
    override val countryCode = "FR"
    override val displayName = "France (vélo)"
    /** Aucune vitesse maximale par construction pour un vélo : valeur jamais utilisée pour le routage. */
    override val maxSpeedKmh = Double.MAX_VALUE
    override val references = listOf(
        "Code de la route, art. R421-2 (autoroutes interdites aux cycles)",
        "Code de la route, art. R412-34 (trottoirs)",
        "Code de la route, art. R431-9 (pistes, bandes, aires piétonnes)",
    )

    override fun assess(f: SegmentFacts): LegalAssessment {
        explicitBicycleAssessment(f)?.let { return it }
        return when (f.category) {
            WayCategory.CYCLE_TRACK -> LegalAssessment(LegalStatus.ALLOWED, "Piste cyclable")
            WayCategory.CYCLE_LANE -> LegalAssessment(LegalStatus.ALLOWED, "Bande cyclable")
            WayCategory.GREENWAY -> LegalAssessment(LegalStatus.ALLOWED, "Voie verte")
            WayCategory.LIVING_STREET -> LegalAssessment(LegalStatus.ALLOWED, "Zone de rencontre (20 km/h)")
            WayCategory.SHARED_ROAD -> LegalAssessment(LegalStatus.ALLOWED, "Chaussée ouverte aux vélos : aucune interdiction dans les données")
            WayCategory.PEDESTRIAN_ZONE -> LegalAssessment(LegalStatus.ALLOWED, "Aire piétonne : autorisée à l'allure du pas, sans gêner les piétons (R431-9)")
            WayCategory.ALLOWED_PATH -> LegalAssessment(LegalStatus.ALLOWED, "Chemin ouvert aux cycles d'après les données")
            WayCategory.SIDEWALK -> LegalAssessment(LegalStatus.UNVERIFIED, "Voie piétonne sans accès vélo indiqué : rouler sur un trottoir est interdit (R412-34)")
            WayCategory.CROSSING -> LegalAssessment(LegalStatus.UNVERIFIED, "Traversée piétonne : sans passage cyclable, traversez à pied")
            WayCategory.PATH -> LegalAssessment(LegalStatus.UNVERIFIED, "Chemin : accès vélo non indiqué dans les données")
            WayCategory.FERRY -> LegalAssessment(LegalStatus.UNVERIFIED, "Bac : conditions d'embarquement à vérifier")
            WayCategory.UNKNOWN -> LegalAssessment(LegalStatus.UNVERIFIED, "Type de voie inconnu")
            WayCategory.STEPS, WayCategory.CONSTRUCTION -> error("traité par explicitBicycleAssessment")
        }
    }
}
