# On-Call & Design Decisions

A concise, code-grounded reference for engineers owning AutoDroid in production or reviewing architectural trade-offs. Every path and symbol below matches the codebase directly. For full ADR history, see [`docs/adr/README.md`](adr/README.md).

## Core Trade-Offs (Why It Was Built This Way)

### 1. Fail-closed driving safety (`Float.isFinite()` + `TREAT_AS_DRIVING`)
- **Where:** `core/car/src/main/kotlin/com/example/autodroid/core/automotive/DrivingSafetyPolicy.kt`, `app/src/main/java/com/example/autodroid/core/automotive/DrivingStateManager.kt`, `app/src/main/java/com/example/autodroid/di/TelemetryModule.kt`.
- **Decision:** `DrivingSafetyPolicy.resolveIsDriving` restricts UI whenever `UxRestrictionsSnapshot.requiresDistractionOptimization == true` (even at `0 km/h`). Otherwise, it compares `speedKmh > 5f` (`DRIVING_SPEED_THRESHOLD_KMH`) **only** when `speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f`. `null`, `NaN`, `±Infinity`, and negative speeds are treated as unknown and obey `UnknownSpeedPolicy`.
- **Why:** On automotive hardware or whenever real VHAL telemetry is active (`isAutomotiveDevice || usesCarTelemetry`), `UnknownSpeedPolicy.select` chooses `TREAT_AS_DRIVING`. A missing permission, disconnected car service, or malformed float must restrict the UI rather than silently unlocking distracting interactions while moving. Only the simulated phone/emulator demo (`FAKE` on non-automotive) fails open (`TREAT_AS_PARKED`).
- **Listener lifecycle:** `DrivingStateManager.platformRestrictions` uses `SharingStarted.WhileSubscribed(0L)` while downstream `uxRestrictions` and `isDriving` each use `WhileSubscribed(5_000L)`. That keeps the `CarUxRestrictionsManager` listener alive through quick rotations/transitions without stacking two 5 s timeouts into a 10 s unregister delay.

### 2. Pure-JVM `:core:car` & `:core:domain` decoupling QA from AAOS hardware
- **Where:** `core/car/build.gradle.kts`, `core/domain/build.gradle.kts`, `core/car/src/main/kotlin/com/example/autodroid/core/automotive/UxRestrictionsSource.kt`, `app/src/main/java/com/example/autodroid/data/telemetry/CarPropertyManagerSource.kt` (`private object CarPropertyBridge`), `app/src/main/java/com/example/autodroid/data/telemetry/CarUxRestrictionsSource.kt` (`private object CarUxRestrictionsBridge`).
- **Decision:** Both core modules apply `kotlin("jvm")` with `jvmToolchain(21)` and have **zero** Android, AndroidX, Hilt, or Robolectric imports (`:core:domain` uses only JSR-330 `javax.inject.Inject`). Every `android.car` reference is isolated inside private bridge objects (`CarPropertyBridge` and `CarUxRestrictionsBridge`), and callers catch both `LinkageError` and `RuntimeException`, turning platform absences/failures into `null` emissions.
- **Why:** Gradle enforces the boundary at compile time so accidental Android SDK coupling cannot sneak in. Safety rules and all four domain use cases (`GetRadioStationsUseCase`, `GetStationByIdUseCase`, `GetTelemetryUseCase`, `LimitBrowsingWhileDrivingUseCase`) run on the plain JVM in milliseconds, independent of an AAOS head unit or emulator. `CarUxRestrictionsBridge` also registers its listener **before** reading `currentCarUxRestrictions` and guards unregistration with an `activeToken` so transitions during startup are never dropped and stale disposals cannot unregister a newer listener.

### 3. `LocalWindowInfo` over deprecated `LocalConfiguration.screenWidthDp`
- **Where:** `core/designsystem/src/main/java/com/example/autodroid/core/designsystem/CarDimens.kt` (`containerWidthDp()`).
- **Decision:** `containerWidthDp()` reads `LocalWindowInfo.current.containerSize.width` converted through `LocalDensity.current` to switch between `CarDimens.Wide` (`>= 600 dp`, `76.dp` touch target / `24.dp` spacing) and `CarDimens.Compact` (`56.dp` / `12.dp`).
- **Why:** `LocalConfiguration.current.screenWidthDp` is deprecated in newer Compose/windowing guidance and can diverge from the actual app window size in split-screen or multi-display automotive layouts. Measuring `containerSize` keeps layout tokens faithful to the real cockpit window and cleared `ConfigurationScreenWidthHeight` findings out of `:core:designsystem`.

### 4. Global `cleartextTrafficPermitted="false"`
- **Where:** `app/src/main/res/xml/network_security_config.xml`, wired via `android:networkSecurityConfig="@xml/network_security_config"` in `app/src/main/AndroidManifest.xml`, enforced by `app/src/test/java/com/example/autodroid/core/security/ManifestSecurityContractTest.kt`.
- **Decision:** `<base-config cleartextTrafficPermitted="false" />` with zero `<domain-config cleartextTrafficPermitted="true">` exceptions.
- **Why:** All runtime endpoints (radio streams, OSRM, OpenFreeMap tiles, Open-Meteo, Nominatim, Wikipedia) speak HTTPS. Blocking cleartext globally prevents accidental plaintext downgrade or leaked telemetry/queries on untrusted vehicle Wi-Fi hotspots.

