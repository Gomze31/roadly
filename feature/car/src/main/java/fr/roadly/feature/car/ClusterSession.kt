package fr.roadly.feature.car

import android.content.Intent
import android.content.res.Configuration
import androidx.car.app.*
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.*
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.model.LocationFix
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Surface secondaire facultative. Pas de pile de recherche, de HUD ni de seconde prise de contrôle du guidage. */
internal class ClusterSession(private val deps: CarDependencies) : Session() {
    private val night = MutableStateFlow(false)

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        night.value = carContext.isDarkMode
    }

    override fun onNewIntent(intent: Intent) {
        if (intent.action == CarContext.ACTION_NAVIGATE || intent.action == "android.intent.action.NAVIGATE") {
            intent.dataString?.let(deps.carScreen::fromCluster)
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        onNewIntent(intent)
        val renderer = CarMapRenderer(carContext, cluster = true, onClusterSurface = deps.carScreen::clusterChanged)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
        night.value = carContext.isDarkMode
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = renderer.release()
        })
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(deps.config.config, night) { c, dark ->
                        dark to CarStyles.forCar(if (dark) c.mapStyleDarkUrl else c.mapStyleLightUrl)
                    }.distinctUntilChanged().collect { (dark, url) ->
                        renderer.setNight(dark)
                        renderer.setStyle(url)
                    }
                }
                launch {
                    var route: String? = null
                    deps.navigation.state.collectLatest { state ->
                        if (state is NavigationState.Guiding && !state.gpsLost && !state.rerouting) {
                            if (route != state.route.id) {
                                renderer.setRoutes(listOf(state.route), state.route.id)
                                route = state.route.id
                            }
                            val p = state.progress
                            renderer.setTraversed(p.segmentIndex, p.snapped)
                            renderer.setUser(LocationFix(p.snapped, p.bearingDeg, null, 5f, deps.clock.nowMs()))
                            renderer.follow(p.snapped, p.bearingDeg?.toDouble(), FollowProfile.GUIDANCE,
                                CarCamera(CarCameraPolicy.cruiseZoom(state.speedKmh) - 0.6, 25.0, 0.65f))
                        } else {
                            route = null
                            renderer.clearRoutes()
                            renderer.setUser(null)
                            deps.location.lastKnown?.let { renderer.follow(it.point, null, FollowProfile.BROWSE) }
                            if (state !is NavigationState.Guiding) deps.location.fixes.collect {
                                renderer.follow(it.point, null, FollowProfile.BROWSE)
                            }
                        }
                    }
                }
            }
        }
        return object : Screen(carContext) {
            // Car App 1.7 impose une barre non vide. Icône inerte, aucun gestionnaire de commande.
            override fun onGetTemplate(): NavigationTemplate = NavigationTemplate.Builder()
                .setActionStrip(ActionStrip.Builder().addAction(Action.APP_ICON).build())
                .build()
        }
    }
}
