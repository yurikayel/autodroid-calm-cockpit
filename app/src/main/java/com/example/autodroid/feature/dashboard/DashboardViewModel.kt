package com.example.autodroid.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.autodroid.core.automotive.DrivingStateManager
import com.example.autodroid.core.automotive.SettingsManager
import com.example.autodroid.core.demo.DemoNavigationDestination
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.core.media.RadioPlayer
import com.example.autodroid.core.navigation.NavigationManager
import com.example.autodroid.core.navigation.NextManeuver
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.navigation.RouteResult
import com.example.autodroid.core.navigation.domain.repository.NavigationRepository
import com.example.autodroid.core.voice.VoiceAction
import com.example.autodroid.core.voice.VoiceAssistantManager
import com.example.autodroid.core.voice.VoiceCommandParser
import com.example.autodroid.core.voice.VoiceError
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.usecase.GetTelemetryUseCase
import com.example.autodroid.feature.weather.domain.location.DeviceLocationProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    getTelemetryUseCase: GetTelemetryUseCase,
    drivingStateManager: DrivingStateManager,
    private val settingsManager: SettingsManager,
    private val voiceAssistantManager: VoiceAssistantManager,
    nowPlayingStore: NowPlayingStore,
    // Injecting the player creates it at app start, so the radio card shows the initial station and
    // previous/next work before the Radio screen was ever opened (#13).
    private val radioPlayer: RadioPlayer,
    private val navigationManager: NavigationManager,
    private val navigationRepository: NavigationRepository,
    private val deviceLocationProvider: DeviceLocationProvider,
    private val homeLocationSource: HomeLocationSource
) : ViewModel() {

    val vehicleState: StateFlow<VehicleState> = getTelemetryUseCase()
    val isDriving: StateFlow<Boolean> = drivingStateManager.isDriving
    val voiceState: StateFlow<VoiceState> = voiceAssistantManager.voiceState
    val voiceTranscript: StateFlow<String> = voiceAssistantManager.transcript
    val voiceError: StateFlow<VoiceError?> = voiceAssistantManager.error
    val nowPlaying: StateFlow<RadioStation> = nowPlayingStore.station
    val activeRoute: StateFlow<Route?> = navigationManager.activeRoute
    val nextManeuver: StateFlow<NextManeuver?> = navigationManager.nextManeuver

    // Channels, not Shared/StateFlow: each event is delivered exactly once and is not replayed
    // when the screen recomposes, rotates, or re-subscribes. Buffered so a send never suspends.
    private val _navEvents = Channel<DashboardNavEvent>(Channel.BUFFERED)
    val navEvents: Flow<DashboardNavEvent> = _navEvents.receiveAsFlow()

    private val _permissionRequests = Channel<DashboardPermissionRequest>(Channel.BUFFERED)
    val permissionRequests: Flow<DashboardPermissionRequest> = _permissionRequests.receiveAsFlow()

    private val _micPrompt = MutableStateFlow<MicPermissionPrompt?>(null)
    val micPrompt: StateFlow<MicPermissionPrompt?> = _micPrompt.asStateFlow()

    /** Set after a denial where the system said it will not ask again. In-memory: re-learned after restart. */
    private var micPermanentlyDenied = false
    private var routeJob: Job? = null

    fun cycleBrand() {
        settingsManager.cycleBrand()
    }

    fun previousStation() = radioPlayer.previous()

    fun nextStation() = radioPlayer.next()

    /**
     * Orb tap (listen) or long press (demo "navigate home"). [showMicRationale] is the Activity's
     * shouldShowRequestPermissionRationale(RECORD_AUDIO) at tap time.
     */
    fun triggerVoiceCommand(isLongPress: Boolean = false, showMicRationale: Boolean = false) {
        if (isLongPress) {
            voiceAssistantManager.simulateListen("Navigate home", ::handleCommand)
            return
        }
        voiceAssistantManager.startListening(::handleCommand)
        if (voiceAssistantManager.needsPermission.value) onMicPermissionRequired(showMicRationale)
    }

    // --- RECORD_AUDIO ---------------------------------------------------------------------------

    private fun onMicPermissionRequired(showRationale: Boolean) {
        when {
            showRationale -> _micPrompt.value = MicPermissionPrompt.RATIONALE
            micPermanentlyDenied -> _micPrompt.value = MicPermissionPrompt.OPEN_SETTINGS
            else -> requestMicPermission()
        }
    }

    /** Driver accepted the rationale dialog. */
    fun onMicRationaleAccepted() {
        _micPrompt.value = null
        requestMicPermission()
    }

    /** Driver closed the rationale or settings dialog without acting. */
    fun onMicPromptDismissed() {
        _micPrompt.value = null
        voiceAssistantManager.clearError()
    }

    /** Driver chose "Open settings"; the UI launches the app details screen. */
    fun onOpenAppSettings() {
        _micPrompt.value = null
    }

    /**
     * Result of the system dialog. [showRationale] is shouldShowRequestPermissionRationale after it:
     * false after a denial means "don't ask again" (or the dialog was suppressed).
     */
    fun onMicPermissionResult(granted: Boolean, showRationale: Boolean) {
        voiceAssistantManager.onPermissionResult(granted)
        if (granted) {
            micPermanentlyDenied = false
            _micPrompt.value = null
            voiceAssistantManager.startListening(::handleCommand) // finish what the tap started
            return
        }
        if (!showRationale) {
            micPermanentlyDenied = true
            _micPrompt.value = MicPermissionPrompt.OPEN_SETTINGS
        }
    }

    /** Called when the screen resumes; picks up a grant made in system settings. */
    fun onMicPermissionChecked(granted: Boolean) {
        if (granted && voiceAssistantManager.needsPermission.value) {
            micPermanentlyDenied = false
            _micPrompt.value = null
            voiceAssistantManager.onPermissionResult(true)
        }
    }

    fun clearVoiceError() = voiceAssistantManager.clearError()

    private fun requestMicPermission() {
        _permissionRequests.trySend(DashboardPermissionRequest.RecordAudio)
    }

    // --- Commands -------------------------------------------------------------------------------

    fun handleCommand(command: String) {
        val action = VoiceCommandParser.parse(command)
        val reply = when (action) {
            VoiceAction.FUEL -> fuelReply(vehicleState.value.fuelLevelPercent)
            VoiceAction.NAVIGATE_HOME -> {
                navigateHome()
                null // spoken inside the coroutine
            }
            is VoiceAction.NAVIGATE -> "Navigating to ${action.destination} is not available yet."
            VoiceAction.WEATHER_ALONG_ROUTE -> {
                startRouteWeather()
                null // TTS handled inside the coroutine to avoid double-speak
            }
            is VoiceAction.WEATHER -> {
                _navEvents.trySend(DashboardNavEvent.Weather)
                if (action.city.isNotEmpty()) "Checking the weather in ${action.city}." else "Opening weather."
            }
            VoiceAction.UNKNOWN -> "I didn't understand."
        }
        reply?.let { voiceAssistantManager.speak(it) }
    }

    fun stopNavigation() {
        routeJob?.cancel()
        navigationManager.stopNavigation()
    }

    private fun fuelReply(percent: Float?): String =
        if (percent == null) {
            "Fuel level is not available right now."
        } else {
            "Your fuel level is at ${percent.toInt()} percent."
        }

    private fun navigateHome() {
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            try {
                val home = homeLocationSource.home()
                if (home == null) {
                    voiceAssistantManager.speak("No home address is set.")
                    return@launch
                }
                voiceAssistantManager.speak("Finding a route home...")
                val (originLat, originLon) = currentOrigin()
                val result = navigationRepository.fetchRoute(
                    originName = CURRENT_LOCATION,
                    originLon = originLon,
                    originLat = originLat,
                    destName = home.name,
                    destLon = home.longitude,
                    destLat = home.latitude
                )
                voiceAssistantManager.speak(
                    when (result) {
                        is RouteResult.Success -> {
                            navigationManager.startNavigation(result.route)
                            val minutes = result.route.estimatedDuration.inWholeMinutes.coerceAtLeast(1)
                            "Navigating home. About $minutes minutes."
                        }
                        RouteResult.NoRoute -> "I couldn't find a route home."
                        is RouteResult.NetworkError -> "I can't reach the route service. Check your connection."
                        is RouteResult.ServerError,
                        is RouteResult.ParseError,
                        is RouteResult.Unknown -> "Route calculation failed."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                voiceAssistantManager.speak("Route calculation failed.")
            }
        }
    }

    private suspend fun currentOrigin(): Pair<Double, Double> {
        val location = deviceLocationProvider.getLastKnownLocation()
        return (location?.latitude ?: DemoNavigationDestination.FALLBACK_ORIGIN_LAT) to
            (location?.longitude ?: DemoNavigationDestination.FALLBACK_ORIGIN_LON)
    }

    private fun startRouteWeather() {
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            try {
                voiceAssistantManager.speak("Calculating route...")
                val (originLat, originLon) = currentOrigin()
                val route = navigationRepository.getRoute(
                    originName = CURRENT_LOCATION,
                    originLon = originLon,
                    originLat = originLat,
                    destName = DemoNavigationDestination.NAME,
                    destLon = DemoNavigationDestination.LONGITUDE,
                    destLat = DemoNavigationDestination.LATITUDE
                )
                if (route != null) {
                    navigationManager.startNavigation(route)
                    _navEvents.trySend(DashboardNavEvent.WeatherRoute)
                    voiceAssistantManager.speak("Showing weather along your route.")
                } else {
                    voiceAssistantManager.speak("Could not calculate route.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                voiceAssistantManager.speak("Route calculation failed.")
            }
        }
    }

    private companion object {
        const val CURRENT_LOCATION = "Current Location"
    }
}