### 5. Allowlist-only backup and data-extraction rules
- **Where:** `app/src/main/res/xml/backup_rules.xml` (API 29–30) and `app/src/main/res/xml/data_extraction_rules.xml` (API 31+), enforced by `ManifestSecurityContractTest`.
- **Decision:** Both files contain **only** `<include domain="file" path="datastore/theme_preferences.preferences_pb" />`. No `database` or `root` domains are allowed.
- **Why:** Head units are shared environments across drivers, rentals, and service bays. A denylist would accidentally back up new files added later (tokens, caches, location-bearing records). An allowlist fails closed: `weather_database` and any future `SharedPreferences`/credentials stay local by default.

### 6. Automated WCAG 2.1 AA across all 6 brand × day/night schemes
- **Where:** `core/designsystem/src/test/java/com/example/autodroid/core/designsystem/ColorContrastTest.kt`, `core/designsystem/src/main/java/com/example/autodroid/core/designsystem/Brand.kt` (`NORTHWIND`, `SUMMIT`, `HARBOR`), `Theme.kt`.
- **Decision:** Every `Brand` (`Northwind`, `Summit`, `Harbor`) × light/dark combination is asserted on the JVM for `>= 4.5:1` text/foreground contrast and `>= 3.0:1` `outline` UI-boundary contrast.
- **Why:** Head-unit glare and night-driving legibility make contrast regressions a safety issue, not a cosmetic nit. Locking all 6 schemes in CI catches low-contrast palette edits (such as the earlier Harbor light `primary` and Northwind dark `secondary` fixes documented in [ADR-0005](adr/0005-ux-restrictions-and-wcag-contrast.md)) before merge.

### 7. Room migrations `v1→v9` with no destructive fallback
- **Where:** `app/src/main/java/com/example/autodroid/feature/weather/data/local/WeatherDatabase.kt` (`MIGRATION_1_2` … `MIGRATION_8_9`), `app/src/main/java/com/example/autodroid/feature/weather/di/DatabaseModule.kt`, `app/src/androidTest/java/com/example/autodroid/feature/weather/data/local/WeatherDatabaseMigrationTest.kt`.
- **Decision:** `exportSchema = true` (validated against `app/schemas/.../9.json`), explicit sequential migrations including table recreation for `MIGRATION_5_6` (no `DROP COLUMN` on older SQLite), and `.fallbackToDestructiveMigration(false)`.
- **Why:** Silent wipe-and-recreate hides schema bugs until drivers lose saved history/locations after an upgrade. Disabling destructive fallback forces missing or broken migrations to fail loudly during verification. Note: only `9.json` is exported, so `WeatherDatabaseMigrationTest` reconstructs historical schemas in raw SQL and validates migrated output against `9.json`.

### 8. `RadioPlaybackService` as trusted-only `MediaLibraryService`
- **Where:** `app/src/main/java/com/example/autodroid/core/media/RadioPlaybackService.kt`, `app/src/main/AndroidManifest.xml` (`android:exported="true"`, `android:foregroundServiceType="mediaPlayback"`).
- **Decision:** Extends `MediaLibraryService` (registers `MediaLibraryService`, `MediaSessionService`, and `MediaBrowserService` intent filters) with `handleAudioFocus = true` and `setHandleAudioBecomingNoisy(true)`. `onConnect` rejects untrusted controllers (`!controller.isTrusted`), and `onAddMediaItems` resolves station IDs exclusively against the app catalog (`resolveMediaItems`). `onTaskRemoved` stops the service only when `player?.playWhenReady != true`.
- **Why:** The service must be exported so the AAOS media center and system UI can browse and control playback. Rejecting untrusted callers and never trusting arbitrary stream URIs from incoming `MediaItem`s prevents external apps from hijacking the player into streaming untrusted URLs.

### 9. Unsigned R8 release check in CI
- **Where:** `.github/workflows/ci.yml` (`build` job: `./gradlew assembleRelease --no-daemon`).
- **Decision:** Every PR runs unit tests, lint, `assembleDebug`, **and** unsigned `assembleRelease` with `isMinifyEnabled = true` and `isShrinkResources = true` (configured in `app/build.gradle.kts`).
- **Why:** Reflection, Hilt/KSP wiring, `kotlinx.serialization`, `android.car` compile-only stubs, and Media3/MapLibre keep rules routinely pass debug builds and only break under R8 shrinking/obfuscation. Catching release build breaks on every PR avoids discovering them at release cut time (and note that release defaults `USE_CAR_TELEMETRY=true`, exercising the real `CarTelemetryRepository` binding path).

## Failure Mode & On-Call Triage Table

