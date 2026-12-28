# 0005. Platform UX restrictions seam, lifecycle sharing, and WCAG AA enforcement

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

AutoDroid runs both as a simulated cockpit demo on phones/emulators and as an Android
Automotive OS (AAOS) app targeting real head units where `android.car` is provided at
runtime (`uses-library android:required="false"`).

Three gaps needed explicit architectural rules before cutting `v1.2.0`:

1. **Direct `android.car` coupling and unsafe fallbacks.** `DrivingStateManager` had to
   consume `CarUxRestrictionsManager` (`isRequiresDistractionOptimization`,
   `UX_RESTRICTIONS_NO_KEYBOARD`, `maxCumulativeContentItems`) without breaking JVM unit
   tests or crashing on devices where `android.car` is absent, disconnected, or denied.
   At the same time, missing telemetry or platform errors must never relax driving
   safety on automotive hardware.
2. **Stacked `WhileSubscribed` stop timeouts.** `DrivingStateManager` exposes two
   downstream `StateFlow`s (`uxRestrictions` and `isDriving`), each using
   `SharingStarted.WhileSubscribed(5_000)`. Using another 5-second timeout on the shared
   upstream `platformRestrictions` flow would delay unregistering the
   `CarUxRestrictionsManager` listener for ~10 seconds after the UI goes to background.
3. **Unenforced brand contrast ratios.** Two of the six Material 3 schemes failed
   WCAG 2.1 AA thresholds: Harbor light `primary` (`#00B0F0` vs white `onPrimary`,
   2.48:1) and Northwind dark `secondary` (`#D22630` vs `#0B0F14` `surface`, 3.72:1).
   Without an automated test, future palette edits could regress cockpit readability.

## Decision

### 1. `UxRestrictionsSource` seam, `CarUxRestrictionsBridge`, and fail-closed policy

- `core.automotive.UxRestrictionsSource` defines a pure-JVM interface emitting
  `Flow<UxRestrictionsSnapshot?>`, with `UnavailableUxRestrictionsSource` as the no-op
  default. `UxRestrictionsSnapshot` mirrors `requiresDistractionOptimization`,
  `noKeyboard`, and `maxCumulativeContentItems` without referencing `android.car` types.
- `data.telemetry.CarUxRestrictionsSource` adapts the platform API via a private
  `CarUxRestrictionsBridge` object — the single class that touches `CarUxRestrictions*`.
  It registers the listener before reading `currentCarUxRestrictions` (avoiding missed
  transitions), guards unregistration with a token, and converts `LinkageError` or
  `RuntimeException` into a `null` emission instead of throwing.
- `DrivingStateManager.resolveIsDriving` stays fail-closed:
  - `requiresDistractionOptimization == true` forces driving mode even at 0 km/h.
  - When platform restrictions are `null` or unrestricted, the 5 km/h speed threshold and
    `UnknownSpeedPolicy` remain in effect (`TREAT_AS_DRIVING` whenever
    `isAutomotiveDevice || usesCarTelemetry`; `TREAT_AS_PARKED` only for the simulated
    phone demo).
- UI consumers surface the platform restrictions directly: `WeatherViewModel` and
  `CustomSearchBar` disable text input and show supporting copy when `noKeyboard` or
  driving restrictions apply; `LimitBrowsingWhileDrivingUseCase` and `RadioScreen` cap
  browseable lists using `maxCumulativeContentItems` (falling back to
  `MAX_ITEMS_WHILE_DRIVING` when negative/unlimited).

### 2. Single stop timeout across upstream and downstream flows

- `platformRestrictions` uses `SharingStarted.WhileSubscribed(0L)`.
- Downstream `uxRestrictions` and `isDriving` each use
  `SharingStarted.WhileSubscribed(5_000L)`.

Because the downstream flows already apply the 5-second grace window across rotation and
brief navigation transitions, keeping the upstream timeout at `0L` ensures the
`CarUxRestrictionsManager` listener unregisters immediately once both downstream flows
become idle — without doubling the timeout to 10 seconds.

### 3. Automated WCAG 2.1 AA contrast gate

- `core.designsystem.ColorContrastTest` runs on the JVM across all 6 schemes
  (`Brand` × light/dark), asserting `>= 4.5:1` for text/foreground pairs and `>= 3.0:1`
  for `outline` UI boundary pairs.
- Brand colors were adjusted to pass while keeping each brand's hue:
  - **Harbor light `primary`:** `#00B0F0` → `#00678F` (on white `onPrimary`: `2.48:1` →
    `6.29:1`; on `#F6FAFD` `surface`: `2.36:1` → `6.00:1`).
  - **Northwind dark `secondary`:** `#D22630` → `#FF6B63` with `onSecondary = #410004`
    (on `#0B0F14` `surface`: `3.72:1` → `6.90:1`; `onSecondary/secondary`: `5.17:1` →
    `6.14:1`).

## Consequences

- `DrivingStateManager`, `CarUxRestrictionsSource`, `LimitBrowsingWhileDrivingUseCase`,
  and all 6 Material 3 color schemes are verified by fast JVM unit tests without an
  AAOS runtime.
- Platform listener unregistration stays bounded at 5 seconds after UI detachment instead
  of stacking timeouts.
- Any future color change that drops below WCAG 2.1 AA fails CI in `testDebugUnitTest`.
- `CarDrivingStateManager` and runtime permission re-subscription (`CAR_SPEED`,
  `CAR_ENERGY`, `CAR_POWERTRAIN`) remain separate follow-ups tracked in `docs/ROADMAP.md`.
