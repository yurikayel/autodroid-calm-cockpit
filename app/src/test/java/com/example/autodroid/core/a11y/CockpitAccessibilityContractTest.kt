package com.example.autodroid.core.a11y

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.autodroid.core.designsystem.AutoDroidTheme
import com.example.autodroid.core.designsystem.Brand
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.feature.dashboard.DriveScreen
import com.example.autodroid.feature.radio.RadioScreen
import com.example.autodroid.feature.radio.RadioUiState
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RankedActivity
import com.example.autodroid.feature.weather.domain.model.ReasonKey
import com.example.autodroid.feature.weather.domain.model.RecommendedActivity
import com.example.autodroid.feature.weather.domain.model.TopPick
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import com.example.autodroid.feature.weather.ui.DetailContent
import com.example.autodroid.feature.weather.ui.HomeContent
import com.example.autodroid.feature.weather.ui.SearchUiState
import com.example.autodroid.feature.weather.ui.WeatherDestination
import com.example.autodroid.feature.weather.ui.WeatherSheetHeader
import com.example.autodroid.feature.weather.ui.WeatherUiState
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Deterministic Robolectric + Compose UI contract test for AAOS accessibility
 * and touch-target minimums across DriveScreen, RadioScreen, and Weather sheet surfaces.
 *
 * Every interactive node (`hasClickAction()`) must:
 * 1. Expose a non-blank semantic label (`contentDescription` or `text`) on itself
 *    or its merged descendants.
 * 2. Meet minimum AAOS touch-target bounds (`>= 48.dp` width and height).
 */
