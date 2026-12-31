package com.example.autodroid.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Verifies WCAG 2.1 AA contrast ratios across all Brand × light/dark Material 3 schemes:
 * - normal text / foreground pairs: >= 4.5:1
 * - non-text UI boundaries (outline): >= 3.0:1
 */
class ColorContrastTest {

    @Test
    fun allBrandSchemesMeetWcagAaContrast() {
        val failures = mutableListOf<String>()
        for (brand in Brand.entries) {
            for (darkTheme in listOf(false, true)) {
                val scheme = brandColorSchemes(brand, darkTheme)
                val label = "${brand.displayName} ${if (darkTheme) "dark" else "light"}"
                checkPairs(label, scheme, textPairs(scheme), MIN_NORMAL_TEXT_RATIO, failures)
                checkPairs(label, scheme, componentPairs(scheme), MIN_UI_COMPONENT_RATIO, failures)
            }
        }
        assertTrue(
            "WCAG AA contrast failures:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    private fun checkPairs(
        schemeLabel: String,
        scheme: ColorScheme,
        pairs: List<Triple<String, Color, Color>>,
        minRatio: Double,
        failures: MutableList<String>
    ) {
        for ((pairName, foreground, background) in pairs) {
            val ratio = WcagContrast.ratio(foreground, background)
            if (ratio < minRatio) {
                failures += "$schemeLabel [$pairName]: %.2f:1 < %.1f:1 (%s on %s)"
                    .format(ratio, minRatio, WcagContrast.toHex(foreground), WcagContrast.toHex(background))
            }
        }
    }

    private fun textPairs(s: ColorScheme): List<Triple<String, Color, Color>> = listOf(
        Triple("onPrimary/primary", s.onPrimary, s.primary),
        Triple("onPrimaryContainer/primaryContainer", s.onPrimaryContainer, s.primaryContainer),
        Triple("onSecondary/secondary", s.onSecondary, s.secondary),
        Triple("onSecondaryContainer/secondaryContainer", s.onSecondaryContainer, s.secondaryContainer),
        Triple("onTertiary/tertiary", s.onTertiary, s.tertiary),
        Triple("onTertiaryContainer/tertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer),
        Triple("onBackground/background", s.onBackground, s.background),
        Triple("onSurface/surface", s.onSurface, s.surface),
        Triple("onSurfaceVariant/surfaceVariant", s.onSurfaceVariant, s.surfaceVariant),
        Triple("onSurface/surfaceContainerHigh", s.onSurface, s.surfaceContainerHigh),
        Triple("onSurfaceVariant/surfaceContainerHigh", s.onSurfaceVariant, s.surfaceContainerHigh),
        Triple("onSurface/surfaceContainerHighest", s.onSurface, s.surfaceContainerHighest),
        Triple("onSurfaceVariant/surfaceContainerHighest", s.onSurfaceVariant, s.surfaceContainerHighest),
        Triple("primary/surface", s.primary, s.surface),
        Triple("secondary/surface", s.secondary, s.surface),
        Triple("tertiary/surface", s.tertiary, s.surface),
        Triple("error/surface", s.error, s.surface),
        Triple("primary/background", s.primary, s.background),
        Triple("secondary/background", s.secondary, s.background),
        Triple("onError/error", s.onError, s.error),
        Triple("onErrorContainer/errorContainer", s.onErrorContainer, s.errorContainer)
    )

    private fun componentPairs(s: ColorScheme): List<Triple<String, Color, Color>> = listOf(
        Triple("outline/surface", s.outline, s.surface),
        Triple("outline/background", s.outline, s.background),
        Triple("outline/surfaceContainerHigh", s.outline, s.surfaceContainerHigh),
        Triple("outline/surfaceContainerHighest", s.outline, s.surfaceContainerHighest)
    )

    private companion object {
        const val MIN_NORMAL_TEXT_RATIO = 4.5
        const val MIN_UI_COMPONENT_RATIO = 3.0
    }
}

internal object WcagContrast {
    fun ratio(a: Color, b: Color): Double {
        val lumA = relativeLuminance(a)
        val lumB = relativeLuminance(b)
        return (max(lumA, lumB) + 0.05) / (min(lumA, lumB) + 0.05)
    }

    fun relativeLuminance(color: Color): Double =
        0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)

    private fun linearize(channel: Float): Double {
        val v = channel.toDouble()
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun toHex(color: Color): String =
        "#%02X%02X%02X".format(
            (color.red * 255).toInt(),
            (color.green * 255).toInt(),
            (color.blue * 255).toInt()
        )
}
