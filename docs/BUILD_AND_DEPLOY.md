# Build, Test, & Deploy Guide

This guide covers building Harbor (`com.harbor.tv`), running unit and live integration tests, sideloading release builds onto Android TV / Google TV devices, and troubleshooting common issues.

---

## 1. Prerequisites

- **JDK 17 or newer** (tested with OpenJDK 21; Gradle compiles with `jvmTarget = JVM_17`).
- **Android SDK** configured in `local.properties` (`sdk.dir=/path/to/Android/Sdk`), including:
  - `compileSdk = 37` (`compileSdkMinor = 2`) / `targetSdk = 35` / `minSdk = 28`
- **Android Platform Tools (`adb`)** for Wireless or USB debugging deployment to your TV.

---

## 2. Building & Testing

Gradle configuration is managed via the wrapper (`gradle-wrapper.properties` using Gradle `9.9.2`) and `gradle/libs.versions.toml`.

### Run Unit Tests

```bash
./gradlew testDebugUnitTest --no-daemon
```

### Build APKs

```bash
# Optimized release APK (R8 minification + resource shrinking enabled)
./gradlew assembleRelease --no-daemon

# Unminified debug APK
./gradlew assembleDebug --no-daemon
```

Release output path: `app/build/outputs/apk/release/app-release.apk`.

> **Important: Sequential `testDebugUnitTest` + `assembleRelease` Build Rule**  
> `app/build.gradle.kts` enables Room schema export (`ksp { arg("room.schemaLocation", "$projectDir/schemas") }`). Running `testDebugUnitTest` and `assembleRelease` in the same Gradle invocation lets `:app:kspDebugKotlin` and `:app:kspReleaseKotlin` run concurrently and race while reading/writing `app/schemas/com.harbor.tv.data.db.HarborDatabase/<version>.json`, causing a `JsonDecodingException: Expected start of the object '{', but had 'EOF'`.  
>
> Always run them sequentially:
> ```bash
> ./gradlew testDebugUnitTest --no-daemon && ./gradlew assembleRelease --no-daemon
> ```

GitHub runs the same two steps on every push (`.github/workflows/tests.yml`), but stops before the signed APK: `harbor.keystore` isn't in the repo, and a release signed with another key couldn't update installed copies.

---

## 3. Deploying to Android TV / Google TV

Release builds are strongly recommended over debug builds for real TV hardware: R8 optimization (`isMinifyEnabled = true`, `isShrinkResources = true`) paired with ART AOT compilation eliminates Compose TV frame drops on mid-range TV SoCs.

### 1. Enable ADB on the TV
On your Android TV / Google TV:
1. Open **Settings → System → About** and tap **Android TV OS build** 7 times to unlock Developer Options.
2. Open **Settings → System → Developer options** and enable **USB debugging** / **Wireless debugging** (or Network ADB).
3. Find the TV's LAN IP address and approve the RSA authorization prompt on the TV screen on first connection.

### 2. Install, AOT-Compile, and Launch

```bash
TV_ADDR="192.0.2.20:5555"

adb connect "$TV_ADDR"
adb -s "$TV_ADDR" install -r app/build/outputs/apk/release/app-release.apk
adb -s "$TV_ADDR" shell cmd package compile -m speed -f com.harbor.tv
adb -s "$TV_ADDR" logcat -c
adb -s "$TV_ADDR" shell am force-stop com.harbor.tv
adb -s "$TV_ADDR" shell am start -n com.harbor.tv/.MainActivity
```

### 3. Verify Runtime Health

```bash
adb -s "$TV_ADDR" shell pidof com.harbor.tv
adb -s "$TV_ADDR" logcat -d -s AndroidRuntime:E

# The last crash, kept across restarts (also under Settings > About)
adb -s "$TV_ADDR" shell cat /sdcard/Android/data/com.harbor.tv/files/last-crash.txt
```

A healthy startup returns a non-empty PID and zero `AndroidRuntime` fatal exceptions.

---

## 4. Release Signing Note

In `app/build.gradle.kts`, `buildTypes.release` uses `signingConfig = signingConfigs.getByName("debug")`, which points `signingConfigs.debug` at a project-local `harbor.keystore` (gitignored via `*.keystore`) when present so local updates installed over ADB (`adb install -r`) preserve the user's Room database (`harbor.db`, TMDB-scraped metadata, playback positions, marked folders, exclusions) and DataStore preferences (`harbor_settings`).

