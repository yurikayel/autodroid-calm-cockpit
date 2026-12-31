package com.example.autodroid.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for `:core:designsystem` tokens beyond [ColorContrastTest]:
 * - Brand cycling, naming, ambient accent opacity, and night-mode negative polarity.
 * - Extended WCAG 2.1 AA contrast across Material 3 surfaceContainer tiers.
 * - AAOS touch-target, spacing, icon, radius, and breakpoint invariants in [CarDimens].
 * - [AutoDroidTypography] unit, line-height, monotonicity, and tabular-figure contracts.
 */
class DesignSystemTokenContractTest {

    @Test
    fun brandNextCyclesThroughAllBrandsWithoutRepeating() {
        val start = Brand.entries.first()
        val visited = mutableListOf(start)
        var current = start.next()
        while (current != start && visited.size <= Brand.entries.size) {
            visited += current
            current = current.next()
        }
        assertEquals(Brand.entries.toList(), visited)
        assertEquals(start, current)
    }

    @Test
    fun brandDisplayNamesAreNonBlankAndUnique() {
        val names = Brand.entries.map { it.displayName }
        assertTrue("Brand displayName must be non-blank", names.all { it.isNotBlank() })
        assertEquals("Brand displayName must be unique", names.size, names.toSet().size)
    }

    @Test
    fun ambientAccentIsOpaqueForAllBrandsAndThemes() {
        for (brand in Brand.entries) {
            for (darkTheme in listOf(false, true)) {
                val accent = brand.ambientAccent(darkTheme)
                assertEquals(
                    "${brand.displayName} dark=$darkTheme ambientAccent must be opaque",
                    1f,
                    accent.alpha
                )
            }
        }
    }

    @Test
    fun darkSchemesUseNegativePolarityAndDistinctPalettes() {
        for (brand in Brand.entries) {
            val light = brandColorSchemes(brand, darkTheme = false)
            val dark = brandColorSchemes(brand, darkTheme = true)
            val darkBgLum = WcagContrast.relativeLuminance(dark.background)
            val lightBgLum = WcagContrast.relativeLuminance(light.background)
            val darkFgLum = WcagContrast.relativeLuminance(dark.onBackground)
            val lightFgLum = WcagContrast.relativeLuminance(light.onBackground)

            assertNotEquals("${brand.displayName} background must differ by theme", light.background, dark.background)
            assertNotEquals("${brand.displayName} surface must differ by theme", light.surface, dark.surface)
            assertTrue("${brand.displayName} dark background too bright: $darkBgLum", darkBgLum < MAX_DARK_BG_LUMINANCE)
            assertTrue("${brand.displayName} light background too dark: $lightBgLum", lightBgLum > MIN_LIGHT_BG_LUMINANCE)
            assertTrue(
                "${brand.displayName} dark foreground must be brighter than light foreground",
                darkFgLum > lightFgLum
            )
        }
    }

