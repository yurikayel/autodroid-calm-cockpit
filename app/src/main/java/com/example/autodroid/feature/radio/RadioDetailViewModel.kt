package com.example.autodroid.feature.radio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.core.media.PlaybackState
import com.example.autodroid.core.media.RadioPlayer
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.usecase.GetStationByIdUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RadioDetailUiState {
    data object Loading : RadioDetailUiState
    data object NotFound : RadioDetailUiState
    data class Error(val message: String) : RadioDetailUiState

    /** [playback] is [PlaybackState.Idle] unless this station is the one the player is on. */
    data class Success(
        val station: RadioStation,
        val playback: PlaybackState = PlaybackState.Idle
    ) : RadioDetailUiState
}

@HiltViewModel(assistedFactory = RadioDetailViewModel.Factory::class)
class RadioDetailViewModel @AssistedInject constructor(
    @Assisted private val stationId: String,
    private val getStationById: GetStationByIdUseCase,
    private val nowPlayingStore: NowPlayingStore,
    private val radioPlayer: RadioPlayer
) : ViewModel() {

    private val loadState = MutableStateFlow<RadioDetailUiState>(RadioDetailUiState.Loading)

    val uiState: StateFlow<RadioDetailUiState> = combine(
        loadState,
        nowPlayingStore.station,
        nowPlayingStore.playbackState
    ) { loaded, current, playback ->
        if (loaded is RadioDetailUiState.Success) {
            loaded.copy(playback = if (current.id == loaded.station.id) playback else PlaybackState.Idle)
        } else {
            loaded
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RadioDetailUiState.Loading)

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            loadState.value = RadioDetailUiState.Loading
            loadState.value = getStationById(stationId).fold(
                onSuccess = { station ->
                    if (station != null) {
                        RadioDetailUiState.Success(station)
                    } else {
                        RadioDetailUiState.NotFound
                    }
                },
                onFailure = { RadioDetailUiState.Error(it.toRadioUserMessage()) }
            )
        }
    }

    /** Starts this station, or toggles pause when it is already the active one. */
    fun onPlayPause() {
        val success = uiState.value as? RadioDetailUiState.Success ?: return
        val isActive = nowPlayingStore.station.value.id == success.station.id
        val state = nowPlayingStore.playbackState.value
        when {
            isActive && (state is PlaybackState.Playing || state is PlaybackState.Buffering) -> radioPlayer.pause()
            isActive && state is PlaybackState.Paused -> radioPlayer.resume()
            else -> radioPlayer.play(success.station)
        }
    }

    fun onNext() = radioPlayer.next()

    fun onPrevious() = radioPlayer.previous()

    @AssistedFactory
    interface Factory {
        fun create(stationId: String): RadioDetailViewModel
    }
}