If you switch to a dedicated production release keystore:
1. Export a database backup first via **Settings → Storage & Backup → Export Database to USB / Local** (or SMB).
2. Update `signingConfig` in `app/build.gradle.kts` (avoid committing keystore secrets).
3. Uninstall the debug-signed package (`adb uninstall com.harbor.tv`), install the production-signed APK, and restore your `.db` backup.

---

## 5. Test Suite Overview

Unit tests live under `app/src/test/java/com/harbor/tv/` (41 suites, 153 unit tests):

| Test Class | Coverage |
|---|---|
| `data/db/FtsQuerySanitizerTest.kt` | FTS4 punctuation/operator sanitization and SQL `LIKE` wildcard escaping |
| `data/db/HarborMigrationTest.kt` | Replays every Room migration from each exported schema (v1–v7) on desktop SQLite and checks the result matches the current schema exactly |
| `data/fingerprint/MediaFingerprintTest.kt` | Deterministic SHA-256 fingerprints across UPnP/SMB/USB titles and paths, preserving `.1x01`/`.2024` non-extension suffixes |
| `data/sync/SyncRecordsTest.kt` | First sync, joining TVs, newest-history-wins conflicts, playlist deletion, and dropping values from other versions |
| `data/settings/SubtitleColorPresetTest.kt` | SDR and HDR-safe subtitle color presets and defaults (`SubtitleColorPreset.YELLOW`) |
| `metadata/FilenameParserTest.kt` | 4K DV movies, Beacon `Dark Matter` / `MobLand` episodes, multi-episode patterns, joined `1080pWEBRip` tokens, numeric episode titles, future title years (`2049`) |
| `metadata/TmdbScraperLogicTest.kt` | `mergePreservedFields` custom title lock & rating preservation across rescrapes, polymorphic `/account_states` `rated` parsing, `0.5`–`10.0` step snapping |
| `player/AdditiveSeekControllerTest.kt` | Escalating `+10s → +30s → +1m → +3m → +5m` step progression and direction reversal reset |
| `player/ChannelMixerTest.kt` | Output layouts for mono to 7.1, no overload, broadcast balance, 6.1 back channel, levels, kept distance between quiet and loud, Night Mode balance and switch-off, limiter |
| `player/AudioMixProcessorTest.kt` | Channel folding on PCM buffers, bit-exact stereo, when a change needs a restart, Night Mode switched off during playback |
| `player/AudioOutputsTest.kt` | Automatic and chosen outputs, optical and ARC that Android doesn't list, unplugged USB, channel limits, row texts |
| `data/settings/AudioOutputProfileTest.kt` | A mix kept for each output, damaged or older values, outputs that can be chosen, where passthrough counts, cycling through every value |
| `player/AutoFrameRateControllerTest.kt` | AFR cadence selection (`25fps` on `24/60Hz` panel picks `60Hz`, `23.976fps` prefers exact fractional match, `25fps` -> `50Hz`) |
| `player/BufferHealthTrackerTest.kt` | Transfer byte tracking, Mbps window rate calculation, peak Mbps, and sparkline history resets |
| `player/CodecStatsResolverTest.kt` | Resolution/aspect labels, HDR10+ hybrid profile detection, and hardware/software decoder stats resolution |
| `player/TrackRulePrecedenceTest.kt` | Scoped per-show / per-item audio, subtitle, and sync offset override precedence |
| `player/TrackSelectionPolicyTest.kt` | `Media Default` audio vs forced-only subtitle flag configuration (`SELECTION_FLAG_DEFAULT` suppression) and sidecar forced flags |
| `player/VideoAspectCalculatorTest.kt` | Display Aspect Ratio (`FIT`, `FILL`, `STRETCH`, `ORIGINAL`) across fullscreen and `320×180` PiP containers |
| `player/VideoFormatSanitizerTest.kt` | ISO/AV1 `av1C` detection, `dvhe.08.*` → `dav1.10.*` normalization on AV1 streams, 4K vs 8K levels, and DV base-layer stripping |
| `sources/SourceRepositoryBrowseTest.kt` | Confirms casual folder browsing (`persistToLibrary = false`) does not insert unscraped items into `media_items` while keeping `USB` URI handling safe |
| `sources/WakeOnLanClientTest.kt` | MAC address normalization (`:`, `-`, `.`, raw hex) and 102-byte magic packet payload construction |
| `sources/smb/SmbPathUtilsTest.kt` | SMB filename validation (`validateSmbEntryName`), slash-safe URI build/parse round-trips, sibling relative path construction, and folder prefix path rewriting |
| `sources/upnp/ContentDirectoryPagingTest.kt` | UPnP `browseAll` keeps paging past a page that holds only photos/music, so later videos are not lost |
| `sources/upnp/UpnpXmlParserTest.kt` | DIDL-Lite container/video XML parsing, thumbnails, and subtitle `<res>` elements |
| `sources/upnp/LiveBeaconIntegrationTest.kt` | Probes `http://192.0.2.10:8322/`, browses root + first container, and checks HTTP `Range: bytes=0-1023` streaming (`200`/`206`). Automatically skipped via `assumeTrue` when Beacon is unreachable. |
| `sources/usb/UsbStorageBrowserSidecarTest.kt` | Video extension filtering, percent-encoded `file://` path resolution, and sibling/subfolder/hyphenated BCP-47 sidecar subtitle matching (`.en-sdh.srt`, `.pt-br.srt`) on USB & SAF paths |
| `ui/NavigationPolicyTest.kt` | Root `resolveRootShortBack` / `resolveRootHoldBack` rules across `Home`, non-Home content, rail focus, exit hint, and PiP expansion |
| `ui/HomeRecentTest.kt` | Home "Recently Added" mixes movies with one card per series (never single episodes), newest first; `1x03`-style episode tags |
| `ui/SourcesFocusMemoryTest.kt` | Subfolder parent→child focus restoration key lookup and `pendingRestoreNodeId` precedence |
| `ui/components/FileBrowserHelpersTest.kt` | `FileBrowserViewMode` parsing (`FILE_LIST` / `FILE_DETAILS` / `FILE_TILES` + legacy `ViewMode` fallback) and file size formatting |
| `ui/components/FocusNavigationTest.kt` | Fixed-column `computeGridEdgeFlags` edge clamping and `DialogSelectKeyGate` long-press release guard |
| `webconfig/WebConfigHtmlTest.kt` | Verifies `WebConfigServer.renderConfigHtml` endpoints (`/tmdb`, `/smb`, `/upnp`, `/playlist`), PIN propagation, and HTML escaping |

