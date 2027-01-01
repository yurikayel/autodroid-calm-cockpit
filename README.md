# AutoDroid

[![CI](https://github.com/yurikayel/autodroid-calm-cockpit/actions/workflows/ci.yml/badge.svg)](https://github.com/yurikayel/autodroid-calm-cockpit/actions/workflows/ci.yml)
[![Release](https://img.shields.io/badge/release-v1.3.1-blue.svg)](https://github.com/yurikayel/autodroid-calm-cockpit/releases/tag/v1.3.1)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

An Android Automotive OS (AAOS) app (**v1.3.1**): a multi-brand **Calm Cockpit** with vehicle telemetry, a voice companion, Media3 internet radio, route-aware weather, and UI that respects driving restrictions.

It runs on a standard emulator. Vehicle telemetry is simulated behind a repository interface in debug builds so the platform source (`CarPropertyManager`, default in release) can be swapped in without touching the UI or the domain rules. Driving UX restrictions read from `CarUxRestrictionsManager` when available, with a fail-closed speed fallback. Radio streams, geocoding, routing and forecasts use real network services.

**Stack:** Kotlin 2.2 · Jetpack Compose + Material 3 Expressive · Hilt · Room (versioned migrations, exported schemas) · WorkManager · DataStore · Retrofit / OkHttp / kotlinx.serialization · Media3 (`MediaSessionService`) · MapLibre · Coil · R8 release builds · GitHub Actions CI (unit tests, lint, debug assemble, unsigned release R8 check, `~/.m2` cache).

## UI principles (Design for Driving + Material 3 Expressive)

| Rule | How AutoDroid applies it |
| --- | --- |
| Glanceable in ~2 s | Large speed numerals (Outfit + tabular figures), short labels, bento tiles |
| Touch targets ≥ 76 dp (car) / ≥ 56 dp (phone) | `LocalCarDimens`; station rows 96 dp wide / 72 dp compact |
| Spacing ≥ 23 dp (car) / 12 dp (phone) | `targetSpacing` from compact or wide tokens |
| Night = negative polarity & WCAG 2.1 AA | Every brand has full light **and** dark schemes verified by `ColorContrastTest` (`≥ 4.5:1` text, `≥ 3.0:1` UI boundaries); Harbor no longer light-only |
| Focus while moving | Secondary tiles collapse, motion switches to `MotionScheme.standard()`, ambient glow freezes, VoiceOrb pulse stops, search disables typing on `noKeyboard`, radio list caps via `maxCumulativeContentItems` with a dimmed “more when parked” footer |
| Motion as feedback | `MaterialExpressiveTheme` + `MotionScheme.expressive()` when parked; shape-morphing `VoiceOrb` |
| Adaptive shell | `NavigationSuiteScaffold` (rail on wide / landscape, bar on phone); radio uses `ListDetailPaneScaffold` on wide screens |

Brand themes are fictional: **Northwind**, **Summit**, **Harbor**. Theme switching lives on the nav suite, not in the driver’s primary glance zone.

## What it shows

| Area | What to look at |
| --- | --- |
| Multi-brand theming | Three complete Material 3 color roles (containers, outline, surface tiers) × day/night; WCAG 2.1 AA enforced across all 6 schemes by `ColorContrastTest` |
| Drive screen | Canvas speed arc, energy ring, now-playing with 76 dp controls, driving status pill |
| UX restrictions | `DrivingStateManager` backed by `CarUxRestrictionsManager` (via `UxRestrictionsSource` seam) + `LimitBrowsingWhileDrivingUseCase`; surfaces `noKeyboard` (disables weather search input), blocks driving-time search/share/map-tap actions in `WeatherViewModel`, and applies `maxCumulativeContentItems` to both Radio and Weather home lists |
| Backup & network security | `allowBackup="true"` with allowlist-only `backup_rules.xml` and `data_extraction_rules.xml` (only UI theme DataStore; excludes `weather_database` and future prefs/tokens), plus global `network_security_config.xml` (`cleartextTrafficPermitted="false"`), enforced by `ManifestSecurityContractTest` |
| List / detail | Loading (`LoadingIndicator`), empty, error + Retry, detail ViewModel with assisted injection |
| Navigation | Type-safe routes; suite scaffold + list-detail on large width |
| Voice | Morphing orb by `VoiceState`; transcript capsule; SpeechRecognizer / TTS with simulation fallback |
| Weather | Open-Meteo + MapLibre (migrated from WeatherRecommender); reached via voice, not a permanent nav tab |
| Demo control | Debug-only bottom sheet (Normal / Empty / Error) |

## Architecture

Multi-module Gradle build isolating pure-JVM safety/domain logic and the Compose design system from `:app`:

```mermaid
flowchart LR
  App[":app\n(Android / Compose / Hilt / Room)"] --> Domain[":core:domain\n(pure JVM · models, repos, use cases)"]
  Domain --> Car[":core:car\n(pure JVM · DrivingSafetyPolicy, UxRestrictionsSource)"]
  App --> DS[":core:designsystem\n(Android library · Brand, Color, Typography, Theme, AutoIcons)"]
```

- **`:core:car`** (pure JVM, `0` Android/Hilt/Robolectric imports): `DrivingSafetyPolicy` (fail-closed `Float.isFinite()` speed guard: `null`, `NaN`, `±Inf`, and negative speeds are treated as unknown and obey `UnknownSpeedPolicy`) and `UxRestrictionsSource`.
- **`:core:domain`** (pure JVM, `0` Android/Hilt/Robolectric imports; uses JSR-330 `javax.inject.Inject` only): `RadioStation`, `VehicleState`, `RadioRepository`, `TelemetryRepository`, `GetRadioStationsUseCase`, `GetStationByIdUseCase`, `GetTelemetryUseCase`, `LimitBrowsingWhileDrivingUseCase`, and `VoiceCommandParser` / `VoiceAction` (package `com.example.autodroid.core.voice`, using `java.text.Normalizer` only).
- **`:core:designsystem`** (Android library, Compose + Material 3 Expressive): `Brand`, light/dark color schemes (`Northwind`, `Summit`, `Harbor`), `Outfit` typography & font resources, `CarDimens`, `AutoDroidTheme`, `AmbientBackground`, `AutoIcons`, `ColorContrastTest` (WCAG 2.1 AA across all 6 schemes), and `DesignSystemTokenContractTest` (14 contract tests covering night-mode polarity, `surfaceContainer*` contrast, `CarDimens` AAOS touch targets, and `AutoDroidTypography` scale/line-height monotonicity).
- **`:app`** (Android / Compose / Hilt):

```
core/        automotive, designsystem (app-coupled VoiceOrb / DesignPreviews), voice, navigation (OSRM), network, media (Media3), demo, common
data/        telemetry (simulated / CarPropertyManager) and radio station repositories
di/          Hilt modules, application CoroutineScope
feature/     dashboard (Drive), radio, weather (own data/domain/ui layers: Room, WorkManager sync, Open-Meteo, Nominatim, Wikipedia)
```

```mermaid
flowchart LR
  Telemetry[TelemetryRepository] --> Driving[DrivingStateManager]
  Telemetry --> DashVM[DashboardViewModel]
  Driving --> DashVM
  NowPlaying[NowPlayingStore] --> DashVM
  Radio[RadioRepository] --> GetStations[GetRadioStationsUseCase]
  GetStations --> RadioVM[RadioViewModel]
  Driving --> RadioVM
  Limit[LimitBrowsingWhileDrivingUseCase] --> RadioVM
  Radio --> GetById[GetStationByIdUseCase]
  GetById --> DetailVM[RadioDetailViewModel]
  DetailVM --> NowPlaying
```

### Simulated vs. real

| Component | Status | Notes |
| --- | --- | --- |
| `CarUxRestrictionsManager` (`DrivingStateManager`) | **Real** (with fallback) | Reads `isRequiresDistractionOptimization`, `UX_RESTRICTIONS_NO_KEYBOARD`, and `maxCumulativeContentItems` through `UxRestrictionsSource` / `CarUxRestrictionsBridge` ([ADR-0005](docs/adr/0005-ux-restrictions-and-wcag-contrast.md)). When `android.car` is unavailable, disconnected, or returns `null`/unrestricted, falls back to the 5 km/h speed threshold and fail-closed `DrivingSafetyPolicy` (`Float.isFinite()` and `>= 0f` guard; `null`/`NaN`/`±Inf`/negative obey `UnknownSpeedPolicy`, `TREAT_AS_DRIVING` on automotive/real telemetry). |
| Radio list cap while moving | **Real** (`maxCumulativeContentItems`) | Uses platform `maxCumulativeContentItems` under `LIMIT_CONTENT`, falling back to `4` (`MAX_ITEMS_WHILE_DRIVING`) when unavailable or unlimited. |
| Vehicle telemetry (`TelemetryRepository`) | **Simulated** (debug) / **Real** (release) | `FakeTelemetryRepository` by default in debug; `CarTelemetryRepository` (`CarPropertyManager` / VHAL) by default in release (`-Pautodroid.carTelemetry=true\|false`). |
| Radio station catalog & demo states | **Curated HTTPS + Media3** | Real HTTPS streams played through Media3 `MediaSessionService` (`DemoScenarioStore` adds Empty / Error states in debug). Swap in a broadcast/directory API with the same `Result` contract. |

## Decisions and trade-offs

- **UX restrictions seam & contrast gate.** See [ADR-0005](docs/adr/0005-ux-restrictions-and-wcag-contrast.md): pure-JVM `UxRestrictionsSource` seam, single 5 s `WhileSubscribed` stop timeout across upstream/downstream flows, fail-closed `UnknownSpeedPolicy`, and automated WCAG 2.1 AA verification across all 6 schemes.
- **Multi-module core (`:core:car`, `:core:domain`, `:core:designsystem`).** See [ADR-0006](docs/adr/0006-multimodule-core-boundaries.md): driving-safety policy and core domain contracts live in pure-JVM modules (zero Android/Hilt/Robolectric imports), and design tokens/theme/icons + WCAG 2.1 AA contrast tests live in `:core:designsystem` (`VoiceOrb.kt` and `DesignPreviews.kt` stay in `:app`). Next step: screenshot tests (Roborazzi) and feature modules.
- **On-call & trade-off walkthrough.** See [docs/ONCALL_AND_DESIGN_DECISIONS.md](docs/ONCALL_AND_DESIGN_DECISIONS.md) for code-grounded design rationale (fail-closed `Float.isFinite()`, pure-JVM bridges, `LocalWindowInfo`, network/backup security, Room `v1→v9`, Media3 `MediaLibraryService`, unsigned R8 CI check) and a failure-mode triage table.
- **Toolchain:** AGP 9.1, Gradle 9.3.1, Kotlin 2.2.21 (built-in Kotlin opted out for Hilt/KSP stability), Compose BOM 2026.08.00 with **material3 1.5.0-alpha28** so `MaterialExpressiveTheme` / `MotionScheme` are public. `android.builtInKotlin=false` until AGP 10 removes the escape hatch.
- **Expressive APIs** are still alpha-flagged in places; opt-in is isolated in `core/designsystem` and feature UI.
- **Fakes over mocks** for domain/data; MockK kept for Android-bound voice APIs.
- **Assisted injection** for detail `stationId`.

## Tests

```
./gradlew :core:car:test :core:domain:test :core:designsystem:testDebugUnitTest :app:testDebugUnitTest
```

**432 local unit tests** across four modules (`:core:car:test` `11/11`, `:core:domain:test` `42/42`, `:core:designsystem:testDebugUnitTest` `15/15`, `:app:testDebugUnitTest` `364/364`) using JUnit, Robolectric, MockK, coroutines-test, and MockWebServer. They cover `DrivingSafetyPolicy` (including fail-closed `NaN`/`±Inf`/negative extremes, exact IEEE-754 threshold boundaries, and combined speed/restriction state transitions), `DrivingStateManager` and `CarUxRestrictionsSource`, all four `:core:domain` use cases (`GetRadioStationsUseCase`, `GetStationByIdUseCase`, `GetTelemetryUseCase`, `LimitBrowsingWhileDrivingUseCase`, including empty/zero/negative/`Int.MAX_VALUE` bounds, blank/untrimmed IDs, driving-to-parked restoration, and failure/stream recovery), ViewModels, WCAG 2.1 AA contrast (`ColorContrastTest`), design-system token contracts (`DesignSystemTokenContractTest`, 14 tests covering brand cycling/polarity, `surfaceContainer*` contrast tiers, `secondary`/`outline` non-text UI component contrast, `CarDimens` `>= 48 dp` / `>= 76 dp` wide / `>= 56 dp` compact AAOS touch targets and breakpoints, and `AutoDroidTypography` monotonicity/line-heights/tabular numerals), AAOS driving-mode UX-restriction contracts (`DrivingUxRestrictionContractTest`, 9 tests across `RadioViewModel`/`RadioScreen`, `DriveScreen`, and `WeatherViewModel`/`HomeContent`/`WeatherSheetHeader` — catching and fixing speed-only search leaks, unguarded share capture, and hardcoded `WeatherHome` list caps ignoring platform `maxCumulativeContentItems`), AAOS accessibility and touch-target contracts (`CockpitAccessibilityContractTest`, 17 tests across `DriveScreen`, `RadioScreen`, and Weather sheet surfaces enforcing non-blank semantics, `>= 48 dp` touch targets, and non-overlapping sibling touch bounds across compact `320 dp`, phone `412 dp`, and wide `1024 dp` layouts — catching and fixing the 6-pair `4.0 × 128.0 dp` `WeekSummarySection` overlap on `320 dp` panes), manifest/backup allowlist, `network_security_config.xml` (`cleartextTrafficPermitted="false"`), and exported `RadioPlaybackService` intent-filter contracts (`ManifestSecurityContractTest`), `RetrofitFactory` HTTPS-only `String` guard with credential-safe error messages and `HttpUrl` `MockWebServer` overload (`RetrofitFactoryTest`, 8 tests), `RadioPlaybackService` trusted-only/default-commands connection policy (`RadioPlaybackServiceSecurityTest`), voice parsing (`VoiceCommandParserTest` + `VoiceCommandParserHardeningTest` in `:core:domain`, 13 pure-JVM tests including 9 hardening tests enforcing NFC/bidi/control-char sanitization, 512-char length bound, standalone filler rejection, alphanumeric capture guard, and whitespace collapse before PT-BR lookbehind), OSRM routing, Media3 playback state, the weather network/data/domain layers (retry and rate limiting, sync scheduling, activity scoring), Drive focus-mode UI, and radio empty/error/restricted rows (including ≥ 76 dp targets). An instrumented test checks every Room migration against the exported schemas in `app/schemas`.

Lint status: `:core:designsystem:lintDebug` passes with `0` issues; `:app:lintDebug` has `0` errors and `9` unfiltered warnings (all dependency/SDK update notices in `gradle/libs.versions.toml`, down from `10` after auditing `RadioPlaybackService`'s `ExportedService` warning and annotating it with rationale + `tools:ignore="ExportedService"` because AAOS/SystemUI binding requires `android:exported="true"`); `app/lint-baseline.xml` tracks `37` live `:app` findings (`35` dependency/SDK update notices and `2` `LogNotTimber` entries retained because `Timber` is not a direct `:app` dependency). CI caches Robolectric runtime jars in `~/.m2/repository` and runs `:core:car:test :core:domain:test :core:designsystem:testDebugUnitTest :app:testDebugUnitTest :core:designsystem:lintDebug :app:lintDebug :app:assembleDebug` plus an unsigned `:app:assembleRelease` R8 check on every pull request.

## Build and run

- JDK **21** for Gradle (Robolectric + SDK 36 sandbox).
- `compileSdk 37`, `targetSdk 36`.

```
# JAVA_HOME must point to a JDK 21
./gradlew assembleDebug testDebugUnitTest
```

Prefer an **Automotive AVD** in landscape for the Calm Cockpit layout. Debug builds also install on a phone emulator (debug manifest relaxes the automotive feature). Use the Theme item in the nav suite to cycle brands; tap or long-press the voice orb on Drive.

## Screenshots

### Landscape cockpit (`NavigationRail`)

| Parked | Moving · focus mode |
| --- | --- |
| <img src="docs/img/50-drive-parked-land.png" alt="Drive screen parked in landscape with navigation rail, 0 km/h speed arc, energy ring, and now playing bar" width="100%"> | <img src="docs/img/51-drive-moving-land.png" alt="Drive screen while moving in focus mode at 80 km/h with secondary tiles collapsed" width="100%"> |

**Night mode (Summit · negative polarity)**

<img src="docs/img/34-drive-night-rail.png" alt="Drive screen in dark night mode with Summit amber theme and navigation rail" width="75%">

### Compact / phone & driving restrictions

| Drive (parked) | Radio (capped while moving) |
| --- | --- |
| <img src="docs/img/43-phone-drive-parked.png" alt="Phone portrait Drive screen parked with Northwind theme, 85 percent energy, and now playing bar" width="320"> | <img src="docs/img/12-radio.png" alt="Radio stations list capped at 4 items while driving with a 4 more when parked footer" width="320"> |

A short demo video and weather-route screenshots are tracked in the [roadmap](docs/ROADMAP.md).

## Voice (weather demo)

From Drive, tap the orb or use simulation: *“what is the weather”*, *“weather in Seattle”*, *“weather on the way”* (OSRM demo route → Portland). Long-press still runs the navigate-home demo phrase.

## Next steps

For a map of the Android concepts in this codebase and where each one lives, see [docs/SHOWCASE.md](docs/SHOWCASE.md).

See the [roadmap](docs/ROADMAP.md) and [v1.3.1 release notes](https://github.com/yurikayel/autodroid-calm-cockpit/releases/tag/v1.3.1): `CarDrivingStateManager`, runtime permission re-subscription, design system and pt-BR, additional quality gates (Roborazzi, Detekt, Kover), modularisation, Baseline Profiles and a signed release.

## Contributing

This repository uses Gitflow (`feature/*` -> `develop` -> `main`). See [CONTRIBUTING.md](CONTRIBUTING.md) and the [architecture decision records](docs/adr/README.md).

## License

[MIT](LICENSE). Third-party library licenses and external service notes are listed in [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md). Radio streams belong to their broadcasters and are used here for demonstration only. Check each station's terms before any public distribution.
