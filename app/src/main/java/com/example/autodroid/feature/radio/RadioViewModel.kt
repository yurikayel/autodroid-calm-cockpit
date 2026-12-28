package com.example.autodroid.feature.radio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.autodroid.core.automotive.DrivingStateManager
import com.example.autodroid.core.demo.DemoScenario
import com.example.autodroid.core.demo.DemoScenarioSource
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.usecase.GetRadioStationsUseCase
import com.example.autodroid.domain.usecase.LimitBrowsingWhileDrivingUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RadioUiState {
    data object Loading : RadioUiState
    data object Empty : RadioUiState
    data class Error(val message: String) : RadioUiState
    data class Success(val stations: List<RadioStation>, val hiddenCount: Int = 0) : RadioUiState
}

@HiltViewModel
class RadioViewModel @Inject constructor(
    private val getRadioStations: GetRadioStationsUseCase,
    private val limitBrowsingWhileDriving: LimitBrowsingWhileDrivingUseCase,
    private val demoScenarioSource: DemoScenarioSource,
    private val nowPlayingStore: NowPlayingStore,
    drivingStateManager: DrivingStateManager
) : ViewModel() {

    private val loadResult = MutableStateFlow<Result<List<RadioStation>>?>(null)
    private var loadJob: Job? = null

    val uiState: StateFlow<RadioUiState> =
        combine(
            loadResult,
            drivingStateManager.isDriving,
            drivingStateManager.uxRestrictions
        ) { result, isDriving, restrictions ->
            when {
                result == null -> RadioUiState.Loading
                result.isFailure -> RadioUiState.Error(
                    result.exceptionOrNull().let { it?.toRadioUserMessage() ?: UNKNOWN_ERROR }
                )
                else -> {
                    val stations = result.getOrThrow()
                    if (stations.isEmpty()) {
                        RadioUiState.Empty
                    } else {
                        val browsing = limitBrowsingWhileDriving(
                            stations = stations,
                            isDriving = isDriving,
                            maxCumulativeContentItems = restrictions.maxCumulativeContentItems
                        )
                        RadioUiState.Success(browsing.stations, browsing.hiddenCount)
                    }
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadioUiState.Loading)

    /** True only in builds that ship the demo scenario selector (debug). */
    val demoControlsAvailable: Boolean = demoScenarioSource.isAvailable
    val demoScenario: StateFlow<DemoScenario> = demoScenarioSource.scenario

    init {
        loadStations()
    }

    fun loadStations() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loadResult.value = null
            val result = getRadioStations()
            result.onSuccess { nowPlayingStore.setStations(it) }
            loadResult.value = result
        }
    }

    fun selectDemoScenario(scenario: DemoScenario) {
        if (!demoControlsAvailable) return
        demoScenarioSource.select(scenario)
        loadStations()
    }

    private companion object {
        const val UNKNOWN_ERROR = "Something went wrong loading radio stations. Please try again."
    }
}
