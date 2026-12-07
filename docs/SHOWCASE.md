# Android concepts showcase

A reviewer's map. Each row lists a concept, where it lives, and why the product needs it. Every concept is there to solve a real in-car problem, not to tick a box. Decisions with trade-offs live in the [ADRs](adr/README.md), and planned work lives in the [roadmap](ROADMAP.md).

Paths are relative to `app/src/main/java/com/example/autodroid/` unless they start with `app/`, `docs/` or `.github/`.

**Status:** ✅ in `develop` · 🔜 planned (roadmap milestone)

## UI and Compose

| Concept | Where | Why it is here | Status |
| --- | --- | --- | --- |
| Material 3 Expressive (`MaterialExpressiveTheme`, `MotionScheme`) | `core/designsystem/Theme.kt` | Expressive motion when parked, standard motion while moving | ✅ |
| Multi-brand theming, 3 brands × light/dark | `core/designsystem/Brand.kt`, `Color.kt` | OEM-style white-labelling | ✅ |
| Car-specific design tokens (76 dp targets, spacing) | `core/designsystem/CarDimens.kt` | Design for Driving touch and glance rules | ✅ |
| Adaptive navigation (`NavigationSuiteScaffold`) | `MainActivity.kt` | Rail on wide head units, bar on phones | ✅ |
| List-detail (`ListDetailPaneScaffold`) | `feature/radio/RadioScreen.kt` | Two panes on wide car displays | ✅ |
| Custom drawing and shape morphing (Canvas, `Morph`) | `core/designsystem/VoiceOrb.kt`, `feature/dashboard/DriveTiles.kt` | Speed arc, energy ring, voice state feedback | ✅ |
| Edge-to-edge and back handling | `MainActivity.kt`, `feature/radio/RadioScreen.kt` | Full-bleed cockpit, predictable back | ✅ |
| Lifecycle-aware collection (`collectAsStateWithLifecycle`) | `feature/dashboard/DashboardScreen.kt` | No work in the background | ✅ |
| Type-safe navigation | `MainActivity.kt` | Compile-time safe routes | ✅ |
| Driving focus mode (UI changes while moving) | `feature/dashboard/DriveTiles.kt`, `domain/usecase/LimitBrowsingWhileDrivingUseCase.kt` | Driver distraction | ✅ |
| Predictive back animations, insets polish | — | Current platform UX expectations | 🔜 M2 |
| Recomposition tuning (`drawWithCache`, `derivedStateOf`, stability config) | `feature/dashboard` | The Drive screen updates at 10 Hz | 🔜 M5 |
| Accessibility (TalkBack semantics, font scale) | — | In-car accessibility | 🔜 M2 |
| i18n, per-app language (`localeConfig`), pt-BR | — | Real localisation, not English only | 🔜 M2 |

## Architecture

| Concept | Where | Why it is here | Status |
| --- | --- | --- | --- |
| Unidirectional data flow with ViewModel + `StateFlow` | `feature/*/…ViewModel.kt` | Predictable state | ✅ |
| One-shot events via `Channel` | `feature/dashboard/DashboardViewModel.kt` | Navigation events that do not replay on rotation | ✅ |
| Use cases and repository interfaces | `domain/` | Platform sources swap without UI changes | ✅ |
| Coordinators to split a large ViewModel | `feature/weather/ui/WeatherSearchCoordinator.kt` ([ADR 0004](adr/0004-weather-viewmodel-coordinators.md)) | Keeps a 500-line ViewModel testable | ✅ |
| Repository collaborators | `feature/weather/data/repository/` ([ADR 0003](adr/0003-weather-repository-collaborators.md)) | Single-responsibility data layer | ✅ |
| Hilt, including assisted injection | `di/`, `feature/radio/RadioDetailViewModel.kt` | Station id injected into the detail ViewModel | ✅ |
| Fail-closed safety policy | `core/automotive/DrivingStateManager.kt` (`UnknownSpeedPolicy`) | Unknown speed counts as moving on a car | ✅ |
| Feature flag for the data source | `di/TelemetryModule.kt` | Fake vs real car telemetry | ✅ |
| Product flavors `demo` / `car` with per-variant DI | — | Build variants instead of a runtime flag | 🔜 M3 |
| Process-death survival (`SavedStateHandle`) | — | Restore state after the system kills the app | 🔜 M4 |
| Unified error and state contract (`Result` / `AppError` / `UiText`) | `feature/weather/domain/model/AppError.kt` | Shared by every feature | 🔜 M4 |
| Modularisation with convention plugins (`build-logic`) | — | Build speed and enforced boundaries | 🔜 M4 |
| KMP `:domain` (optional) | — | Only if a companion app appears | 🔜 optional |

