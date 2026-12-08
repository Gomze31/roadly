package fr.roadly.feature.trips

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import fr.roadly.core.model.Place
import kotlinx.serialization.Serializable

@Serializable object TripsRoute
@Serializable data class ReplayRoute(val tripId: Long)

/** [onFollowTrack] : ouvre l'écran d'itinéraires vers la fin d'une trace GPX importée (les passages sont déjà préparés). */
fun NavGraphBuilder.tripsScreen(onBack: () -> Unit, onOpenTrip: (Long) -> Unit, onFollowTrack: (Place) -> Unit = {}) {
    composable<TripsRoute> { TripsScreen(onBack = onBack, onOpenTrip = onOpenTrip, onFollowTrack = onFollowTrack) }
}

fun NavGraphBuilder.replayScreen(isDark: Boolean, onBack: () -> Unit, onNavigateTo: (Place) -> Unit) {
    composable<ReplayRoute> { ReplayScreen(isDark = isDark, onBack = onBack, onNavigateTo = onNavigateTo) }
}

@Serializable object ProfileRoute

fun NavGraphBuilder.profileScreen(onBack: () -> Unit, onOpenTrips: () -> Unit, onOpenLogbook: () -> Unit = {}) {
    composable<ProfileRoute> { ProfileScreen(onBack = onBack, onOpenTrips = onOpenTrips, onOpenLogbook = onOpenLogbook) }
}
