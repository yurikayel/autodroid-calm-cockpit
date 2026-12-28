# AutoDroid

[![CI](https://github.com/yurikayel/autodroid-calm-cockpit/actions/workflows/ci.yml/badge.svg)](https://github.com/yurikayel/autodroid-calm-cockpit/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

An Android Automotive OS (AAOS) app: a multi-brand **Calm Cockpit** with vehicle telemetry, a voice companion, Media3 internet radio, route-aware weather, and UI that respects driving restrictions.

It runs on a standard emulator. Vehicle telemetry is simulated behind a repository interface so the platform source (`CarPropertyManager`) can be swapped in without touching the UI or the domain rules. Radio streams, geocoding, routing and forecasts use real network services.

**Stack:** Kotlin 2.2 · Jetpack Compose + Material 3 Expressive · Hilt · Room (versioned migrations, exported schemas) · WorkManager · DataStore · Retrofit / OkHttp / kotlinx.serialization · Media3 (`MediaSessionService`) · MapLibre · Coil · R8 release builds · GitHub Actions CI (unit tests, lint, assemble).

## UI principles (Design for Driving + Material 3 Expressive)

| Rule | How AutoDroid applies it |
| --- | --- |
| Glanceable in ~2 s | Large speed numerals (Outfit + tabular figures), short labels, bento tiles |
| Touch targets ≥ 76 dp (car) / ≥ 56 dp (phone) | `LocalCarDimens`; station rows 96 dp wide / 72 dp compact |
| Spacing ≥ 23 dp (car) / 12 dp (phone) | `targetSpacing` from compact or wide tokens |
| Night = negative polarity | Every brand has full light **and** dark schemes; Harbor no longer light-only |
| Focus while moving | Secondary tiles collapse, motion switches to `MotionScheme.standard()`, ambient glow freezes, VoiceOrb pulse stops, radio list caps with a dimmed “more when parked” footer |
| Motion as feedback | `MaterialExpressiveTheme` + `MotionScheme.expressive()` when parked; shape-morphing `VoiceOrb` |
| Adaptive shell | `NavigationSuiteScaffold` (rail on wide / landscape, bar on phone); radio uses `ListDetailPaneScaffold` on wide screens |

Brand themes are fictional: **Northwind**, **Summit**, **Harbor**. Theme switching lives on the nav suite, not in the driver’s primary glance zone.

## What it shows

| Area | What to look at |
| --- | --- |
| Multi-brand theming | Three complete Material 3 color roles (containers, outline, surface tiers) × day/night |
| Drive screen | Canvas speed arc, energy ring, now-playing with 76 dp controls, driving status pill |
| UX restrictions | `DrivingStateManager` + `LimitBrowsingWhileDrivingUseCase`; UI mode change, not only hiding RPM |
| List / detail | Loading (`LoadingIndicator`), empty, error + Retry, detail ViewModel with assisted injection |
| Navigation | Type-safe routes; suite scaffold + list-detail on large width |
| Voice | Morphing orb by `VoiceState`; transcript capsule; SpeechRecognizer / TTS with simulation fallback |
| Weather | Open-Meteo + MapLibre (migrated from WeatherRecommender); reached via voice, not a permanent nav tab |
| Demo control | Debug-only bottom sheet (Normal / Empty / Error) |

## Architecture

Layering by package inside a single `:app` module:

```
core/        automotive, designsystem, voice, navigation (OSRM), network, media (Media3), demo, common
domain/      models, repository interfaces, use cases
data/        telemetry (simulated) and radio station repositories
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

| In this POC | On a real head unit |
| --- | --- |
| `FakeTelemetryRepository` | `CarPropertyManager` / VHAL for speed, fuel, gear, RPM |
| `DrivingStateManager` (speed > 5 km/h) | `CarUxRestrictionsManager` |
| Cap at 4 stations while moving | `getMaxCumulativeContentItems()` under `LIMIT_CONTENT` |
| Curated HTTPS stream catalog played through Media3 (`DemoScenarioStore` adds Empty / Error states in debug) | Broadcast / station directory API with the same `Result` contract |

## Decisions and trade-offs

- **Single module, layered by package.** Next step: `:core:designsystem`, `:domain`, feature modules.
- **Toolchain:** AGP 9.1, Gradle 9.3.1, Kotlin 2.2.21 (built-in Kotlin opted out for Hilt/KSP stability), Compose BOM 2026.08.00 with **material3 1.5.0-alpha28** so `MaterialExpressiveTheme` / `MotionScheme` are public. `android.builtInKotlin=false` until AGP 10 removes the escape hatch.
- **Expressive APIs** are still alpha-flagged in places; opt-in is isolated in `core/designsystem` and feature UI.
- **Fakes over mocks** for domain/data; MockK kept for Android-bound voice APIs.
- **Assisted injection** for detail `stationId`.

## Tests

```
./gradlew testDebugUnitTest
```

Local JVM tests (JUnit, Robolectric, MockK, coroutines-test, MockWebServer) cover ViewModels, the driving-restriction use case, voice parsing, OSRM routing, Media3 playback state, the weather network/data/domain layers (retry and rate limiting, sync scheduling, activity scoring), Drive focus-mode UI, and radio empty/error/restricted rows (including ≥ 76 dp targets). An instrumented test checks every Room migration against the exported schemas in `app/schemas`.

CI runs `testDebugUnitTest lintDebug assembleDebug` on every pull request.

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

See the [roadmap](docs/ROADMAP.md): real driving restrictions (`CarUxRestrictionsManager`), design system and pt-BR, quality gates (Roborazzi, Detekt, Kover, R8 in CI), modularisation, Baseline Profiles and a signed release.

## Contributing

This repository uses Gitflow (`feature/*` -> `develop` -> `main`). See [CONTRIBUTING.md](CONTRIBUTING.md) and the [architecture decision records](docs/adr/README.md).

## License

[MIT](LICENSE). Third-party library licenses and external service notes are listed in [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md). Radio streams belong to their broadcasters and are used here for demonstration only. Check each station's terms before any public distribution.
