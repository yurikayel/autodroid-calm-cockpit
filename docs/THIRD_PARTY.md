# Third-Party Licenses and Services

AutoDroid itself is licensed under the [MIT License](../LICENSE). This document lists the primary open-source libraries declared in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) with their SPDX license identifiers, followed by external network services and media streams used at runtime.

> Versions below reflect the current version catalog and should be refreshed whenever dependencies are upgraded. Transitive dependencies inherit their upstream licenses.

## Build plugins

| Library / Plugin | Coordinates | Version | License (SPDX) |
| --- | --- | --- | --- |
| Android Gradle Plugin | `com.android.application` | `9.1.0` | `Apache-2.0` |
| Kotlin (Android, Compose, Serialization) | `org.jetbrains.kotlin.*` | `2.2.21` | `Apache-2.0` |
| KSP | `com.google.devtools.ksp` | `2.2.21-2.0.4` | `Apache-2.0` |
| Hilt Gradle Plugin | `com.google.dagger.hilt.android` | `2.57.2` | `Apache-2.0` |

## Runtime libraries

| Library | Coordinates | Version | License (SPDX) |
| --- | --- | --- | --- |
| AndroidX Core KTX | `androidx.core:core-ktx` | `1.17.0` | `Apache-2.0` |
| AndroidX Activity Compose | `androidx.activity:activity-compose` | `1.11.0` | `Apache-2.0` |
| AndroidX Lifecycle | `androidx.lifecycle:lifecycle-{runtime-ktx,runtime-compose,viewmodel-compose}` | `2.9.4` | `Apache-2.0` |
| AndroidX Navigation Compose | `androidx.navigation:navigation-compose` | `2.9.4` | `Apache-2.0` |
| Jetpack Compose BOM | `androidx.compose:compose-bom` (`ui`, `ui-tooling-preview`, `material-icons-core`, `material-icons-extended`, `material3-adaptive*`) | `2026.08.00` | `Apache-2.0` |
| Compose Material 3 | `androidx.compose.material3:material3`, `material3-adaptive-navigation-suite` | `1.5.0-alpha28` | `Apache-2.0` |
| AndroidX Graphics Shapes | `androidx.graphics:graphics-shapes` | `1.0.1` | `Apache-2.0` |
| Hilt | `com.google.dagger:hilt-android`, `hilt-android-compiler` | `2.57.2` | `Apache-2.0` |
| Hilt Navigation Compose | `androidx.hilt:hilt-navigation-compose` | `1.2.0` | `Apache-2.0` |
| kotlinx.serialization | `org.jetbrains.kotlinx:kotlinx-serialization-{core,json}` | `1.9.0` | `Apache-2.0` |
| Room | `androidx.room:room-{runtime,ktx,compiler}` | `2.7.0` | `Apache-2.0` |
| WorkManager | `androidx.work:work-runtime-ktx` | `2.10.0` | `Apache-2.0` |
| DataStore Preferences | `androidx.datastore:datastore-preferences` | `1.1.7` | `Apache-2.0` |
| Media3 | `androidx.media3:media3-{exoplayer,session}` | `1.10.1` | `Apache-2.0` |
| Retrofit | `com.squareup.retrofit2:{retrofit,converter-kotlinx-serialization}` | `2.11.0` | `Apache-2.0` |
| OkHttp | `com.squareup.okhttp3:{okhttp,logging-interceptor}` | `4.12.0` | `Apache-2.0` |
| MapLibre Compose | `org.maplibre.compose:maplibre-compose` | `0.13.0` | `BSD-3-Clause` |
| MapLibre Native Android | `org.maplibre.gl:android-sdk-opengl` | `13.0.2` | `BSD-2-Clause` |
| Coil Compose | `io.coil-kt:coil-compose` | `2.6.0` | `Apache-2.0` |

## Testing libraries

| Library | Coordinates | Version | License (SPDX) |
| --- | --- | --- | --- |
| JUnit 4 | `junit:junit` | `4.13.2` | `EPL-1.0` |
| kotlinx.coroutines Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` | `Apache-2.0` |
| Turbine | `app.cash.turbine:turbine` | `1.2.1` | `Apache-2.0` |
| MockK | `io.mockk:mockk` | `1.14.5` | `Apache-2.0` |
| Robolectric | `org.robolectric:robolectric` | `4.16` | `MIT` (copied Android sources: `Apache-2.0`) |
| AndroidX Test | `androidx.test:{core,runner}`, `androidx.test.ext:junit`, `androidx.test.espresso:espresso-core` | `1.7.0` / `1.3.0` / `3.7.0` | `Apache-2.0` |
| OkHttp MockWebServer | `com.squareup.okhttp3:mockwebserver` | `4.12.0` | `Apache-2.0` |
| Room Testing | `androidx.room:room-testing` | `2.7.0` | `Apache-2.0` |
| WorkManager Testing | `androidx.work:work-testing` | `2.10.0` | `Apache-2.0` |
| Compose UI Test | `androidx.compose.ui:ui-test-{junit4,manifest}` | BOM `2026.08.00` | `Apache-2.0` |

## External services and media streams

All runtime endpoints use HTTPS. Usage terms belong to each provider; review them before distributing a public binary.

| Service | Usage | Notes |
| --- | --- | --- |
| Open-Meteo (`api`, `geocoding-api`, `marine-api`) | Weather forecasts, geocoding, marine data | Check Open-Meteo terms for commercial/high-volume use. |
| Nominatim (`nominatim.openstreetmap.org`) | Reverse geocoding / place lookup | Subject to the [Nominatim usage policy](https://operations.osmfoundation.org/policies/nominatim/); sends an identifying `User-Agent`. |
| OSRM (`router.project-osrm.org`) | Demo route calculation | Public demo server; review usage limits before production distribution. |
| OpenFreeMap (`tiles.openfreemap.org`) | Liberty and Dark vector map styles | MapLibre tiles and style attribution apply. |
| Wikipedia (`en.wikipedia.org`) | Location summaries and article links | MediaWiki API / CC BY-SA content terms apply. |
| Radio Paradise (`stream.radioparadise.com`) | Six curated demonstration radio streams | Broadcaster owns the stream content; obtain permission before public binary distribution. |
| FluxFM Chillhop (`streams.fluxfm.de`) | Demonstration radio stream | Broadcaster owns the stream content; check terms before public binary distribution. |
