package com.example.autodroid.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.feature.dashboard.DriveScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MultiBrandThemeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allSixBrandDayNightSchemes_renderDriveScreenWithDistinctColors() {
        var activeBrand by mutableStateOf(Brand.NORTHWIND)
        var activeDark by mutableStateOf(false)
        var capturedBrand: Brand? = null
        var capturedScheme: ColorScheme? = null

        composeRule.setContent {
            AutoDroidTheme(brand = activeBrand, darkTheme = activeDark, focusMode = false) {
                capturedBrand = LocalBrand.current
                capturedScheme = MaterialTheme.colorScheme
                DriveScreen(
                    vehicleState = VehicleState(
                        speedKmh = 0f,
                        fuelLevelPercent = 75f,
                        gear = Gear.Park
                    ),
                    isDriving = false,
                    voiceState = VoiceState.IDLE,
                    transcript = "",
                    nowPlaying = RadioStationCatalog.STATIONS.first(),
                    onVoiceCommand = {},
                    onVoiceCommandLong = {},
                    onPreviousStation = {},
                    onNextStation = {}
                )
            }
        }

        val schemeSignatures = mutableSetOf<Triple<Long, Long, Long>>()
        val lightPrimaries = mutableSetOf<Long>()
        val darkPrimaries = mutableSetOf<Long>()

        for (brand in Brand.entries) {
            var lightScheme: ColorScheme? = null
            var darkScheme: ColorScheme? = null

            for (dark in listOf(false, true)) {
                composeRule.runOnIdle {
                    activeBrand = brand
                    activeDark = dark
                }
                composeRule.waitForIdle()

                val expected = brandColorSchemes(brand, dark)
                val actual = requireNotNull(capturedScheme)
                assertEquals(brand, capturedBrand)
                assertEquals("$brand dark=$dark primary", expected.primary, actual.primary)
                assertEquals("$brand dark=$dark background", expected.background, actual.background)
                assertEquals("$brand dark=$dark surface", expected.surface, actual.surface)
                assertEquals("$brand dark=$dark secondary", expected.secondary, actual.secondary)

                composeRule.onNodeWithText("Parked").assertIsDisplayed()

                schemeSignatures += Triple(
                    actual.primary.value.toLong(),
                    actual.background.value.toLong(),
                    actual.secondary.value.toLong()
                )
                if (dark) {
                    darkScheme = actual
                    darkPrimaries += actual.primary.value.toLong()
                } else {
                    lightScheme = actual
                    lightPrimaries += actual.primary.value.toLong()
                }
            }

            assertNotEquals(
                "$brand light/dark backgrounds must differ",
                requireNotNull(lightScheme).background,
                requireNotNull(darkScheme).background
            )
            assertNotEquals(
                "$brand light/dark primaries must differ",
                lightScheme.primary,
                darkScheme.primary
            )
        }

        assertEquals("Expected 6 distinct brand × day/night schemes", 6, schemeSignatures.size)
        assertEquals("Expected 3 distinct light primaries", Brand.entries.size, lightPrimaries.size)
        assertEquals("Expected 3 distinct dark primaries", Brand.entries.size, darkPrimaries.size)
    }

    @Test
    fun compactWindow_providesCompactCarDimens() {
        var wide: Boolean? = null
        var dimens: CarDimensTokens? = null

        composeRule.setContent {
            AutoDroidTheme {
                wide = isWideLayout()
                dimens = LocalCarDimens.current
            }
        }

        composeRule.waitForIdle()
        assertFalse(requireNotNull(wide))
        assertEquals(CarDimens.Compact, dimens)
    }

    @Test
    @Config(qualifiers = "w1024dp-h600dp-mdpi")
    fun wideWindow_providesWideCarDimens() {
        var wide: Boolean? = null
        var dimens: CarDimensTokens? = null

        composeRule.setContent {
            AutoDroidTheme {
                wide = isWideLayout()
                dimens = LocalCarDimens.current
            }
        }

        composeRule.waitForIdle()
        assertTrue(requireNotNull(wide))
        assertEquals(CarDimens.Wide, dimens)
    }
}