---

## 6. Troubleshooting

- **UPnP server not found by SSDP scan**: Ensure `CHANGE_WIFI_MULTICAST_STATE` / LAN multicast is allowed on the router, or add the server directly via **Files & Sources → + Add → UPnP URL** (or **Settings → Web Config**).
- **Cleartext LAN HTTP streams & Web Config**: `app/src/main/res/xml/network_security_config.xml` sets `cleartextTrafficPermitted="true"` so local UPnP servers and the on-demand LAN Web Config server (`http://<tv-ip>:8080..8089/?token=<pin>`) work over plain `http://`.
- **Sleeping NAS / Wake-on-LAN**: Add the server's MAC address in the SMB/UPnP source settings (`macAddress`); Harbor sends UDP magic packets (`255.255.255.255` + subnet broadcast on ports `9`/`7`) and retries for up to 30 seconds on reachability failures.
- **Unscraped media appearing in Library from older builds**: Run **Settings → Library → Clean Unscraped Cache** to purge leftover unscraped `media_items` rows via `deleteUnscrapedOrphans()`.
- **AV1 4K hybrid HDR10 + Dolby Vision playback**: `HarborExtractorsFactory` / `VideoFormatSanitizer` rewrite mismatched `dvhe.08.*` container metadata on `av1C` streams and fall back automatically to the hardware `video/av01` HDR10/HDR10+ base layer after 4.5s if DV decoding stalls before the first frame.
- **TV Shows not grouping or scraping**: Verify the root TV folder on your source is marked as **TV Shows** (not **Films**) in **Files & Sources → Mark** and run **Settings → Library → Scan & Scrape All Library Folders**.
- **Room Schema Changes**: Always increment `@Database(version = ...)` in `HarborDatabase.kt` and supply an explicit `Migration(old, new)` (following `MIGRATION_1_2` through `MIGRATION_6_7`) so existing user libraries and TMDB keys remain intact.
