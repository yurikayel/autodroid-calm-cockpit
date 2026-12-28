# 0006. Multi-module core boundaries and pure-JVM guarantees

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

After [ADR-0005](0005-ux-restrictions-and-wcag-contrast.md) introduced the
`UxRestrictionsSource` seam and WCAG 2.1 AA verification, driving-safety policy, core
domain contracts, and Compose design tokens still lived inside `:app`. That left three
architectural risks:

1. **Implicit boundaries.** Pure Kotlin safety and domain code compiled against the
   Android SDK, Hilt, and Robolectric, so accidental Android imports could slip in
   without a Gradle build failure.
2. **Slower feedback loops.** Verifying `DrivingSafetyPolicy` or domain use cases
   required evaluating the full `:app` Android module.
3. **Ambiguous design-system ownership.** Some files under
   `com.example.autodroid.core.designsystem` (`Brand`, `Color`, `Typography`, `Theme`,
   `CarDimens`, `AmbientBackground`, `AutoIcons`) are pure theme primitives, while others
   (`VoiceOrb`, `DesignPreviews`) directly reference `:app` voice and feature types.

## Decision

### 1. Module dependency graph

The build declares four Gradle modules in `settings.gradle.kts`:

```text
:app -> :core:domain -> :core:car
:app -> :core:designsystem
```

- `:app` depends on `:core:car`, `:core:domain`, and `:core:designsystem`
  (`implementation`).
- `:core:domain` exposes `:core:car` and `kotlinx-coroutines-core` via `api(...)` so
  downstream consumers share `UxRestrictionsSnapshot` and `StateFlow` contracts without
  redeclaring them.
- `:core:designsystem` is an Android library (`com.android.library`, `compileSdk 37`,
  `minSdk 29`, `jvmToolchain(21)`) containing `Brand`, `Color`, `Typography` (plus
  `outfit_*.ttf`), `CarDimens`, `Theme`, `AmbientBackground`, `AutoIcons`, and
  `ColorContrastTest`.

### 2. Pure-JVM guarantees for `:core:car` and `:core:domain`

- Both modules apply `kotlin("jvm")` with `jvmToolchain(21)` and have **0** Android,
  AndroidX, Hilt/Dagger, or Robolectric imports.
- `:core:car` holds `DrivingSafetyPolicy`, `UnknownSpeedPolicy`,
  `UxRestrictionsSnapshot`, `UxRestrictionsSource`, and
  `UnavailableUxRestrictionsSource`.
- `:core:domain` holds `RadioStation`, `VehicleState`, `Gear`, `RadioRepository`,
  `TelemetryRepository`, `GetRadioStationsUseCase`, `GetStationByIdUseCase`,
  `GetTelemetryUseCase`, and `LimitBrowsingWhileDrivingUseCase`. It depends only on
  `javax.inject:javax.inject:1` (JSR-330 `@Inject`) so `:app`'s Hilt graph continues to
  bind and inject use cases without pulling Hilt or Android into `:core:domain`.
- Unit tests in both modules run on the plain JVM (`:core:car:test`,
  `:core:domain:test`) using JUnit and `kotlinx-coroutines-test` with simple fake
  repositories rather than mocks.

### 3. Fail-closed `Float.isFinite()` speed guard

`DrivingSafetyPolicy.resolveIsDriving(speedKmh, restrictions, unknownIsDriving)` is the
single source of truth for driving-mode restriction checks:

- `restrictions?.requiresDistractionOptimization == true` forces driving mode even at
  `0 km/h`.
- Otherwise, `speedKmh > DRIVING_SPEED_THRESHOLD_KMH` (`5f`) is evaluated **only** when
  `speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f`.
- `null`, `Float.NaN`, `Float.POSITIVE_INFINITY`, `Float.NEGATIVE_INFINITY`, and
  negative values are treated as unknown and obey `unknownIsDriving`, selected via
  `UnknownSpeedPolicy.select(isAutomotiveDevice, usesCarTelemetry)` (`TREAT_AS_DRIVING`
  on automotive devices or real car telemetry; `TREAT_AS_PARKED` only for the simulated
  phone demo).

### 4. Why `VoiceOrb.kt` and `DesignPreviews.kt` stay in `:app`

Two files remain under `app/src/main/java/com/example/autodroid/core/designsystem/`:

- **`VoiceOrb.kt`** imports `com.example.autodroid.core.voice.VoiceState` (and
  `androidx.graphics.shapes`), tying it to the `:app` voice subsystem.
- **`DesignPreviews.kt`** renders `:app` feature screens and demo data (`DriveScreen`,
  `DrivingStatusPill`, `SpeedHeroTile`, `VoiceState`, `RadioStationCatalog`).

Moving either file into `:core:designsystem` would invert dependencies or force
duplicated state models. They stay in `:app` until voice state or feature UI moves into
dedicated modules.

### 5. Lint baseline hygiene

Extracting `CarDimens.kt` and `Theme.kt` to `:core:designsystem` left three stale
`ConfigurationScreenWidthHeight` entries in `app/lint-baseline.xml` pointing to removed
`:app` paths (`CarDimens.kt` lines 83 and 89; `Theme.kt` line 39). Those entries are
pruned (`51 -> 48`) so the baseline only reflects active `:app` findings.

## Consequences

- Gradle itself rejects any Android, Hilt, or Robolectric import added to `:core:car`
  or `:core:domain`.
- All four `:core:domain` use cases and `DrivingSafetyPolicy` run fast pure-JVM tests
  without booting Robolectric or an emulator.
- `:core:designsystem` owns theme tokens, fonts, and `ColorContrastTest` and is verified
  independently via `:core:designsystem:testDebugUnitTest` and
  `:core:designsystem:lintDebug`.
- `app/lint-baseline.xml` stays trimmed to live `:app` issues (`48`).
- Future feature-module extractions can depend on `:core:domain` and `:core:designsystem`
  without pulling in `:app`.