## Data, concurrency and networking

| Concept | Where | Why it is here | Status |
| --- | --- | --- | --- |
| Room with 9 migrations and exported schemas | `feature/weather/data/local/WeatherDatabase.kt`, `app/schemas/` | Data survives upgrades | ✅ |
| Room transactions | `feature/weather/data/local/WeatherTransactionRunner.kt` | Atomic multi-table writes | ✅ |
| WorkManager periodic sync (constraints, backoff, unique work) | `feature/weather/data/worker/` | Fresh forecasts without draining the battery | ✅ |
| DataStore | `feature/weather/data/preferences/` | Typed preferences | ✅ |
| `callbackFlow` over platform callbacks | `data/telemetry/CarPropertyManagerSource.kt`, `feature/weather/data/util/NetworkConnectivityObserver.kt` | Callback APIs exposed as Flows | ✅ |
| Permission-gated flows that re-subscribe on grant | `data/telemetry/CarPermissionMonitor.kt` | Car permissions granted later take effect without a restart | ✅ |
| `Mutex` and structured concurrency | `core/media/MediaControllerRadioPlayer.kt`, weather collaborators | Race-free caches and player access | ✅ |
| OkHttp interceptors: rate limit, `Retry-After`, cancellable retry | `feature/weather/data/remote/RateLimitRetryInterceptor.kt`, `HostRequestSpacer.kt` | Respects the Nominatim 1 req/s policy | ✅ |
| Per-host concurrency limits | `feature/weather/data/remote/HostConcurrencyLimiter.kt` | Fair use of free APIs | ✅ |
| Shared Retrofit factory and User-Agent | `core/network/` | One network stack | ✅ |
| Offline-first with Room as the single source of truth (radio) | — | Works without signal in a tunnel | 🔜 M4 |

## Platform: Android Automotive and media

| Concept | Where | Why it is here | Status |
| --- | --- | --- | --- |
| `CarPropertyManager` telemetry (speed, fuel, gear) | `data/telemetry/` | Real vehicle data | ✅ |
| Runtime permissions (car, microphone, notifications) | `core/permissions/NotificationPermission.kt`, `feature/dashboard/DashboardScreen.kt` | Least privilege, rationale UI, permanently-denied path | ✅ |
| Media3 `MediaLibraryService` + `MediaController` | `core/media/` | Background radio, trusted controllers only | ✅ |
| SpeechRecognizer + TextToSpeech | `core/voice/` | Hands-free voice commands | ✅ |
| FileProvider share | `feature/weather/ui/ShareWeather.kt` | Shares a file safely | ✅ |
| `CarUxRestrictionsManager` / `CarDrivingStateManager` | — | Platform-driven restrictions | 🔜 M1 |
| Media center browse tree, play-from-search, `automotive_app_desc` | — | Radio inside the car's media app | 🔜 M6 |
| AAOS emulator + VHAL property injection tests | — | Proof on the real platform | 🔜 M6 |

## Quality, performance and delivery

| Concept | Where | Why it is here | Status |
| --- | --- | --- | --- |
| JVM tests (JUnit, Robolectric, MockK, MockWebServer, coroutines-test) | `app/src/test/` | Fast feedback | ✅ |
| Room migration test | `app/src/androidTest/` | Migrations are verified | ✅ |
| CI: tests, lint, assemble, wrapper validation | `.github/workflows/ci.yml` | Protected branches | ✅ |
| R8 with keep rules | `app/proguard-rules.pro` | Smaller, obfuscated release | ✅ |
| Turbine flow tests, Hilt integration tests | — | Readable Flow tests and a real DI graph | 🔜 M3 |
| Roborazzi screenshot matrix | — | Visual regression across brands, themes and locales | 🔜 M3 |
| Detekt, ktlint, Kover with a coverage floor | — | Enforced code health | 🔜 M3 |
| Gradle configuration cache and build cache | — | Build speed | 🔜 M3 |
| Network security config, backup rules, no PII in logs | — | Security hygiene | 🔜 M3 |
| Baseline Profile + Macrobenchmark with published numbers | — | Measured startup and frame time | 🔜 M5 |
| StrictMode, LeakCanary, Timber, tracing | — | Observability | 🔜 M5 |
| Signed release workflow and GitHub Releases | — | Downloadable builds | 🔜 M6 |
| Gitflow and ADRs | [CONTRIBUTING.md](../CONTRIBUTING.md), [docs/adr](adr/README.md) | Decisions are recorded | ✅ |
