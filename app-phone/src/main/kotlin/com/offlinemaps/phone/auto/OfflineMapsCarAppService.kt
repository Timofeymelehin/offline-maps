package com.offlinemaps.phone.auto

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.Distance
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.OfflinePlaceIndexRepository
import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.CachedPlace
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SavedRoute
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CarAppDependencies {
    fun routeCache(): RouteCacheRepository
    fun placeIndex(): OfflinePlaceIndexRepository
    fun locationProvider(): LocationProvider
    fun offlineRouter(): OfflineRouter
}

/**
 * Android Auto navigation service powered by the shared offline Room cache and hybrid router.
 */
class OfflineMapsCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = CarNavigationScreen(carContext)
    }
}

class CarNavigationScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val deps: CarAppDependencies = EntryPointAccessors.fromApplication(
        carContext.applicationContext,
        CarAppDependencies::class.java
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeRoute: SavedRoute? = null
    private var slotPlaces: List<CachedPlace> = emptyList()

    init {
        lifecycle.addObserver(this)
        scope.launch {
            deps.routeCache().observeActiveRoute().collect { route ->
                activeRoute = route
                invalidate()
            }
        }
        scope.launch {
            val loaded = buildList {
                deps.placeIndex().getSlot(SavedPlaceSlot.HOME)?.let(::add)
                deps.placeIndex().getSlot(SavedPlaceSlot.WORK)?.let(::add)
                deps.placeIndex().getSlot(SavedPlaceSlot.PARKING)?.let(::add)
            }
            slotPlaces = loaded
            invalidate()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        scope.cancel()
        super.onDestroy(owner)
    }

    override fun onGetTemplate(): Template {
        val current = activeRoute
        if (current != null && current.route.steps.isNotEmpty()) {
            val firstStep = current.route.steps.first()
            val step = Step.Builder(firstStep.instruction)
                .setManeuver(Maneuver.Builder(Maneuver.TYPE_STRAIGHT).build())
                .build()
            val distMeters = firstStep.distanceMeters.coerceAtLeast(10.0)
            val routingInfo = RoutingInfo.Builder()
                .setCurrentStep(step, Distance.create(distMeters / 1000.0, Distance.UNIT_KILOMETERS))
                .build()
            val totalKm = (current.route.totalDistanceMeters / 1000.0).coerceAtLeast(0.1)
            val eta = TravelEstimate.Builder(
                Distance.create(totalKm, Distance.UNIT_KILOMETERS),
                ZonedDateTime.now().plusSeconds(current.route.estimatedDurationSeconds)
            ).build()

            return NavigationTemplate.Builder()
                .setNavigationInfo(routingInfo)
                .setDestinationTravelEstimate(eta)
                .setActionStrip(
                    androidx.car.app.model.ActionStrip.Builder()
                        .addAction(
                            Action.Builder()
                                .setTitle("Стоп")
                                .setOnClickListener {
                                    scope.launch { deps.routeCache().clearActiveRoute() }
                                }
                                .build()
                        )
                        .build()
                )
                .build()
        }

        val listBuilder = ItemList.Builder()
        if (slotPlaces.isEmpty()) {
            listBuilder.addItem(
                Row.Builder()
                    .setTitle("OfflineMaps Android Auto")
                    .addText("Постройте маршрут на телефоне или сохраните Дом/Работа/Парковка")
                    .build()
            )
        } else {
            for (place in slotPlaces) {
                listBuilder.addItem(
                    Row.Builder()
                        .setTitle(place.name)
                        .addText(place.categoryLabelRu)
                        .setOnClickListener {
                            scope.launch {
                                val origin = deps.locationProvider().getLastKnownLocation()?.point
                                    ?: return@launch
                                deps.offlineRouter().calculateRoute(origin, place.point, RoutingProfile.CAR)
                                    .onSuccess { route ->
                                        deps.routeCache().saveRoute(
                                            destinationName = place.name,
                                            origin = origin,
                                            destination = place.point,
                                            route = route,
                                            markActive = true
                                        )
                                    }
                            }
                        }
                        .build()
                )
            }
        }

        return ListTemplate.Builder()
            .setTitle("OfflineMaps")
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(listBuilder.build())
            .build()
    }
}
