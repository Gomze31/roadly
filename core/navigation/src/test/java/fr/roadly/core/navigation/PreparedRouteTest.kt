package fr.roadly.core.navigation

import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.navigation.testing.TestRoutes
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreparedRouteTest {
    @Test fun preparedDriveRespectsDestinationAndPreferences() = runBlocking {
        val route = TestRoutes.straight()
        val p = RoutePreferences()
        val store = PreparedRoute(RuntimeEnvironment.getApplication())
        val start = route.geometry[3]
        val end = route.geometry.last()
        check(store.store(route, p, null))
        check(store.find(start, end, p, null)!!.route.distanceMeters < route.distanceMeters)
        check(store.find(start, end, p.copy(avoidTolls = !p.avoidTolls), null) == null)
        check(store.find(start, route.geometry.first(), p, null) == null)
        val entrance = TestRoutes.north(end, 55.0)
        check(store.store(route, p, null, entrance))
        check(store.find(start, entrance, p, null) != null)
        check(store.find(start, end, p, null) == null)
        check(store.forget())
        check(store.find(start, end, p, null) == null)
    }
}