| Symptom | Likely Cause | Exact File / Class | Verification Test / Command |
| --- | --- | --- | --- |
| Cockpit locked in driving mode while parked (`0 km/h`) on AAOS or release build | Platform reports `requiresDistractionOptimization=true`, **or** speed is `null`/`NaN`/`±Inf`/negative so `TREAT_AS_DRIVING` engages (e.g., missing `CAR_SPEED` permission or disconnected car service) | `core/car/.../DrivingSafetyPolicy.kt` (`DrivingSafetyPolicy`, `UnknownSpeedPolicy`), `app/.../core/automotive/DrivingStateManager.kt`, `app/.../data/telemetry/CarPropertyManagerSource.kt` (`CarPropertyBridge`) | `./gradlew.bat :core:car:test :app:testDebugUnitTest --tests "*.DrivingStateManagerTest" --tests "*.CarUxRestrictionsSourceTest"` |
| `LinkageError` or `NoClassDefFoundError` for `android.car.*` on phone/emulator | Code touched `android.car` outside `CarPropertyBridge` / `CarUxRestrictionsBridge` without catching `LinkageError`, or built without `app/src/debug/AndroidManifest.xml` (`required="false"`) | `app/.../data/telemetry/CarPropertyManagerSource.kt`, `app/.../data/telemetry/CarUxRestrictionsSource.kt`, `app/src/debug/AndroidManifest.xml` | `./gradlew.bat :app:testDebugUnitTest --tests "*.CarUxRestrictionsSourceTest" --tests "*.TelemetryModuleTest"` |
| Search bar accepts typing or radio list shows >4 items while moving | `UxRestrictionsSource` disconnected/returned `null` while speed fallback did not trigger, or `noKeyboard`/`maxCumulativeContentItems` not wired into UI consumer | `app/.../data/telemetry/CarUxRestrictionsSource.kt`, `core/domain/.../LimitBrowsingWhileDrivingUseCase.kt`, `app/.../feature/weather/ui/WeatherViewModel.kt`, `app/.../feature/radio/RadioViewModel.kt` | `./gradlew.bat :core:domain:test :app:testDebugUnitTest --tests "*.CockpitUxRestrictionsUiTest" --tests "*.RadioViewModelTest" --tests "*.WeatherSearchBarTest"` |
| Radio audio stops on task swipe or rejects controller connection | `playWhenReady` was `false` in `onTaskRemoved`, controller failed `controller.isTrusted`, or requested `mediaId` is absent from catalog | `app/.../core/media/RadioPlaybackService.kt` (`LibraryCallback`) | `./gradlew.bat :app:testDebugUnitTest --tests "*.MediaControllerRadioPlayerTest" --tests "*.NowPlayingStoreTest"` |
| App crashes on launch after DB version upgrade | Missing migration step, SQL mismatch against exported `9.json`, or `MIGRATION_5_6` column-drop mismatch (`fallbackToDestructiveMigration(false)`) | `app/.../feature/weather/data/local/WeatherDatabase.kt`, `app/.../feature/weather/di/DatabaseModule.kt` | `./gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.autodroid.feature.weather.data.local.WeatherDatabaseMigrationTest` (requires emulator/device) |
| Brand color edit causes unreadable text in day or night mode | One of the 6 `Brand` × light/dark schemes dropped below `4.5:1` (text) or `3.0:1` (`outline`) | `core/designsystem/.../Color.kt`, `core/designsystem/.../Brand.kt`, `core/designsystem/.../ColorContrastTest.kt` | `./gradlew.bat :core:designsystem:testDebugUnitTest` |
| Layout switches to phone spacing on a wide/split-screen AAOS window | Breakpoint regression (`WideLayoutBreakpointDp = 600`) or accidental reintroduction of `LocalConfiguration.current.screenWidthDp` | `core/designsystem/.../CarDimens.kt` (`containerWidthDp()`) | `./gradlew.bat :core:designsystem:lintDebug :app:testDebugUnitTest --tests "*.MultiBrandThemeUiTest"` |
| HTTP stream/API request fails immediately with cleartext error | Endpoint uses `http://` instead of `https://`; blocked intentionally by global `cleartextTrafficPermitted="false"` | `app/src/main/res/xml/network_security_config.xml` | `./gradlew.bat :app:testDebugUnitTest --tests "*.ManifestSecurityContractTest"` |
| Backup/transfer security test fails after adding preferences or DB | Non-`<include>` rule, `database`/`root` domain, or unexpected entry added to backup allowlist; missing explicit `android:exported` on a manifest component | `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml`, `app/src/main/AndroidManifest.xml` | `./gradlew.bat :app:testDebugUnitTest --tests "*.ManifestSecurityContractTest"` |
| Debug passes, CI `Release R8 check (unsigned)` fails | Missing ProGuard/R8 keep rule, Hilt binding issue under `USE_CAR_TELEMETRY=true`, or stripped reflection/serialization metadata | `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/ci.yml` | `./gradlew.bat :app:assembleRelease --no-daemon` |

## Standard Verification Command

Matches the CI `build` job in `.github/workflows/ci.yml`:

```powershell
.\gradlew.bat :core:car:test :core:domain:test :core:designsystem:testDebugUnitTest :app:testDebugUnitTest :core:designsystem:lintDebug :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon
```
