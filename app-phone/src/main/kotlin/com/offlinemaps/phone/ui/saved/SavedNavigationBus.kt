package com.offlinemaps.phone.ui.saved

import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.phone.places.MapPlace
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SavedNavigationEvent {
    data class ShowPlace(val place: MapPlace) : SavedNavigationEvent
    data class OpenCachedRoute(val savedRoute: SavedRoute) : SavedNavigationEvent
}

@Singleton
class SavedNavigationBus @Inject constructor() {
    private val _events = MutableSharedFlow<SavedNavigationEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<SavedNavigationEvent> = _events.asSharedFlow()

    fun showPlace(place: MapPlace) {
        _events.tryEmit(SavedNavigationEvent.ShowPlace(place))
    }

    fun openCachedRoute(route: SavedRoute) {
        _events.tryEmit(SavedNavigationEvent.OpenCachedRoute(route))
    }
}