@RunWith(RobolectricTestRunner::class)
class CockpitAccessibilityContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val minTouchTarget: Dp = 48.dp

    private data class TouchMeasurement(
        val label: String,
        val widthDp: Float,
        val heightDp: Float,
        val touchWidthDp: Float,
        val touchHeightDp: Float
    )

    private fun extractSemanticLabel(node: SemanticsNode): String? {
        val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        descriptions.firstOrNull { it.isNotBlank() }?.let { return it }

        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        texts.firstOrNull { it.text.isNotBlank() }?.let { return it.text }

        return null
    }

    private fun measureNode(node: SemanticsNode, density: Density): TouchMeasurement {
        val bounds = node.boundsInRoot
        val touchBounds = node.touchBoundsInRoot
        val isClippedOffScreen = bounds.isEmpty && node.size.width > 0 && node.size.height > 0
        val measuredWidthPx = if (isClippedOffScreen) node.size.width.toFloat() else bounds.width
        val measuredHeightPx = if (isClippedOffScreen) node.size.height.toFloat() else bounds.height
        val touchWidthPx = if (isClippedOffScreen) node.size.width.toFloat() else touchBounds.width
        val touchHeightPx = if (isClippedOffScreen) node.size.height.toFloat() else touchBounds.height
        val label = extractSemanticLabel(node).orEmpty()
        return with(density) {
            TouchMeasurement(
                label = label,
                widthDp = measuredWidthPx.toDp().value,
                heightDp = measuredHeightPx.toDp().value,
                touchWidthDp = touchWidthPx.toDp().value,
                touchHeightDp = touchHeightPx.toDp().value
            )
        }
    }

    private fun isAncestor(potentialAncestor: SemanticsNode, node: SemanticsNode): Boolean {
        var current = node.parent
        while (current != null) {
            if (current.id == potentialAncestor.id) return true
            current = current.parent
        }
        return false
    }

    private fun checkOverlap(
        surfaceName: String,
        clickableNodes: List<SemanticsNode>,
        density: Density,
        violations: MutableList<String>
    ) {
        for (i in clickableNodes.indices) {
            val nodeA = clickableNodes[i]
            if (nodeA.boundsInRoot.isEmpty) continue
            val a = nodeA.touchBoundsInRoot
            for (j in i + 1 until clickableNodes.size) {
                val nodeB = clickableNodes[j]
                if (nodeB.boundsInRoot.isEmpty) continue
                if (isAncestor(nodeA, nodeB) || isAncestor(nodeB, nodeA)) continue
                val b = nodeB.touchBoundsInRoot
                val overlapW = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapH = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                if (overlapW > EPSILON_PX && overlapH > EPSILON_PX) {
                    val labelA = extractSemanticLabel(nodeA).orEmpty()
                    val labelB = extractSemanticLabel(nodeB).orEmpty()
                    val wDp = with(density) { overlapW.toDp().value }
                    val hDp = with(density) { overlapH.toDp().value }
                    violations += "$surfaceName: overlapping touch targets " +
                        "('$labelA' vs '$labelB', overlap=${"%.1f".format(wDp)}x${"%.1f".format(hDp)}dp)"
                }
            }
        }
    }

    private fun assertInteractiveContract(surfaceName: String) {
        composeRule.waitForIdle()
        val clickableNodes = composeRule
            .onAllNodes(hasClickAction(), useUnmergedTree = false)
            .fetchSemanticsNodes()

        assertTrue(
            "$surfaceName must expose at least one interactive control",
            clickableNodes.isNotEmpty()
        )

        val density = composeRule.density
        val violations = mutableListOf<String>()
        var minWidth = Float.MAX_VALUE
        var minHeight = Float.MAX_VALUE
        var minTouchWidth = Float.MAX_VALUE
        var minTouchHeight = Float.MAX_VALUE

        clickableNodes.forEachIndexed { index, node ->
            val measurement = measureNode(node, density)
            if (measurement.label.isBlank()) {
                val tag = node.config.getOrNull(SemanticsProperties.TestTag) ?: "node#$index"
                violations += "$surfaceName [$tag]: missing contentDescription/text"
            }
            minWidth = minOf(minWidth, measurement.widthDp)
            minHeight = minOf(minHeight, measurement.heightDp)
            minTouchWidth = minOf(minTouchWidth, measurement.touchWidthDp)
            minTouchHeight = minOf(minTouchHeight, measurement.touchHeightDp)

            if (measurement.touchWidthDp + EPSILON_DP < minTouchTarget.value ||
                measurement.touchHeightDp + EPSILON_DP < minTouchTarget.value
            ) {
                violations += "$surfaceName ['${measurement.label}']: " +
                    "touch=${"%.1f".format(measurement.touchWidthDp)}x${"%.1f".format(measurement.touchHeightDp)}dp " +
                    "(layout=${"%.1f".format(measurement.widthDp)}x${"%.1f".format(measurement.heightDp)}dp) " +
                    "< ${minTouchTarget.value}dp"
            }
        }
        checkOverlap(surfaceName, clickableNodes, density, violations)

        println(
            "A11Y_AUDIT $surfaceName: count=${clickableNodes.size} " +
                "minLayout=${"%.1f".format(minWidth)}x${"%.1f".format(minHeight)}dp " +
                "minTouch=${"%.1f".format(minTouchWidth)}x${"%.1f".format(minTouchHeight)}dp"
        )

        assertTrue(
            "AAOS a11y/touch-target violations:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    private fun sampleRoute() = Route(
        originName = "Current Location",
        destinationName = "Home",
        polyline = emptyList(),
        estimatedDuration = 12.minutes
    )

    private fun sampleLocation(id: Long = 1L, name: String = "Seattle") = Location(
        id = id,
        name = name,
        latitude = 47.6062,
        longitude = -122.3321,
        country = "United States",
        admin1 = "Washington",
        countryCode = "US"
    )

    private fun sampleTopPick(location: Location = sampleLocation()) = TopPick(
        location = location,
        topActivity = RankedActivity(
            activity = RecommendedActivity.OUTDOOR_SIGHTSEEING,
            score = 88,
            reasonKey = ReasonKey.OUTDOOR_MILD,
            reasonArgs = listOf(21)
        ),
        weatherCode = 2,
        maxTemp = 21.0
    )

    private fun sampleForecast(location: Location = sampleLocation()): WeatherForecast {
        val days = (0 until 7).map { offset ->
            DailyForecast(
                date = "2026-05-0${offset + 1}",
                weatherCode = if (offset % 2 == 0) 0 else 61,
                maxTemp = 20.0 + offset,
                minTemp = 11.0 + offset,
                precipitationSum = offset.toDouble(),
                snowfallSum = 0.0,
                maxWindSpeed = 12.0
            )
        }
        return WeatherForecast(location = location, dailyForecasts = days)
    }

    @Test
    fun driveScreen_parked_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme(brand = Brand.NORTHWIND, darkTheme = true, focusMode = false) {
                DriveScreen(
                    vehicleState = VehicleState(speedKmh = 0f, fuelLevelPercent = 80f, gear = Gear.Park),
                    isDriving = false,
                    voiceState = VoiceState.IDLE,
                    transcript = "",
                    nowPlaying = RadioStationCatalog.STATIONS.first(),
                    onVoiceCommand = {},
                    onVoiceCommandLong = {},
                    onPreviousStation = {},
                    onNextStation = {},
                    activeRoute = sampleRoute(),
                    onStopNavigation = {}
                )
            }
        }
        assertInteractiveContract("DriveScreen[compact,parked]")
    }

    @Test
    fun driveScreen_driving_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme(brand = Brand.NORTHWIND, darkTheme = true, focusMode = true) {
                DriveScreen(
                    vehicleState = VehicleState(speedKmh = 72f, fuelLevelPercent = 65f, gear = Gear.Drive(3)),
                    isDriving = true,
                    voiceState = VoiceState.LISTENING,
                    transcript = "Navigate home",
                    nowPlaying = RadioStationCatalog.STATIONS.first(),
                    onVoiceCommand = {},
                    onVoiceCommandLong = {},
                    onPreviousStation = {},
                    onNextStation = {},
                    activeRoute = sampleRoute(),
                    onStopNavigation = {}
                )
            }
        }
        assertInteractiveContract("DriveScreen[compact,driving]")
    }

    @Test
    @Config(qualifiers = "w1024dp-h600dp-mdpi")
    fun driveScreen_wideDriving_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme(brand = Brand.NORTHWIND, darkTheme = true, focusMode = true) {
                DriveScreen(
                    vehicleState = VehicleState(speedKmh = 88f, fuelLevelPercent = 50f, gear = Gear.Drive(4)),
                    isDriving = true,
                    voiceState = VoiceState.IDLE,
                    transcript = "",
                    nowPlaying = RadioStationCatalog.STATIONS.first(),
                    onVoiceCommand = {},
                    onVoiceCommandLong = {},
                    onPreviousStation = {},
                    onNextStation = {},
                    activeRoute = sampleRoute(),
                    onStopNavigation = {}
                )
            }
        }
        assertInteractiveContract("DriveScreen[wide,driving]")
    }

    @Test
    fun radioScreen_parked_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(
                    uiState = RadioUiState.Success(RadioStationCatalog.STATIONS.take(4), hiddenCount = 0),
                    onRetry = {},
                    onStationClick = {}
                )
            }
        }
        assertInteractiveContract("RadioScreen[compact,parked]")
    }

    @Test
    fun radioScreen_drivingRestricted_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(
                    uiState = RadioUiState.Success(RadioStationCatalog.STATIONS.take(2), hiddenCount = 6),
                    onRetry = {},
                    onStationClick = {}
                )
            }
        }
        assertInteractiveContract("RadioScreen[compact,driving]")
    }

    @Test
    fun radioScreen_error_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(
                    uiState = RadioUiState.Error("Offline"),
                    onRetry = {},
                    onStationClick = {}
                )
            }
        }
        assertInteractiveContract("RadioScreen[compact,error]")
    }

    @Test
    @Config(qualifiers = "w1024dp-h600dp-mdpi")
    fun radioScreen_wideDriving_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(
                    uiState = RadioUiState.Success(RadioStationCatalog.STATIONS.take(2), hiddenCount = 6),
                    onRetry = {},
                    onStationClick = {}
                )
            }
        }
        assertInteractiveContract("RadioScreen[wide,driving]")
    }

    @Test
    fun weatherSheetHeader_homeParkedWithQuery_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "",
                    inDetail = false,
                    canShare = false,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = false,
                    onBack = {},
                    onShare = {},
                    searchQuery = "Seattle",
                    isSearching = false,
                    searchEnabled = true,
                    keyboardPaused = false,
                    onQueryChange = {}
                )
            }
        }
        assertInteractiveContract("WeatherSheetHeader[home,parked]")
    }

    @Test
    fun weatherSheetHeader_detailParkedWithActions_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "Seattle",
                    inDetail = true,
                    canShare = true,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = false,
                    onBack = {},
                    onShare = {},
                    wikipediaUrl = "https://en.wikipedia.org/wiki/Seattle",
                    onOpenWikipedia = {}
                )
            }
        }
        assertInteractiveContract("WeatherSheetHeader[detail,parked]")
    }

    @Test
    fun weatherSheetHeader_detailDriving_meetsContract() {
        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "Seattle",
                    inDetail = true,
                    canShare = false,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = true,
                    onBack = {},
                    onShare = {}
                )
            }
        }
        assertInteractiveContract("WeatherSheetHeader[detail,driving]")
    }

    @Test
    fun weatherSheetHome_parkedFeed_meetsContract() {
        val seattle = sampleLocation(1L, "Seattle")
        val portland = sampleLocation(2L, "Portland")
        composeRule.setContent {
            AutoDroidTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    HomeContent(
                        uiState = WeatherUiState(
                            deviceLocation = seattle,
                            topPicks = listOf(sampleTopPick(seattle)),
                            recentHistory = listOf(portland),
                            isDriving = false
                        ),
                        onLocationSelected = {},
                        onRefresh = {},
                        onCurrentLocationClick = {}
                    )
                }
            }
        }
        assertInteractiveContract("WeatherSheet.Home[parked,feed]")
    }

    @Test
    fun weatherSheetHome_parkedSearchResults_meetsContract() {
        val seattle = sampleLocation(1L, "Seattle")
        composeRule.setContent {
            AutoDroidTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    HomeContent(
                        uiState = WeatherUiState(
                            query = "Sea",
                            search = SearchUiState.Results(listOf(seattle)),
                            isDriving = false
                        ),
                        onLocationSelected = {},
                        onRefresh = {},
                        onCurrentLocationClick = {}
                    )
                }
            }
        }
        assertInteractiveContract("WeatherSheet.Home[parked,search]")
    }

    @Test
    fun weatherSheetHome_drivingFeed_meetsContract() {
        val seattle = sampleLocation(1L, "Seattle")
        composeRule.setContent {
            AutoDroidTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    HomeContent(
                        uiState = WeatherUiState(
                            deviceLocation = seattle,
                            topPicks = listOf(sampleTopPick(seattle)),
                            isDriving = true
                        ),
                        onLocationSelected = {},
                        onRefresh = {},
                        onCurrentLocationClick = {}
                    )
                }
            }
        }
        assertInteractiveContract("WeatherSheet.Home[driving,feed]")
    }

    @Test
    fun weatherSheetDetail_compactParked_meetsContract() {
        renderWeatherDetail(isDriving = false, label = "WeatherSheet.Detail[compact,parked]")
    }

    @Test
    fun weatherSheetDetail_compactDriving_meetsContract() {
        renderWeatherDetail(isDriving = true, label = "WeatherSheet.Detail[compact,driving]")
    }

    @Test
    @Config(qualifiers = "w1024dp-h600dp-mdpi")
    fun weatherSheetDetail_wideParked_meetsContract() {
        renderWeatherDetail(isDriving = false, label = "WeatherSheet.Detail[wide,parked]")
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-mdpi")
    fun weatherSheetDetail_phoneParked_meetsContract() {
        renderWeatherDetail(isDriving = false, label = "WeatherSheet.Detail[phone,parked]")
    }

    private fun renderWeatherDetail(isDriving: Boolean, label: String) {
        val seattle = sampleLocation(1L, "Seattle")
        val forecast = sampleForecast(seattle)
        composeRule.setContent {
            AutoDroidTheme {
                DetailContent(
                    uiState = WeatherUiState(
                        destination = WeatherDestination.Detail(seattle),
                        forecast = forecast,
                        rankedActivities = listOf(
                            RankedActivity(
                                activity = RecommendedActivity.OUTDOOR_SIGHTSEEING,
                                score = 90,
                                reasonKey = ReasonKey.OUTDOOR_MILD,
                                reasonArgs = listOf(21)
                            )
                        ),
                        isDriving = isDriving
                    ),
                    onDaySelected = {},
                    header = {
                        WeatherSheetHeader(
                            title = seattle.name,
                            inDetail = true,
                            canShare = !isDriving,
                            shareInProgress = false,
                            sheetFullyExpanded = false,
                            overlayOnHero = true,
                            isDriving = isDriving,
                            onBack = {},
                            onShare = {},
                            wikipediaUrl = if (isDriving) null else "https://en.wikipedia.org/wiki/Seattle",
                            onOpenWikipedia = {},
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(540.dp)
                )
            }
        }
        assertInteractiveContract(label)
    }

    private companion object {
        const val EPSILON_DP = 0.5f
        const val EPSILON_PX = 1f
    }
}
