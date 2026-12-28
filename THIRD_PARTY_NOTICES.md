# Third-Party Notices

Harbor (`com.harbor.tv`) is licensed under the GNU General Public License
v3.0 (see [LICENSE](LICENSE)). This file attributes the third-party
software and assets it builds on or ships with.

## Runtime dependencies (shipped in the APK)

| Component | Version | License | Source |
|---|---|---|---|
| NextLib Media3 Extensions (`io.github.anilbeesetti:nextlib-media3ext`) | 1.11.1-0.19.0 | GPL-3.0 | https://github.com/anilbeesetti/nextlib |
| AndroidX Media3 (`exoplayer`, `exoplayer-hls`, `exoplayer-dash`, `exoplayer-smoothstreaming`, `exoplayer-rtsp`, `datasource-okhttp`, `ui`, `ui-compose`, `common`) | 1.11.1 | Apache-2.0 | https://github.com/androidx/media |
| Jetpack Compose BOM + UI, Foundation, Material3, Material Icons Extended | BOM 2026.11.01 / icons 1.7.8 | Apache-2.0 | https://github.com/androidx/androidx |
| Compose for TV (`tv-material`) | 1.1.0 | Apache-2.0 | https://github.com/androidx/androidx |
| Activity Compose, Lifecycle, DataStore, DocumentFile | various (see `gradle/libs.versions.toml`) | Apache-2.0 | https://github.com/androidx/androidx |
| Room (`runtime`, `ktx`) | 2.8.5 | Apache-2.0 | https://github.com/androidx/androidx |
| kotlinx.coroutines (android) | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| kotlinx.serialization (json) | 1.13.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.serialization |
| OkHttp | 5.5.1 | Apache-2.0 | https://github.com/square/okhttp |
| Ktor (server-core, server-cio) | 3.6.1 | Apache-2.0 | https://github.com/ktorio/ktor |
| SMBJ | 0.15.0 | Apache-2.0 | https://github.com/hierynomus/smbj |
| JNA (`net.java.dev.jna:jna`) | 5.19.1 | Apache-2.0 or LGPL-2.1+ | https://github.com/java-native-access/jna |
| Coil 3 (`coil-compose`, `coil-network-okhttp`) | 3.6.3 | Apache-2.0 | https://github.com/coil-kt/coil |
| ZXing Core (QR rendering) | 3.5.3 | Apache-2.0 | https://github.com/zxing/zxing |

Apache-2.0 components are used under the Apache License 2.0
(https://www.apache.org/licenses/LICENSE-2.0); all are one-way compatible
with Harbor's GPL-3.0. FFmpeg audio decoding reaches the APK through
NextLib's GPL-3.0 build (see https://www.ffmpeg.org/legal.html).

## Build tooling (not shipped)

Android Gradle Plugin 9.5.2, Kotlin 2.3.20 + Compose/Serialization plugins,
KSP 2.3.14, Gradle 9.9.2 wrapper — all Apache-2.0. Test-only: JUnit
4.13.2 (EPL-1.0), `room-testing`, Compose `ui-tooling` — never shipped.

## Data services (not shipped, user-configured)

- Metadata from [The Movie Database (TMDB)](https://www.themoviedb.com/)
  via a user-supplied API key. This product uses the TMDB API but is not
  endorsed or certified by TMDB.

## Bundled assets — ⚠️ provenance unconfirmed

- `app/src/main/res/font/sbs_sans_regular.ttf`,
  `app/src/main/res/font/sbs_sans_bold.ttf` — distributor: confirm you hold
  redistribution rights for these font files before publishing binaries.
