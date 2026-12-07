package com.example.autodroid.feature.dashboard

import app.cash.turbine.test
import com.example.autodroid.core.automotive.DrivingStateManager
import com.example.autodroid.core.automotive.UnknownSpeedPolicy
import com.example.autodroid.core.automotive.SettingsManager
import com.example.autodroid.core.demo.DemoNavigationDestination
import com.example.autodroid.core.designsystem.Brand
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.core.media.RadioPlayer
import com.example.autodroid.core.navigation.NavCoordinate
import com.example.autodroid.core.navigation.NavigationManager
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.navigation.RouteResult
import com.example.autodroid.core.navigation.domain.repository.NavigationRepository
import com.example.autodroid.core.voice.VoiceAssistantManager
import com.example.autodroid.core.voice.VoiceError
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.usecase.GetTelemetryUseCase
import com.example.autodroid.feature.weather.domain.location.DeviceLocationProvider
import com.example.autodroid.testing.MainDispatcherRule
import com.example.autodroid.testing.TestTelemetryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

class DashboardViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val telemetry = TestTelemetryRepository()
    private val settingsManager = SettingsManager()
    private val needsPermission = MutableStateFlow(false)
    private val voiceError = MutableStateFlow<VoiceError?>(null)
    private val voiceAssistantManager: VoiceAssistantManager = mockk(relaxed = true) {
        every { needsPermission } returns this@DashboardViewModelTest.needsPermission
        every { error } returns voiceError
        every { voiceState } returns MutableStateFlow(VoiceState.IDLE)
        every { transcript } returns MutableStateFlow("")
    }
    private val nowPlayingStore = NowPlayingStore()
    private val radioPlayer: RadioPlayer = mockk(relaxed = true)
    private val navigationManager: NavigationManager = mockk(relaxed = true)
    private val navigationRepository: NavigationRepository = mockk()
    private val deviceLocationProvider: DeviceLocationProvider = mockk(relaxed = true)
    private var home: SavedPlace? = DemoHomeLocationSource.DEMO_HOME
    private val homeLocationSource = object : HomeLocationSource {
        override suspend fun home(): SavedPlace? = home
    }

    private fun TestScope.createViewModel() = DashboardViewModel(
        getTelemetryUseCase = GetTelemetryUseCase(telemetry),
        drivingStateManager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_PARKED),
        settingsManager = settingsManager,
        voiceAssistantManager = voiceAssistantManager,
        nowPlayingStore = nowPlayingStore,
        radioPlayer = radioPlayer,
        navigationManager = navigationManager,
        navigationRepository = navigationRepository,
        deviceLocationProvider = deviceLocationProvider,
        homeLocationSource = homeLocationSource
    )

    private val sampleRoute = Route(
        originName = "Current Location",
        destinationName = "Home",
        polyline = listOf(NavCoordinate(47.6, -122.3)),
        estimatedDuration = 14.minutes
    )

    // --- Telemetry ------------------------------------------------------------------------------

    @Test
    fun `exposes latest telemetry`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        telemetry.emit(VehicleState(speedKmh = 42f))

        assertEquals(42f, viewModel.vehicleState.value.speedKmh)
    }

    @Test
    fun `unknown telemetry stays null instead of zero`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.isDriving.collect {} } // as the screen does

        telemetry.emit(VehicleState.NO_DATA)

        val state = viewModel.vehicleState.value
        assertNull(state.speedKmh)
        assertNull(state.fuelLevelPercent)
        assertNull(state.gear)
        assertEquals(TelemetryFormat.NO_DATA, TelemetryFormat.speed(state.speedKmh))
        assertFalse(viewModel.isDriving.value)
    }

    @Test
    fun `is driving only above the speed threshold`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.isDriving.collect {} } // as the screen does

        telemetry.emit(VehicleState(speedKmh = DrivingStateManager.DRIVING_SPEED_THRESHOLD_KMH))
        assertFalse(viewModel.isDriving.value)

        telemetry.emit(VehicleState(speedKmh = 30f))
        assertTrue(viewModel.isDriving.value)
    }

    @Test
    fun `fuel command speaks the current fuel level`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        telemetry.emit(VehicleState(fuelLevelPercent = 75.6f))

        viewModel.handleCommand("How is the fuel?")

        verify { voiceAssistantManager.speak("Your fuel level is at 75 percent.") }
    }

    @Test
    fun `fuel command says no data instead of zero percent`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        telemetry.emit(VehicleState.NO_DATA)

        viewModel.handleCommand("How is the fuel?")

        verify { voiceAssistantManager.speak("Fuel level is not available right now.") }
        verify(exactly = 0) { voiceAssistantManager.speak("Your fuel level is at 0 percent.") }
    }

    // --- One-shot navigation events --------------------------------------------------------------

    @Test
    fun `weather command emits navigation event`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.navEvents.test {
            viewModel.handleCommand("what is the weather")
            assertEquals(DashboardNavEvent.Weather, awaitItem())
        }
    }

    @Test
    fun `navigation event is delivered once and not replayed to a new collector`() =
        runTest(mainDispatcherRule.dispatcher) {
            val viewModel = createViewModel()

            viewModel.navEvents.test {
                viewModel.handleCommand("what is the weather")
                assertEquals(DashboardNavEvent.Weather, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            // Recomposition / rotation re-subscribes: nothing must fire again.
            viewModel.navEvents.test {
                expectNoEvents()
            }
        }

    @Test
    fun `event sent while nobody collects is delivered on the next collection`() =
        runTest(mainDispatcherRule.dispatcher) {
            val viewModel = createViewModel()

            viewModel.handleCommand("what is the weather") // screen in background

            viewModel.navEvents.test {
                assertEquals(DashboardNavEvent.Weather, awaitItem())
                expectNoEvents()
            }
        }

    @Test
    fun `route weather starts navigation when route resolves`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { deviceLocationProvider.getLastKnownLocation() } returns null
        coEvery {
            navigationRepository.getRoute(
                originName = any(),
                originLon = DemoNavigationDestination.FALLBACK_ORIGIN_LON,
                originLat = DemoNavigationDestination.FALLBACK_ORIGIN_LAT,
                destName = DemoNavigationDestination.NAME,
                destLon = DemoNavigationDestination.LONGITUDE,
                destLat = DemoNavigationDestination.LATITUDE
            )
        } returns sampleRoute

        val viewModel = createViewModel()
        viewModel.navEvents.test {
            viewModel.handleCommand("weather on the way")
            testScheduler.advanceUntilIdle()
            assertEquals(DashboardNavEvent.WeatherRoute, awaitItem())
        }

        verify { navigationManager.startNavigation(sampleRoute) }
        verify { voiceAssistantManager.speak("Showing weather along your route.") }
    }

    @Test
    fun `route weather speaks failure when route is null`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { deviceLocationProvider.getLastKnownLocation() } returns null
        coEvery { navigationRepository.getRoute(any(), any(), any(), any(), any(), any()) } returns null

        val viewModel = createViewModel()
        viewModel.handleCommand("weather on the way")
        testScheduler.advanceUntilIdle()

        coVerify { navigationRepository.getRoute(any(), any(), any(), any(), any(), any()) }
        verify { voiceAssistantManager.speak("Could not calculate route.") }
    }

    // --- Navigate home ---------------------------------------------------------------------------

    @Test
    fun `navigate home routes to the home anchor and starts navigation`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { deviceLocationProvider.getLastKnownLocation() } returns null
        val home = DemoHomeLocationSource.DEMO_HOME
        coEvery {
            navigationRepository.fetchRoute(
                originName = any(),
                originLon = DemoNavigationDestination.FALLBACK_ORIGIN_LON,
                originLat = DemoNavigationDestination.FALLBACK_ORIGIN_LAT,
                destName = home.name,
                destLon = home.longitude,
                destLat = home.latitude
            )
        } returns RouteResult.Success(sampleRoute)

        val viewModel = createViewModel()
        viewModel.handleCommand("Navigate home")
        testScheduler.advanceUntilIdle()

        verify { navigationManager.startNavigation(sampleRoute) }
        verify { voiceAssistantManager.speak("Navigating home. About 14 minutes.") }
    }

    @Test
    fun `long press demo also goes through the real navigate home flow`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.triggerVoiceCommand(isLongPress = true)

        verify { voiceAssistantManager.simulateListen("Navigate home", any()) }
        verify(exactly = 0) { voiceAssistantManager.startListening(any()) }
    }

    @Test
    fun `navigate home explains no route and network failures`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { navigationRepository.fetchRoute(any(), any(), any(), any(), any(), any()) } returnsMany listOf(
            RouteResult.NoRoute,
            RouteResult.NetworkError(IOException("offline"))
        )
        val viewModel = createViewModel()

        viewModel.handleCommand("Navigate home")
        testScheduler.advanceUntilIdle()
        viewModel.handleCommand("Navigate home")
        testScheduler.advanceUntilIdle()

        verify { voiceAssistantManager.speak("I couldn't find a route home.") }
        verify { voiceAssistantManager.speak("I can't reach the route service. Check your connection.") }
        verify(exactly = 0) { navigationManager.startNavigation(any()) }
    }

    @Test
    fun `navigate home without a saved home does not route`() = runTest(mainDispatcherRule.dispatcher) {
        home = null
        val viewModel = createViewModel()

        viewModel.handleCommand("Navigate home")
        testScheduler.advanceUntilIdle()

        verify { voiceAssistantManager.speak("No home address is set.") }
        coVerify(exactly = 0) { navigationRepository.fetchRoute(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `stop navigation clears the active route`() = runTest(mainDispatcherRule.dispatcher) {
        createViewModel().stopNavigation()

        verify { navigationManager.stopNavigation() }
    }

    // --- RECORD_AUDIO -----------------------------------------------------------------------------

    private fun permissionMissingOnListen() {
        every { voiceAssistantManager.startListening(any()) } answers {
            needsPermission.value = true
            voiceError.value = VoiceError.PERMISSION_REQUIRED
        }
    }

    @Test
    fun `first tap without permission asks the system once`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()

        viewModel.permissionRequests.test {
            viewModel.triggerVoiceCommand(showMicRationale = false)
            assertEquals(DashboardPermissionRequest.RecordAudio, awaitItem())
            expectNoEvents()
        }
        assertNull(viewModel.micPrompt.value)
    }

    @Test
    fun `tap after a plain denial shows the rationale before asking again`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()

        viewModel.permissionRequests.test {
            viewModel.triggerVoiceCommand(showMicRationale = true)
            expectNoEvents()
            assertEquals(MicPermissionPrompt.RATIONALE, viewModel.micPrompt.value)

            viewModel.onMicRationaleAccepted()
            assertEquals(DashboardPermissionRequest.RecordAudio, awaitItem())
            assertNull(viewModel.micPrompt.value)
        }
    }

    @Test
    fun `grant clears the error and starts listening`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()
        viewModel.triggerVoiceCommand()

        viewModel.onMicPermissionResult(granted = true, showRationale = false)

        verify { voiceAssistantManager.onPermissionResult(true) }
        verify(exactly = 2) { voiceAssistantManager.startListening(any()) }
        assertNull(viewModel.micPrompt.value)
    }

    @Test
    fun `permanent denial links to app settings, also on later taps`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()

        viewModel.permissionRequests.test {
            viewModel.triggerVoiceCommand()
            awaitItem()
            viewModel.onMicPermissionResult(granted = false, showRationale = false)
            assertEquals(MicPermissionPrompt.OPEN_SETTINGS, viewModel.micPrompt.value)

            viewModel.onMicPromptDismissed()
            assertNull(viewModel.micPrompt.value)
            verify { voiceAssistantManager.clearError() }

            // The system would not show its dialog again, so don't fire another request.
            viewModel.triggerVoiceCommand(showMicRationale = false)
            expectNoEvents()
            assertEquals(MicPermissionPrompt.OPEN_SETTINGS, viewModel.micPrompt.value)
        }
        verify { voiceAssistantManager.onPermissionResult(false) }
    }

    @Test
    fun `denial that can still be explained shows no settings prompt`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()
        viewModel.triggerVoiceCommand()

        viewModel.onMicPermissionResult(granted = false, showRationale = true)

        assertNull(viewModel.micPrompt.value)
    }

    @Test
    fun `grant made in system settings is picked up on resume`() = runTest(mainDispatcherRule.dispatcher) {
        permissionMissingOnListen()
        val viewModel = createViewModel()
        viewModel.triggerVoiceCommand()
        viewModel.onMicPermissionResult(granted = false, showRationale = false)
        viewModel.onOpenAppSettings()

        viewModel.onMicPermissionChecked(granted = true)

        verify { voiceAssistantManager.onPermissionResult(true) }
        assertNull(viewModel.micPrompt.value)
    }

    @Test
    fun `resume check does nothing when no permission was missing`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.onMicPermissionChecked(granted = true)

        verify(exactly = 0) { voiceAssistantManager.onPermissionResult(any()) }
    }

    @Test
    fun `tap with permission never shows a prompt`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.permissionRequests.test {
            viewModel.triggerVoiceCommand(showMicRationale = true)
            expectNoEvents()
        }
        assertNull(viewModel.micPrompt.value)
        verify { voiceAssistantManager.startListening(any()) }
    }

    @Test
    fun `typed voice error is exposed and can be cleared`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        voiceError.value = VoiceError.NETWORK

        assertEquals(VoiceError.NETWORK, viewModel.voiceError.value)
        viewModel.clearVoiceError()
        verify { voiceAssistantManager.clearError() }
    }

    // --- Misc ------------------------------------------------------------------------------------

    @Test
    fun `unknown command asks the driver to repeat`() = runTest(mainDispatcherRule.dispatcher) {
        createViewModel().handleCommand("Sing a song")

        verify { voiceAssistantManager.speak("I didn't understand.") }
    }

    @Test
    fun `cycle brand rotates through all brands and wraps around`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.cycleBrand()
        assertEquals(Brand.SUMMIT, settingsManager.currentBrand.value)

        repeat(Brand.entries.size - 1) { viewModel.cycleBrand() }
        assertEquals(Brand.NORTHWIND, settingsManager.currentBrand.value)
    }

    @Test
    fun `radio card shows the store's station and next and previous go through the player`() =
        runTest(mainDispatcherRule.dispatcher) {
            val viewModel = createViewModel()
            // What MediaControllerRadioPlayer's init does at app start (see its own tests).
            nowPlayingStore.setStations(RadioStationCatalog.STATIONS)

            assertEquals(RadioStationCatalog.STATIONS.first(), viewModel.nowPlaying.value)

            viewModel.nextStation()
            viewModel.previousStation()

            verify(exactly = 1) { radioPlayer.next() }
            verify(exactly = 1) { radioPlayer.previous() }
        }
}
