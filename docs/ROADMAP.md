# AutoDroid roadmap

This roadmap comes from six read-only reviews of `develop` (as of `430b584`) and of open PRs #15 and #16. The reviews covered architecture, the Android Automotive platform, testing, performance and observability, UX and accessibility, and delivery and portfolio. It replaces the "Next steps" list in the README.

**Goal:** turn AutoDroid from a well-tested proof of concept into a portfolio piece that shows, with evidence, how a real AAOS app is built. That means real platform integration, measured performance, visual regression tests, and a signed release.

It is also the owner's **flagship portfolio piece**, so it should cover as many valuable Android concepts as fit the product naturally, and show senior judgment through ADRs, trade-offs and measured results. [SHOWCASE.md](SHOWCASE.md) maps each concept to its code.

Effort: **S** about a day, **M** a few days, **L** a week or more. Milestones run in order. Items inside a milestone can run in parallel unless they touch the same files.

## Guiding constraints

- **Driving safety fails closed.** Unknown driving state must be treated as moving on automotive builds.
- **Freeze windows.** Two changes touch most of the codebase: the package rename and the formatting commit for Detekt/ktlint. Each runs only when no other branch is open.
- **Golden images after visuals settle.** Record the Roborazzi goldens only after the design-system and i18n work (M2) lands.
- **One ADR per decision** that a reviewer would question.

---

## M0: Land wave 2 and stabilise CI

