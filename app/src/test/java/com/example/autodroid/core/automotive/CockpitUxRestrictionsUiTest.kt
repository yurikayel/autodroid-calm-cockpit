package com.example.autodroid.core.automotive

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.example.autodroid.core.designsystem.AutoDroidTheme
import com.example.autodroid.core.designsystem.CarDimens
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.domain.usecase.LimitBrowsingWhileDrivingUseCase
import com.example.autodroid.feature.radio.RadioScreen
import com.example.autodroid.feature.radio.RadioUiState
import com.example.autodroid.feature.weather.ui.WeatherSheetHeader
import com.example.autodroid.feature.weather.ui.WeatherUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CockpitUxRestrictionsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val limitBrowsing = LimitBrowsingWhileDrivingUseCase()
    private val allStations = RadioStationCatalog.STATIONS

    private fun radioStateFor(
        isDriving: Boolean,
        restrictions: UxRestrictionsSnapshot
    ): RadioUiState.Success {
        val browsing = limitBrowsing(
            stations = allStations,
            isDriving = isDriving,
            maxCumulativeContentItems = restrictions.maxCumulativeContentItems
        )
        return RadioUiState.Success(
            stations = browsing.stations,
            hiddenCount = browsing.hiddenCount
        )
    }

    @Test
    fun radioScreen_parkedVsMoving_respectsMaxCumulativeContentItems() {
        var state by mutableStateOf(
            radioStateFor(
                isDriving = false,
                restrictions = UxRestrictionsSnapshot(
                    requiresDistractionOptimization = false,
                    maxCumulativeContentItems = 2
                )
            )
        )

        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(uiState = state, onRetry = {}, onStationClick = {})
            }
        }

        // Parked ignores maxCumulativeContentItems and shows the full station list.
        composeRule.onNodeWithText(allStations[0].name).assertIsDisplayed()
        composeRule.onNodeWithText(allStations[1].name).assertIsDisplayed()
        composeRule.onNodeWithText(allStations[2].name).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("More stations available when parked")
                .fetchSemanticsNodes().size
        )

        // Moving enforces platform maxCumulativeContentItems = 2.
        composeRule.runOnIdle {
            state = radioStateFor(
                isDriving = true,
                restrictions = UxRestrictionsSnapshot(
                    requiresDistractionOptimization = true,
                    maxCumulativeContentItems = 2
                )
            )
        }

        val expectedHidden = allStations.size - 2
        composeRule.onNodeWithText(allStations[0].name).assertIsDisplayed()
        composeRule.onNodeWithText(allStations[1].name).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText(allStations[2].name).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("More stations available when parked").assertIsDisplayed()
        composeRule.onNodeWithText("$expectedHidden hidden").assertIsDisplayed()

        // Returning to parked restores the full list and removes the restriction footer.
        composeRule.runOnIdle {
            state = radioStateFor(
                isDriving = false,
                restrictions = UxRestrictionsSnapshot(
                    requiresDistractionOptimization = false,
                    maxCumulativeContentItems = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
                )
            )
        }

        composeRule.onNodeWithText(allStations[2].name).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("More stations available when parked")
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun radioScreen_movingWithUnlimitedPlatformCap_fallsBackToDefaultCap() {
        val state = radioStateFor(
            isDriving = true,
            restrictions = UxRestrictionsSnapshot(
                requiresDistractionOptimization = true,
                maxCumulativeContentItems = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
            )
        )

        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(uiState = state, onRetry = {}, onStationClick = {})
            }
        }

        val defaultCap = LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING
        val expectedHidden = allStations.size - defaultCap
        composeRule.onNodeWithText("More stations available when parked").assertIsDisplayed()
        composeRule.onNodeWithText("$expectedHidden hidden").assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText(allStations[defaultCap].name).fetchSemanticsNodes().size
        )
    }

    @Test
    fun radioScreen_movingWithZeroContentItems_hidesAllStations() {
        val state = radioStateFor(
            isDriving = true,
            restrictions = UxRestrictionsSnapshot(
                requiresDistractionOptimization = true,
                maxCumulativeContentItems = 0
            )
        )

        composeRule.setContent {
            AutoDroidTheme {
                RadioScreen(uiState = state, onRetry = {}, onStationClick = {})
            }
        }

        assertEquals(0, composeRule.onAllNodesWithText(allStations[0].name).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("More stations available when parked").assertIsDisplayed()
        composeRule.onNodeWithText("${allStations.size} hidden").assertIsDisplayed()
    }

    @Test
    fun weatherSheetHeader_parkedVsNoKeyboard_togglesSearchInputAndNotice() {
        var uiState by mutableStateOf(WeatherUiState(isDriving = false, noKeyboard = false))

        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "",
                    inDetail = false,
                    canShare = false,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = uiState.isDriving,
                    onBack = {},
                    onShare = {},
                    searchQuery = uiState.query,
                    isSearching = uiState.isSearching,
                    searchEnabled = uiState.isSearchInputEnabled,
                    keyboardPaused = uiState.noKeyboard,
                    onQueryChange = {}
                )
            }
        }

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertDoesNotExist()

        // Platform activates NO_KEYBOARD while parked.
        composeRule.runOnIdle {
            uiState = uiState.copy(isDriving = false, noKeyboard = true)
        }
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsNotEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertIsDisplayed()

        // Driving without explicit NO_KEYBOARD still disables search via isDriving.
        composeRule.runOnIdle {
            uiState = uiState.copy(isDriving = true, noKeyboard = false)
        }
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsNotEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertDoesNotExist()

        // Moving with NO_KEYBOARD disables search and surfaces the notice.
        composeRule.runOnIdle {
            uiState = uiState.copy(isDriving = true, noKeyboard = true)
        }
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsNotEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertIsDisplayed()
    }

    @Test
    fun weatherSheetHeader_detailDriving_expandsBackButtonTouchTarget() {
        val uiState = WeatherUiState(isDriving = true, noKeyboard = true)

        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "Seattle",
                    inDetail = true,
                    canShare = false,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = uiState.isDriving,
                    onBack = {},
                    onShare = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Back")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(CarDimens.Compact.touchTarget)
    }
}
