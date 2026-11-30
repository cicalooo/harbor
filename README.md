<p align="center">
  <img src="harbor-logo.png" height="256" alt="Harbor">
</p>

# Harbor

**Harbor** (`com.harbor.tv`) is a native Android TV / Google TV media player designed for local and LAN video libraries. Built with Kotlin, Jetpack Compose for TV (`androidx.tv`), AndroidX Media3, and NextLib FFmpeg audio extensions, it streams directly from UPnP/DLNA servers (such as [Beacon](https://github.com/cicalooo/beacon)), SMB/CIFS shares, and USB or Storage Access Framework (SAF) folders with remote-first navigation and broadcast-grade subtitles.

---

## Key Features

- **Two-Pane Files & Sources Browser with Library Isolation**:
  - Dedicated two-pane **Files & Sources** workspace (sources rail on the left, live folder explorer on the right) supporting **UPnP/DLNA** (`SsdpDiscoveryClient`, `ContentDirectoryClient`), **SMB/CIFS** (`SmbClientManager`, `SmbDataSource`), and **USB / SAF** folders.
  - Compact File Browser layouts (**List**, **Details**, **Tiles**) paired with throttled, disk-cached static video thumbnails (`VideoThumbnailFetcher`) for unscraped files.
  - **Scraped-Only Library Isolation**: casually browsing or playing folders does not clutter `Home`, `Movies`, `TV Shows`, or Smart Lists; only marked folders with TMDB metadata appear in library views.
  - **Wake-on-LAN (`WakeOnLanClient`)**: optional MAC address support per source with automatic UDP magic-packet wake and 30-second reachability retry when browsing or starting playback against a sleeping NAS/server.
- **Content-Aware Folder Marking, TMDB Scraping & Hold Action Menus**:
  - Per-folder classification (`Films`, `TV Shows`, or `Auto-Sort`) via **Files & Sources** (Folder Hold Menu or header **Mark** button) and **Settings → Library & Folders**, plus SMB **Pin as Source** (mounts a subfolder directly in the Sources rail) and direct SMB **Rename / Delete** (with DB fingerprint synchronization).
  - Tailored scanning rules: flat directory indexing for UPnP `Films`, recursive show-subdirectory indexing (`Show / Episode` and `Show / Season / Episode`) for `TV Shows`, and filename-based heuristic sorting for `Auto-Sort`.
  - Automated metadata lookup via The Movie Database (TMDB v3 API key or v4 Bearer token) for posters, backdrops, ratings, genres, cast, and episode stills, including yearless fallback queries and live progress updates.
  - **Hold Action Menus (`Hold OK`)**: Long-pressing OK anywhere in Library screens, Playlists, or Files & Sources opens a D-pad-guarded action sheet supporting interactive **Rescrape (Match Title...)** search, **Rename** (with a backend rescrape-lock flag), **Remove from Library** (excluding items from future scans, recoverable in Settings), and **TMDB Account QR Sign-In & Ratings** (`0.5`–`10.0`) with optional rating badges (`Off` / `TMDB` / `My Rating` / `Both`) on library cards.
- **Hardware-Accelerated TV Playback Engine & Persistent In-App PiP**:
  - Dedicated `SURFACE_TYPE_SURFACE_VIEW` video rendering via Media3 `1.11.1` paired with NextLib (`1.11.1-0.19.0`) FFmpeg audio decoding (`DecoderMode.HARDWARE` video + `DecoderMode.AUTO` audio with fallback).
  - Active playback holds `WAKE_LOCK` / `C.WAKE_MODE_NETWORK` and window `FLAG_KEEP_SCREEN_ON`, respects `Media Default` audio and `Forced Only` subtitle defaults (`TrackSelectionPolicy`), and supports contextual `Previous` / `Next` queue skipping.
  - **Persistent In-App PiP**: pressing **Back** during playback minimizes the live `PlayerSurface` into a floating `320×180dp` corner PiP while browsing `Home` and library screens; **Back** from `Home` or selecting the rail **Now Playing** icon expands it back to fullscreen and the OSD **Stop** button ends playback cleanly.
  - **Live Buffer Health Sparkline & Hybrid Codec Resilience**: Codec Nerd Stats includes a real-time SMB/HTTP throughput & buffer sparkline (`BufferHealthTracker`), live eARC passthrough vs PCM output status, and hardware/software decoder telemetry, while `VideoFormatSanitizer` + `HarborExtractorsFactory` sanitize mis-tagged AV1 `av1C` Dolby Vision MKV headers and fall back automatically to HDR10/HDR10+/SDR base layers if DV stalls before the first frame (skipping DV Profile 5).
  - Runtime-switchable HDMI eARC bitstream passthrough, Night Mode late-night DRC (`1..8` channels), Auto Frame Rate (AFR) `1x`–`5x` cadence matching (without down-converting below content FPS), live audio/subtitle delay adjustment with one-click reset, Kodi-style additive step seeking, and HDR-safe dimmed OSD mode.
- **SBS-Style Broadcast Subtitles**:
  - Defaults to **SBS Yellow** (`#FFE600` SDR / `#B8A81A` HDR-safe), **SBS Broadcast Sans** (`sbs_sans_regular.ttf` / `sbs_sans_bold.ttf`), black outline edge, `24 sp` size, `75%` background opacity, embedded style override, and hyphenated BCP-47 sidecar subtitle flags (e.g. `.en-sdh.srt`, `.eng-forced.srt`, `.pt-br.srt`).
- **TV-First Navigation, Web Config & Backups**:
  - Fixed `60.dp` icon-only left navigation rail with bottom Exit button, **Hold Back (`500ms`)** rail focus / app exit, PiP media key forwarding (`KEYCODE_MEDIA_*`), and automatic focus recovery during async folder loads.
  - **On-Demand Web Config**: `Settings → Web Config` starts a local Ktor server (`ports 8080–8089`) secured by a `SecureRandom` 6-digit PIN (constant-time check, failed-attempt rate limiting, and same-origin `POST` verification) with a scannable QR code (`QrCodeView`) to enter TMDB keys, SMB shares/MACs, UPnP URLs, and playlists from a phone or laptop browser.
  - **Home**, **Movies** (sanitized FTS4 + LIKE title search across scraped/custom titles, full genre/year filters, 4 view modes, 4 sort orders), **TV Shows** (series grid + per-season tabs), **Playlists**, and atomic `VACUUM INTO` SQLite `.db` backup & validated rollback-safe restore to USB/SAF or SMB (with live UI refresh).

---
## Screenshots

| Home | Movies library |
|---|---|
| ![Home: full-width hero spotlight banner with status eyebrow, format badges and playback actions above a recently-added backdrop strip](docs/screenshots/1.png) | ![Movies library: header with search, sort, view-mode and scrape controls, genre filter chips, and 2:3 poster cards with format badges and watched indicators](docs/screenshots/2.png) |
| Hero spotlight with Play Now / Details actions and a 16:9 recently-added strip; icon rail on the left. | Poster grid with genre/year filters; title and year under each card. |

| Season view | Files & Sources |
|---|---|
| ![Season view: back-navigation pill and season selector, view-mode toggle, and 16:9 cards with resolution badges, runtime overlays and year/codec lines](docs/screenshots/3.png) | ![Files and Sources: grouped sources rail beside a folder explorer with content-type badges, item counts, and header actions](docs/screenshots/4.png) |
| Wide-grid cards with resolution and runtime overlays; focus ring on the selected card. | Two-pane browser: UPnP/SMB/USB source groups plus Add/Manage; explorer with Mark/Scrape actions and view switcher. |

| Web Config |
|---|
| ![Web Config: settings category list with a detail pane showing a scannable QR code, LAN URL, session PIN and server status](docs/screenshots/5.png) |
| Phone-friendly setup via QR/URL/PIN (secrets redacted here); server auto-stops on leaving the screen. |

## Tech Stack

| Component | Version / Detail |
|---|---|
| Android SDK | `minSdk = 28` · `targetSdk = 35` · `compileSdk = 37` (`compileSdkMinor = 2`) |
| Toolchain | AGP `9.5.2` · Kotlin `2.3.20` · KSP `2.3.14` · Java 17 bytecode target |
| TV & Compose UI | Compose BOM `2026.11.01` · `tv-material:1.1.0` · `tv-foundation:1.0.0` |
| Playback & Codecs | AndroidX Media3 `1.11.1` · NextLib Media3Ext `1.11.1-0.19.0` |
| Persistence | Room `2.8.5` (SQLite + FTS4, **schema v5**) · DataStore Preferences `1.3.0` |
| Networking, Web & Images | OkHttp `5.5.1` · Ktor Client & CIO Server `3.6.1` · SMBJ `0.15.0` · Coil `3.6.3` · ZXing Core `3.5.3` |
| Serialization | `kotlinx-serialization-json:1.13.0` |

---

## Quick Start

Run the unit test suite and build the release APK sequentially (see [Build & Deploy Guide](docs/BUILD_AND_DEPLOY.md) for why sequential execution is required with Room schema export):

```bash
./gradlew testDebugUnitTest --no-daemon && ./gradlew assembleRelease --no-daemon
```

Install onto an Android TV / Google TV over Wireless ADB and run ART ahead-of-time compilation for optimal Compose TV responsiveness:

```bash
adb connect <TV_IP>:5555
adb -s <TV_IP>:5555 install -r app/build/outputs/apk/release/app-release.apk
adb -s <TV_IP>:5555 shell cmd package compile -m speed -f com.harbor.tv
adb -s <TV_IP>:5555 shell am start -n com.harbor.tv/.MainActivity
```

---

## Documentation

- [User Guide](docs/USER_GUIDE.md) — Icon sidebar & Hold-Back navigation, Hold Action Menus, Files & Sources browser, Wake-on-LAN, TMDB scraping & QR account ratings, persistent PiP & remote controls, Web Config QR setup, and backups.
- [Architecture](docs/ARCHITECTURE.md) — Package layout, `HarborDatabase` v5 schema & fingerprinting, UPnP/SMB/USB + WoL pipeline, TMDB ratings/rescrape lock, Media3 + NextLib playback & PiP engine, AV1/DV format sanitization, Web Config server, and TV UI focus/dialog guards.
- [Build & Deploy Guide](docs/BUILD_AND_DEPLOY.md) — SDK setup, sequential Gradle/KSP build notes, Wireless ADB deployment, release signing (`harbor.keystore`), all 24 test suites (77 tests), and troubleshooting.

---

## License

Copyright (C) 2026 Harbor contributors.

Harbor is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, version 3. See [LICENSE](LICENSE) for the full text. Third-party components, data services, and bundled assets are attributed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
