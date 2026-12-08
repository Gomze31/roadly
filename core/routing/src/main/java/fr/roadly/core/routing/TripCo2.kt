package fr.roadly.core.routing

import fr.roadly.core.model.FuelType
import fr.roadly.core.model.Route
import fr.roadly.core.model.VehicleProfile
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Facteurs d'émission des carburants, en kg de CO₂ équivalent par litre, phases amont et fonctionnement réunies
 * (« du puits à la roue »).
 *
 * Source : arrêté du 10 avril 2012 pris pour l'application de l'article L. 1431-3 du code des transports (information sur la
 * quantité de CO₂ émise à l'occasion d'une prestation de transport), annexe I : gazole routier 3,07 kg CO₂e/l, essence
 * (SP95, SP98, SP95-E10) 2,71 kg CO₂e/l.
 *
 * Aucun facteur n'est retenu ici pour le superéthanol E85, le GPL ni l'électricité : rien n'est affiché pour ces énergies.
 */
object Co2Factors {
    const val DIESEL_KG_PER_LITRE = 3.07
    const val PETROL_KG_PER_LITRE = 2.71

    /** Null = aucun facteur retenu pour cette énergie (rien à afficher). */
    fun kgPerLitre(fuel: FuelType): Double? = when (fuel) {
        FuelType.DIESEL -> DIESEL_KG_PER_LITRE
        FuelType.SP95, FuelType.SP98, FuelType.E10 -> PETROL_KG_PER_LITRE
        FuelType.E85, FuelType.LPG, FuelType.ELECTRIC -> null
    }
}

/** CO₂ d'un trajet, déduit des litres estimés (consommation saisie × distance pondérée par la vitesse, voir [FuelSpeedModel]). */
object TripCo2 {
    /** Litres estimés pour [route] ; null si la consommation n'est pas renseignée ou si le véhicule est électrique. */
    fun litres(route: Route, profile: VehicleProfile?): Double? {
        if (profile == null || profile.fuel == FuelType.ELECTRIC) return null
        if (!profile.consumptionPer100.isFinite() || profile.consumptionPer100 <= 0.0) return null
        val km = FuelSpeedModel.equivalentMeters(route, profile.fuel) / 1000.0
        if (!km.isFinite() || km <= 0.0) return null
        return km * profile.consumptionPer100 / 100.0
    }

    /** Kg de CO₂e pour [litres] de [fuel] ; null sans facteur ou sans litres. */
    fun kg(litres: Double?, fuel: FuelType): Double? {
        if (litres == null || !litres.isFinite() || litres <= 0.0) return null
        return Co2Factors.kgPerLitre(fuel)?.let { it * litres }
    }

    fun kg(route: Route, profile: VehicleProfile?): Double? = profile?.let { kg(litres(route, it), it.fuel) }

    /** « ≈ 850 g CO₂ » sous 1 kg, « ≈ 12,4 kg CO₂ » au-delà (une décimale, virgule française). */
    fun format(kg: Double): String {
        val grams = (kg * 1000.0).roundToInt()
        return if (grams < 1000) "≈ $grams g CO₂" else "≈ " + String.format(Locale.FRANCE, "%.1f", kg) + " kg CO₂"
    }
}