    @Test
    fun allBrandSurfaceContainerTiersMeetWcagAaContrast() {
        val failures = mutableListOf<String>()
        forEachScheme { label, s ->
            val pairs = listOf(
                Triple("onSurface/surfaceContainerLowest", s.onSurface, s.surfaceContainerLowest),
                Triple("onSurface/surfaceContainerLow", s.onSurface, s.surfaceContainerLow),
                Triple("onSurface/surfaceContainer", s.onSurface, s.surfaceContainer),
                Triple("onSurfaceVariant/surfaceContainerLowest", s.onSurfaceVariant, s.surfaceContainerLowest),
                Triple("onSurfaceVariant/surfaceContainerLow", s.onSurfaceVariant, s.surfaceContainerLow),
                Triple("onSurfaceVariant/surfaceContainer", s.onSurfaceVariant, s.surfaceContainer),
                Triple("onSurfaceVariant/surface", s.onSurfaceVariant, s.surface),
                Triple("onSurfaceVariant/background", s.onSurfaceVariant, s.background),
                Triple("tertiary/background", s.tertiary, s.background),
                Triple("error/background", s.error, s.background),
                Triple("primary/surfaceContainerLowest", s.primary, s.surfaceContainerLowest),
                Triple("primary/surfaceContainerLow", s.primary, s.surfaceContainerLow),
                Triple("primary/surfaceContainer", s.primary, s.surfaceContainer),
                Triple("primary/surfaceContainerHigh", s.primary, s.surfaceContainerHigh),
                Triple("primary/surfaceContainerHighest", s.primary, s.surfaceContainerHighest),
                Triple("tertiary/surfaceContainer", s.tertiary, s.surfaceContainer),
                Triple("tertiary/surfaceContainerHigh", s.tertiary, s.surfaceContainerHigh),
                Triple("tertiary/surfaceContainerHighest", s.tertiary, s.surfaceContainerHighest),
                Triple("error/surfaceContainer", s.error, s.surfaceContainer),
                Triple("error/surfaceContainerHigh", s.error, s.surfaceContainerHigh),
                Triple("error/surfaceContainerHighest", s.error, s.surfaceContainerHighest)
            )
            collectFailures(label, pairs, MIN_TEXT_CONTRAST, failures)
        }
        assertTrue("Surface container WCAG AA failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun secondaryOnSurfaceContainersMeetsNonTextGraphicContrast() {
        // secondary is used for non-text graphics (VoiceOrb fill, DriveTiles speed arc) and button/badge
        // containers paired with onSecondary. Northwind light (#D22630) scores 4.00-4.43:1 on container
        // tiers, satisfying WCAG 2.1 SC 1.4.11 (>= 3.0:1) though below 4.5:1 for small body text.
        val failures = mutableListOf<String>()
        forEachScheme { label, s ->
            val pairs = listOf(
                Triple("secondary/surfaceContainer", s.secondary, s.surfaceContainer),
                Triple("secondary/surfaceContainerHigh", s.secondary, s.surfaceContainerHigh),
                Triple("secondary/surfaceContainerHighest", s.secondary, s.surfaceContainerHighest)
            )
            collectFailures(label, pairs, MIN_UI_COMPONENT_CONTRAST, failures)
        }
        assertTrue("Secondary non-text contrast failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun outlineOnAllSurfaceContainerTiersMeetsNonTextContrast() {
        val failures = mutableListOf<String>()
        forEachScheme { label, s ->
            val pairs = listOf(
                Triple("outline/surfaceContainerLowest", s.outline, s.surfaceContainerLowest),
                Triple("outline/surfaceContainerLow", s.outline, s.surfaceContainerLow),
                Triple("outline/surfaceContainer", s.outline, s.surfaceContainer)
            )
            collectFailures(label, pairs, MIN_UI_COMPONENT_CONTRAST, failures)
        }
        assertTrue("Outline non-text contrast failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun carDimensWideAndCompactMeetAaosTouchTargetMinimums() {
        assertTrue("Wide touchTarget must be >= 76dp", CarDimens.Wide.touchTarget >= 76.dp)
        assertTrue("Compact touchTarget must be >= 56dp", CarDimens.Compact.touchTarget >= 56.dp)
        assertTrue("Wide touchTarget must satisfy AAOS 48dp floor", CarDimens.Wide.touchTarget >= MIN_TOUCH_TARGET_DP)
        assertTrue("Compact touchTarget must satisfy AAOS 48dp floor", CarDimens.Compact.touchTarget >= MIN_TOUCH_TARGET_DP)
        assertTrue("Wide targetSpacing must be >= 23dp", CarDimens.Wide.targetSpacing >= 23.dp)
        assertTrue("Compact targetSpacing must be >= 12dp", CarDimens.Compact.targetSpacing >= 12.dp)
        assertTrue("Wide listRowHeight must fit touchTarget", CarDimens.Wide.listRowHeight >= CarDimens.Wide.touchTarget)
        assertTrue("Compact listRowHeight must fit touchTarget", CarDimens.Compact.listRowHeight >= CarDimens.Compact.touchTarget)
        assertTrue("Wide railWidth must fit touchTarget", CarDimens.Wide.railWidth >= CarDimens.Wide.touchTarget)
        assertTrue("Compact railWidth must fit touchTarget", CarDimens.Compact.railWidth >= CarDimens.Compact.touchTarget)
    }

    @Test
    fun carDimensIconsRadiiAndSpacingArePositiveAndOrdered() {
        for ((name, t) in listOf("Wide" to CarDimens.Wide, "Compact" to CarDimens.Compact)) {
            assertTrue("$name icon hierarchy violated", t.iconPrimary > t.iconSecondary && t.iconSecondary > t.iconTertiary)
            assertTrue("$name iconTertiary must be positive", t.iconTertiary > 0.dp)
            assertTrue("$name heroRadius must exceed tileRadius", t.heroRadius > t.tileRadius && t.tileRadius > 0.dp)
            assertTrue("$name contentPadding must be positive", t.contentPadding > 0.dp)
            assertTrue("$name bentoGap must be positive", t.bentoGap > 0.dp)
            assertTrue("$name avatarSize must be positive", t.avatarSize > 0.dp)
            assertTrue("$name energyRingSize must exceed avatarSize", t.energyRingSize > t.avatarSize)
        }
        assertTrue(CarDimens.Wide.touchTarget > CarDimens.Compact.touchTarget)
        assertTrue(CarDimens.Wide.targetSpacing > CarDimens.Compact.targetSpacing)
        assertTrue(CarDimens.Wide.contentPadding >= CarDimens.Compact.contentPadding)
        assertTrue(CarDimens.Wide.bentoGap >= CarDimens.Compact.bentoGap)
    }

    @Test
    fun carDimensForWidthSelectsExpectedBreakpointTokens() {
        assertEquals(CarDimens.Compact, CarDimens.forWidth(0))
        assertEquals(CarDimens.Compact, CarDimens.forWidth(320))
        assertEquals(CarDimens.Compact, CarDimens.forWidth(WideLayoutBreakpointDp - 1))
        assertEquals(CarDimens.Wide, CarDimens.forWidth(WideLayoutBreakpointDp))
        assertEquals(CarDimens.Wide, CarDimens.forWidth(1024))
        assertEquals(CarDimens.Wide, CarDimens.forWidth(1920))

        assertEquals(CarDimens.Wide.touchTarget, CarDimens.TouchTarget)
        assertEquals(CarDimens.Wide.targetSpacing, CarDimens.TargetSpacing)
        assertEquals(CarDimens.Wide.iconPrimary, CarDimens.IconPrimary)
        assertEquals(CarDimens.Wide.iconSecondary, CarDimens.IconSecondary)
        assertEquals(CarDimens.Wide.iconTertiary, CarDimens.IconTertiary)
        assertEquals(CarDimens.Wide.tileRadius, CarDimens.TileRadius)
        assertEquals(CarDimens.Wide.heroRadius, CarDimens.HeroRadius)
        assertEquals(CarDimens.Wide.listRowHeight, CarDimens.ListRowHeight)
        assertEquals(CarDimens.Wide.railWidth, CarDimens.RailWidth)
        assertEquals(CarDimens.Wide.contentPadding, CarDimens.ContentPadding)
        assertEquals(CarDimens.Wide.bentoGap, CarDimens.BentoGap)
    }

    @Test
    fun typographyStylesHavePositiveSpSizesAndAdequateLineHeights() {
        for ((name, style) in namedTypographyStyles()) {
            assertTrue("$name fontSize must be in sp", style.fontSize.isSp)
            assertTrue("$name lineHeight must be in sp", style.lineHeight.isSp)
            assertTrue("$name fontSize must be positive", style.fontSize.value > 0f)
            assertTrue(
                "$name lineHeight (${style.lineHeight}) must be >= fontSize (${style.fontSize})",
                style.lineHeight.value >= style.fontSize.value
            )
        }
    }

    @Test
    fun typographyScaleIsStrictlyMonotonicAcrossMatchingTiers() {
        // Material 3 orders roles (display > headline > title > body > label) within each matching size
        // tier (Large, Medium, Small); cross-tier overlaps such as titleLarge (32sp) > headlineSmall (28sp)
        // are intentional in both M3 and AutoDroid's glanceable cockpit scale.
        val t = AutoDroidTypography
        val tiers = listOf(
            "Large" to listOf(t.displayLarge, t.headlineLarge, t.titleLarge, t.bodyLarge, t.labelLarge),
            "Medium" to listOf(t.displayMedium, t.headlineMedium, t.titleMedium, t.bodyMedium, t.labelMedium),
            "Small" to listOf(t.displaySmall, t.headlineSmall, t.titleSmall, t.bodySmall, t.labelSmall)
        )
        for ((tierName, styles) in tiers) {
            assertStrictlyDecreasing("$tierName fontSize", styles.map { it.fontSize.value })
            assertStrictlyDecreasing("$tierName lineHeight", styles.map { it.lineHeight.value })
        }
    }

    @Test
    fun typographyScaleIsStrictlyMonotonicWithinEachRole() {
        val t = AutoDroidTypography
        val roles = listOf(
            "display" to listOf(t.displayLarge, t.displayMedium, t.displaySmall),
            "headline" to listOf(t.headlineLarge, t.headlineMedium, t.headlineSmall),
            "title" to listOf(t.titleLarge, t.titleMedium, t.titleSmall),
            "body" to listOf(t.bodyLarge, t.bodyMedium, t.bodySmall),
            "label" to listOf(t.labelLarge, t.labelMedium, t.labelSmall)
        )
        for ((roleName, styles) in roles) {
            assertStrictlyDecreasing("$roleName fontSize", styles.map { it.fontSize.value })
            assertStrictlyDecreasing("$roleName lineHeight", styles.map { it.lineHeight.value })
        }
    }

    @Test
    fun displayNumeralsUseTabularFiguresAndOutfitFontFamily() {
        val t = AutoDroidTypography
        for ((name, style) in listOf(
            "displayLarge" to t.displayLarge,
            "displayMedium" to t.displayMedium,
            "displaySmall" to t.displaySmall
        )) {
            assertEquals("$name must use tabular figures (tnum)", "tnum", style.fontFeatureSettings)
        }
        for ((name, style) in namedTypographyStyles()) {
            assertEquals("$name must use OutfitFontFamily", OutfitFontFamily, style.fontFamily)
        }
    }

    private fun forEachScheme(block: (String, ColorScheme) -> Unit) {
        for (brand in Brand.entries) {
            for (darkTheme in listOf(false, true)) {
                val label = "${brand.displayName} ${if (darkTheme) "dark" else "light"}"
                block(label, brandColorSchemes(brand, darkTheme))
            }
        }
    }

    private fun collectFailures(
        schemeLabel: String,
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

    private fun assertStrictlyDecreasing(label: String, values: List<Float>) {
        values.zipWithNext().forEachIndexed { idx, (higher, lower) ->
            assertTrue("$label step $idx violated: expected $higher > $lower", higher > lower)
        }
    }

    private fun namedTypographyStyles(): List<Pair<String, TextStyle>> = with(AutoDroidTypography) {
        listOf(
            "displayLarge" to displayLarge,
            "displayMedium" to displayMedium,
            "displaySmall" to displaySmall,
            "headlineLarge" to headlineLarge,
            "headlineMedium" to headlineMedium,
            "headlineSmall" to headlineSmall,
            "titleLarge" to titleLarge,
            "titleMedium" to titleMedium,
            "titleSmall" to titleSmall,
            "bodyLarge" to bodyLarge,
            "bodyMedium" to bodyMedium,
            "bodySmall" to bodySmall,
            "labelLarge" to labelLarge,
            "labelMedium" to labelMedium,
            "labelSmall" to labelSmall
        )
    }

    private companion object {
        const val MIN_TEXT_CONTRAST = 4.5
        const val MIN_UI_COMPONENT_CONTRAST = 3.0
        const val MAX_DARK_BG_LUMINANCE = 0.05
        const val MIN_LIGHT_BG_LUMINANCE = 0.85
        val MIN_TOUCH_TARGET_DP = 48.dp
    }
}
