package com.example.autodroid.core.media

import com.example.autodroid.domain.model.RadioStation
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Why playback failed, kept free of player internals so UI can map it to a message. */
enum class PlaybackError { NETWORK, UNAVAILABLE }

sealed interface PlaybackState {
    data object Idle : PlaybackState
    data object Buffering : PlaybackState
    data object Playing : PlaybackState
    data object Paused : PlaybackState
    data class Error(val reason: PlaybackError) : PlaybackState
}

/**
 * Single source of truth for "what station is selected and what the player is doing".
 *
 * The station list is pushed in by whoever loads it ([setStations]); this store does not know
 * where stations come from. Real playback state is written by the player wrapper
 * ([updatePlaybackState] / [syncStation]); [next] and [previous] additionally emit a request on
 * [playRequests] so the player starts the newly selected station.
 */
@Singleton
class NowPlayingStore @Inject constructor() {
    private val _stations = MutableStateFlow<List<RadioStation>>(emptyList())
    val stations: StateFlow<List<RadioStation>> = _stations.asStateFlow()

    private val _station = MutableStateFlow(NO_STATION)
    val station: StateFlow<RadioStation> = _station.asStateFlow()

    private val _playbackState = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _playRequests = MutableSharedFlow<RadioStation>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /** Stations the user asked to play through [next]/[previous]; consumed by the player. */
    val playRequests: SharedFlow<RadioStation> = _playRequests.asSharedFlow()

    fun setStations(stations: List<RadioStation>) {
        _stations.value = stations
        val current = _station.value
        if (stations.none { it.id == current.id }) {
            _station.value = stations.firstOrNull() ?: NO_STATION
        }
    }

    fun select(station: RadioStation) {
        _station.value = station
    }

    /** Selects a known station. Returns false (and changes nothing) when [id] is not in the list. */
    fun selectById(id: String): Boolean {
        val match = _stations.value.firstOrNull { it.id == id } ?: return false
        _station.value = match
        return true
    }

    /** Mirrors a station change that originated in the player (system UI, notification). */
    fun syncStation(id: String): Boolean = selectById(id)

    fun updatePlaybackState(state: PlaybackState) {
        _playbackState.value = state
    }

    fun previous() = step(-1)

    fun next() = step(1)

    private fun step(delta: Int) {
        val list = _stations.value
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == _station.value.id }.coerceAtLeast(0)
        val target = list[(index + delta + list.size) % list.size]
        _station.value = target
        _playRequests.tryEmit(target)
    }

    companion object {
        /** Placeholder shown until a station list has been loaded. */
        val NO_STATION = RadioStation(id = "", name = "No station", frequency = "", genre = "", streamUrl = "")
    }
}
