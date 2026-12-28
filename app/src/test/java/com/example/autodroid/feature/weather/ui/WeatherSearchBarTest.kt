package com.example.autodroid.feature.weather.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.autodroid.core.designsystem.AutoDroidTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WeatherSearchBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun keyboardPaused_disablesFieldAndShowsNotice() {
        composeRule.setContent {
            AutoDroidTheme {
                CustomSearchBar(
                    query = "",
                    onQueryChange = {},
                    isSearching = false,
                    enabled = false,
                    keyboardPaused = true
                )
            }
        }

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsNotEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertIsDisplayed()
    }

    @Test
    fun parked_keepsSearchFieldEnabledAndHidesNotice() {
        composeRule.setContent {
            AutoDroidTheme {
                CustomSearchBar(
                    query = "",
                    onQueryChange = {},
                    isSearching = false,
                    enabled = true,
                    keyboardPaused = false
                )
            }
        }

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            .assertIsEnabled()
        composeRule.onNodeWithText("Keyboard paused while driving").assertDoesNotExist()
    }
}