| Item | Effort | Notes |
| --- | --- | --- |
| Fix the fail-open driving state in #16 before merge | S | With real telemetry, speed starts out unknown, so `DrivingStateManager` treats the car as parked. Treat unknown as moving when running on a car. |
| Check `CAR_ENGINE_DETAILED` (RPM) in #16 | S | It is likely signature or privileged, not dangerous. If so, document RPM as unavailable and stop requesting it. |
| Merge #15, then #16 | S | Both have CI green. |
| Cache `~/.m2` in CI and align the Robolectric `sdk` with the docs | S | **Done (`~/.m2` cache, PR #24).** Caches Robolectric runtime jars in CI. Aligning Robolectric `sdk` docs remains to verify. |
| Telemetry lifecycle: change `SharingStarted.Eagerly` to `WhileSubscribed` | S | **Done (`DrivingStateManager`, `CarTelemetryRepository`, `FakeTelemetryRepository`, `RadioViewModel`).** `DrivingStateManager` uses `WhileSubscribed(0L)` upstream + `WhileSubscribed(5_000)` downstream (ADR-0005). |
| Repo hygiene | S | Remove `push_prs.ps1` and keep `lobby.md` out of the repo. Prune merged branches and the backup tag. Turn on auto-delete of head branches. Add GitHub topics. |

## M1: Real driving safety (AAOS platform)

| Item | Effort | Notes |
| --- | --- | --- |
| `CarUxRestrictionsManager` + `CarDrivingStateManager` behind the `DrivingStateManager` seam | M | **Done (`CarUxRestrictionsManager`, PR #22, ADR-0005).** `UxRestrictionsSource` + `CarUxRestrictionsBridge` with fail-closed `UnknownSpeedPolicy`. `CarDrivingStateManager` not yet wired. |
| Car permission flow (`CAR_SPEED`, `CAR_ENERGY`, `CAR_POWERTRAIN`) with re-subscribe on grant | S–M | Today permissions are checked only once, at subscribe. |
| Restrict text input and share while driving | S | **Partial (UI restrictions done, PR #24).** `noKeyboard` disables/annotates weather search and `maxCumulativeContentItems` caps radio browsing. Share restriction still pending. |
| ADR: full AAOS app vs Car App Library vs media-only | S | State the Play position honestly: the cockpit is an OEM or sideload demo, and the radio is the Play-shaped surface. |
| ADR: telemetry repository and the `USE_CAR_TELEMETRY` flag | S | |

## M2: Design system and i18n (wave 3)

These PRs are split so they can run in parallel where files do not overlap.

| PR | Item | Effort | Order |
| --- | --- | --- | --- |
| A | Contrast fixes: Harbor light primary is 2.48:1, Northwind dark secondary is 3.72:1. Add a JVM contrast test over all 6 schemes and a dark launch window in `values-night` | S | **Contrast & test done (PR #24, ADR-0005).** Harbor light `primary` `2.48:1 → 6.29:1`, Northwind dark `secondary` `3.72:1 → 6.90:1`, enforced by `ColorContrastTest`. Dark launch window in `values-night` still pending. |
| G | Adaptive launcher icon with a monochrome layer; persist the chosen brand in DataStore | S | Can start now |
| B | Delete the dead weather theme (`WeatherRecommenderTheme`, `Type.kt`, `ThemeCycle`, `ThemePreferences`, `FirstRunThemeSettler`). Move the flyer pastel colors into `ShareWeatherFlyer.kt` | S | After #15 |
| C | Extract strings from Drive, Radio, the shell, the route timeline and the voice replies, with plurals and unit formats. Keep the English values byte-identical, because tests assert them | M | After #15 and #16 |
| D | `values-pt-rBR`, `localeConfig`, pseudolocales in debug; make the voice reply locale match TTS. ADR on the i18n scope | M | After C |
| E | TalkBack pass: `stateDescription`, headings, a live region for voice captions, merged tile descriptions; check 1.3× font scale | M | After C |
| F | Weather glanceability: use `LocalCarDimens` touch targets and icon sizes | M | After #15 |
| H | Predictive back animations and an insets polish pass | S | After C |

Wave 3 must not touch ViewModel logic, telemetry, the Room schema, Media3 service code or `CarUxRestrictionsManager`.

## M3: Quality gates

| Item | Effort | Notes |
| --- | --- | --- |
| R8 gate in CI: `assembleRelease` + `lintRelease` with a debug-signed release, plus an APK size report | S | **Partial (`assembleRelease` R8 check done, PR #21).** Unsigned `assembleRelease` exercises `proguard-rules.pro` in CI; `lintRelease` and APK size report still pending. |
| Lint baseline burn-down | M | Down from 60 → 58 (PR #28 removed 2 `UnusedResources`) → 51 entries after pruning 7 stale/unmatched entries (`GradleDependency` 2, `NewerVersionAvailable` 2, `ObsoleteSdkInt` 3 — verified via `lintDebug`). Of the remaining 51 entries, 34 are version nags (`GradleDependency` 16, `NewerVersionAvailable` 17, `AndroidGradlePluginVersion` 1), which Renovate will cover, and 17 are other/real issues (including `OldTargetApi` 1). Fix the remaining real ones, then delete the baseline. |
| Detekt, ktlint (with compose-rules) and Kover through `build-logic` convention plugins | M | The formatting commit needs a freeze window. Start Kover as report-only, then ratchet a coverage floor. |
| Roborazzi matrix: brand × light/dark × en/pt × font scale × AAOS sizes, with `verifyRoborazzi` in CI | M | Replaces `GaugeCardSnapshotTest`, which captures no image today. |
| Unit gaps: `VoiceEngines` fakes, pt-BR parser cases, `RadioPlaybackService`, `DrivingStateManager` contract | M | |
| Renovate with grouped updates, pinning the material3 alpha and the AGP/Kotlin/KSP set | S | |
| Split CI into parallel jobs and keep an aggregate `build` job, which is the required check | S–M | |
| Product flavors `demo` / `car` with per-variant Hilt modules, replacing the runtime `USE_CAR_TELEMETRY` flag | M | Shows build variants, source sets and per-variant DI |
| Turbine for Flow tests and Hilt integration tests (`@HiltAndroidTest`) | S–M | |
| Gradle configuration cache and build cache | S | Turn on in `gradle.properties` and CI; fix whatever is incompatible |
| Security hygiene: `network_security_config` (no cleartext), wire up the backup and data-extraction rules, a check for PII in logs | S | **Partial (backup rules wired).** Allowlist-only `backup_rules.xml` and `data_extraction_rules.xml` wired into `AndroidManifest.xml` (only `theme_preferences.preferences_pb` included). `network_security_config` and PII-in-logs check still pending. |

## M4: Architecture consolidation

| Item | Effort | Notes |
| --- | --- | --- |
| Rename the package `com.example.autodroid` → `io.github.yurikayel.autodroid` | S | Freeze window. Covers sources, the namespace, the Room schema directory and the ProGuard rules. |
| Move shared infrastructure out of `feature/weather` | M | The shared OkHttp/Json, dispatchers, Clock, CrashReporter and connectivity go to `core/network`, `core/common` and `core/location`. Also fix the dependency-rule violations: designsystem→dashboard, dashboard→weather location, weather→`data.preferences`. |
| ADR 0006: one error and state contract | M | `Result`/`AppError` + `UiText` across radio and navigation, and one `UiState` per screen. (ADR-0005 covers UX restrictions and WCAG contrast.) |
| Slim the hotspots | M | Move voice intents out of `DashboardViewModel`. Continue ADR 0004 for `WeatherViewModel` (524 lines) and `WeatherScreen` (610 lines). |
| Modularise in three PRs | L | First `:core:designsystem`, then the other `:core:*` modules and a pure-JVM `:domain`, then `:feature:*`. Add Konsist or a module-graph check in CI. |
| Retroactive ADRs 0007+ | S–M | Single module (superseded), the material3 alpha and `builtInKotlin=false`, fakes over mocks, the Media3 catalog. |
| Survive process death: `SavedStateHandle` in the ViewModels, plus a test that recreates them | S–M | |
| Offline-first radio: Room as the single source of truth, plus favourites | M | A classic senior interview topic |
| Optional: turn the pure-JVM `:domain` into a KMP module | M | Only if a companion app justifies it; record the reasoning in an ADR either way |

## M5: Performance and observability

| Item | Effort | Notes |
| --- | --- | --- |
| Observability core | S–M | Timber, StrictMode and LeakCanary in debug, `ReportDrawnWhen` on the first telemetry frame, `androidx.tracing` sections. |
| Lazy startup | S | `dagger.Lazy<OkHttpClient>`, and schedule WorkManager after the first frame. |
| Drive-screen recomposition | M | It recomposes whole at 10 Hz today. Fix with lambda readers, `drawWithCache` for `AmbientBackground`, a cached `VoiceOrb` morph and `derivedStateOf` for the integer speed. Use the Compose compiler reports. |
| `:baselineprofile` + `:macrobenchmark` | L | Measure startup and Drive frame timing, and publish before/after numbers in the README. |
| APK size | S | Narrow the MapLibre keep rule, add `abiFilters`, drop `material-icons-extended` (only 2 icons are used). |
| Map and Coil | M | Swap the map style in place instead of `key(darkTheme)`; set explicit Coil cache caps. |
| Optional crash reporting (ACRA or Sentry) behind `CrashReporter`, off by default | S | |

## M6: Media center, platform proof and release

| Item | Effort | Notes |
| --- | --- | --- |
| Finish the media integration | M | `automotive_app_desc.xml` (`<uses name="media"/>`), playback resumption, play-from-search, artwork, genre folders, a localized root title. |
| Voice via the system assistant (media play-from-search); the orb becomes a parked or demo feature | M | |
| Nightly AAOS AVD job (non-required) | L | Smoke tests for the Hilt graph, nav graph, `RadioPlaybackService` and Room migrations. Add a VHAL property injection recipe. |
| Release workflow | M | A `v*` tag builds a signed AAB and APK and creates a GitHub Release with generated notes. The keystore lives in secrets and the version comes from the tag. |
| `docs/THIRD_PARTY.md` and stream licensing | S | **Partial (`docs/THIRD_PARTY.md` done).** Documents SPDX licenses for `libs.versions.toml` and external services, linked from `README.md`. Contact Radio Paradise and review Nominatim/OSRM usage policies before publishing a public binary. |
| Cut v1.2.0 after M0/M1 and v2.0.0 after M2–M5 | S | **`v1.2.0` released (2026-12-28); `v1.3.0` released (2026-12-31); `v1.3.1` prepared (`versionCode = 5`, `versionName = "1.3.1"`, 412/412 tests).** `v2.0.0` pending M2–M5. |

## M7: Storytelling

| Item | Effort | Notes |
| --- | --- | --- |
| README hero | M | A GIF of parked vs moving focus mode, the 3 brands in night mode, the Media Center, and a 60–90 s video. The Roborazzi goldens double as screenshots. |
| `docs/case-study.md` | M | The problem, the driving-distraction constraints, the multi-agent wave process, the trade-offs, and the benchmark numbers. |
| Refreshed architecture diagram for the module graph | S | |
| Keep [SHOWCASE.md](SHOWCASE.md) current: every PR that adds a concept updates its row | S | |

## Deliberately skipped

- **Play internal track.** An AAOS app needs Play's automotive review, and the stream licensing is unresolved. A signed GitHub Release gives the same signal.
- **Firebase / google-services.** It adds setup friction for anyone cloning a portfolio repo.

## Suggested agent waves

| Wave | Content | Parallel-safe? |
| --- | --- | --- |
| 2.5 | M0 (the #16 fixes, merges, CI cache, telemetry lifecycle) + PRs A and G | Yes |
| 3 | M1 (platform) ‖ M2 B–F (design/i18n) | Yes, if file ownership is respected |
| 4 | M3 gates + M5 observability/startup | Mostly; formatting commit is a freeze |
| 5 | M4 rename (freeze) → core extraction → modularisation | Sequential |
| 6 | M5 benchmarks, M6, M7 | Yes |
