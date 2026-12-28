# Harbor Architecture

Harbor is structured as a single-module Android TV Jetpack Compose application (`app/`) centered around `HarborApplication` service singletons, a Room SQLite + FTS4 persistence layer keyed by content fingerprints, and a Media3 + NextLib playback pipeline.

### Tech Stack

| Component | Version / Detail |
|---|---|
| Android SDK | `minSdk = 28` · `targetSdk = 35` · `compileSdk = 37` (`compileSdkMinor = 2`) |
| Toolchain | AGP `9.5.2` · Kotlin `2.3.20` · KSP `2.3.14` · Java 17 bytecode target |
| TV & Compose UI | Compose BOM `2026.11.01` · `tv-material:1.1.0` |
| Playback & Codecs | AndroidX Media3 `1.11.1` · NextLib Media3Ext `1.11.1-0.19.0` |
| Persistence | Room `2.8.5` (SQLite + FTS4, schema v7) · DataStore Preferences `1.3.0` |
| Networking, Web & Images | OkHttp `5.5.1` · Ktor CIO Server `3.6.1` · SMBJ `0.15.0` · Coil `3.6.3` · ZXing Core `3.5.3` |
| Serialization | `kotlinx-serialization-json:1.13.0` |

---

## 1. Package Layout

```text
app/src/main/java/com/harbor/tv/
├── HarborApplication.kt          # Application singletons & Coil ImageLoader (video_thumbs + HTTP)
├── CrashLog.kt                   # Saves the last crash for Settings > About
├── MainActivity.kt               # Single-activity TV entry point (Compose setContent)
├── cast/                         # Service descriptions are in app/src/main/assets/dlna/
│   ├── DlnaReceiver.kt           # Runs the receiver: HTTP server, SSDP search replies and announcements
│   └── DlnaRenderer.kt           # DLNA actions, stream detection, events to phones; no Android UI, so it is unit tested
├── data/
│   ├── backup/
│   │   └── DatabaseBackupManager.kt   # Atomic VACUUM INTO export + validated rollback-safe restore (SAF & SMB)
│   ├── db/
│   │   ├── Entities.kt           # Room entities, ViewMode, FileBrowserViewMode, SortOrder
│   │   ├── Daos.kt               # Flow/suspend queries, sanitized FTS4+LIKE search, atomic view prefs
│   │   └── HarborDatabase.kt     # RoomDatabase (v7), MIGRATION_1_2..6_7, live dbEpoch StateFlow
│   ├── fingerprint/
│   │   └── MediaFingerprint.kt   # Deterministic SHA-256 identity across UPnP/SMB/USB
│   ├── settings/
│   │   └── SettingsRepository.kt # DataStore Preferences (IOException-safe), AppSettings, allow-list of synced settings
│   └── sync/
│       ├── BeaconSync.kt         # Sync between TVs: when to sync, applying changes, sync_base bookkeeping
│       ├── BeaconSyncClient.kt   # HTTP client for Beacon's /admin/api/sync
│       └── SyncRecords.kt        # Record formats & planSync, the pure three-way merge
├── metadata/
│   ├── FilenameParser.kt         # Release title, plausible year, SxxExx, codec, resolution, HDR parser
│   └── TmdbScraper.kt            # OkHttp TMDB v3/v4 client, bounded showCache, 429 retry, QR auth & ratings
├── player/
│   ├── AdditiveSeekController.kt # Monotonic-clock Kodi-style escalating step seek state machine
│   ├── AudioDelayProcessor.kt    # Thread-safe 16/24/32-bit & float PCM audio sink delay AudioProcessor
│   ├── AudioMixProcessor.kt      # Media3 AudioProcessor around ChannelMixer; tells when the sound must restart
│   ├── AudioOutputs.kt           # The audio output to mix for: chosen or found, listed by Android or not
│   ├── AutoFrameRateController.kt# Display.Mode 1x-5x cadence matcher (no down-convert) + Surface.setFrameRate
│   ├── BufferHealthTracker.kt    # SMB/HTTP TransferListener bitrate & rolling sparkline sampler
│   ├── ChannelMixer.kt           # Mono to 7.1 mix matrix, linked Night Mode compressor and peak limiter
│   ├── Chapters.kt               # Chapter marks from MKV/MP4 track metadata, and where an intro ends
│   ├── CodecStatsResolver.kt     # HW/SW MediaCodec, HDR10+ hybrid, FPS & eARC output stats resolver
│   ├── DolbyRangeControl.kt      # Turns off FFmpeg's drc_scale in NextLib's decoder through JNA
│   ├── HarborExtractorsFactory.kt# CBR-seeking Extractor factory + VideoFormatSanitizer TrackOutput wrapper
│   ├── HarborPlayerController.kt # ExoPlayer, track policy, WoL & DV stall fallback, PiP & persistScope
│   ├── HarborRenderersFactory.kt # NextRenderersFactory + live eARC ForwardingAudioSink + OffsetRenderer
│   ├── PlayerMediaSession.kt     # Platform MediaSession, active only while Harbor is on screen
│   ├── TrackSelectionPolicy.kt   # Media Default audio & Forced-Only subtitle TrackSelector policy
│   ├── VideoAspectCalculator.kt  # Aspect/zoom sizing across Fullscreen & PiP surfaces
│   ├── VideoFormatSanitizer.kt   # av1C detection, dav1.10 normalization, DV base-layer strip (skips P5)
│   ├── VideoThumbnailFetcher.kt  # Cancellation-safe disk-cached frame extractor (pooled SMB/HTTP/USB/SAF)
│   └── ui/
│       └── PlayerScreen.kt       # PersistentPlayerLayer (Fullscreen <-> 320x180 PiP), OSD, sparkline
├── sources/
│   ├── SourceRepository.kt       # Unified browse, exclusion-aware indexing & transactional SMB DB sync
│   ├── WakeOnLanClient.kt        # UDP magic packet sender & TCP reachability probe
│   ├── smb/
│   │   ├── SmbClientManager.kt   # Pooled shared SMBJ client, directory enumeration, rename & delete
│   │   └── SmbDataSource.kt      # Adaptive ring-buffer SMB DataSource + live socket byte telemetry
│   ├── upnp/
│   │   ├── SsdpDiscoveryClient.kt# UDP M-SEARCH SSDP scanner + concurrent short-timeout device probes
│   │   ├── ContentDirectoryClient.kt # SOAP Browse pagination (loop-guarded) & server probing
│   │   ├── UpnpXmlParser.kt      # XXE-hardened DIDL-Lite + relative URL & subtitle/thumb <res> parser
│   │   └── UpnpModels.kt         # Device/container/video models
│   └── usb/
│       └── UsbStorageBrowser.kt  # Direct filesystem, decoded file:// URIs, SAF & BCP-47 sidecar matching
├── ui/
│   ├── HarborApp.kt              # Icon-only overlay rail, PiP media keys, Hold-Back routing, PiP host
│   ├── HarborViewModel.kt        # dbEpoch-reactive UI StateFlows, contextual queues, hold actions & WoL
│   ├── LibrarySearch.kt          # Title matching that ignores punctuation, accents and word order
│   ├── NavigationPolicy.kt       # Pure Root Short-Back & Hold-Back resolution functions
│   ├── SourcesFocusMemory.kt     # Pure parent->child folder focus memory helpers
│   ├── components/
│   │   ├── Dialogs.kt            # AddSourcePickerDialog, ManageSourcesDialog, Detail, MarkFolder
│   │   ├── FileBrowserViews.kt   # Compact File Browser views (List, Details, Tiles) + helpers
│   │   ├── FocusNavigation.kt    # Edge containment, frame-synced focus retry & DialogSelectKeyGate
│   │   ├── HarborChrome.kt       # Ambient backdrop, page-enter motion, row scroll hint, hint pill
│   │   ├── HoldActionDialogs.kt  # HoldActionMenuDialog, Rescrape, Rename, QR Sign-In, Rating UI
│   │   ├── LibraryActionController.kt # Shared Library & SMB Hold Menu/Dialog coordinator
│   │   ├── LibraryHeader.kt      # Icon header & filter dialog shared by Movies and TV Shows
│   │   ├── MediaViewModes.kt     # Poster Grid, Wide Grid, Detailed List, Compact Wall + ratings
│   │   ├── VoiceInput.kt         # In-app voice search through the TV's speech service
│   │   └── QrCodeView.kt         # ZXing Core QR bitmap Compose view for Web Config & TMDB Auth
│   ├── screens/
│   │   ├── HomeScreen.kt
│   │   ├── MoviesScreen.kt
│   │   ├── TvShowsScreen.kt
│   │   ├── PlaylistsScreen.kt
│   │   ├── SourcesScreen.kt      # Two-pane Files & Sources browser + stable focus management
│   │   ├── SearchScreen.kt       # Whole-library search from the menu
│   │   └── SettingsScreen.kt     # Category tiles, full-width category pages with a help panel and sub-pages (`parent`), Web Config host
│   └── theme/
│       └── HarborTheme.kt        # Dark TV palette, LocalHarborPalette, HDR-safe colors, typography
├── util/
│   └── CoroutinesExt.kt          # suspendRunCatching helper rethrowing CancellationException
└── webconfig/                    # The page itself is app/src/main/assets/web_config.html
    ├── WebConfigServer.kt        # Mutex-serialized Ktor CIO HTTP config server (ports 8080-8089), PIN gate
    ├── WebConfigApi.kt           # What the page can do: sources, playlists, settings, TMDB key, scan
    └── WebSettings.kt            # Settings shown on the page
```

---

## 2. Application Wiring (`HarborApplication`)

`HarborApplication` implements `SingletonImageLoader.Factory` and owns core singletons:

- **`okHttpClient` (`by lazy`)**: Shared `OkHttpClient` (`8s` connect timeout, `25s` read timeout) used for UPnP SOAP calls, TMDB requests, Media3 HTTP streaming, and Coil image fetching.
- **`database`**: `HarborDatabase.getInstance(this)` singleton exposing `HarborDatabase.dbEpoch: StateFlow<Long>` so all Room-backed flows rebind automatically after a database restore.
- **`sourceRepository` (`by lazy`)**: Singleton repository backed by a dynamic `databaseProvider = { database }` lambda so DAOs never hold stale references across `DatabaseBackupManager` restores.
- **`tmdbScraper` (`by lazy`)**: Calls TMDB through the shared `okHttpClient`, dynamic `metadataDaoProvider = { database.metadataDao() }`, and a bounded thread-safe `showCache` alive across scraping sessions so multi-episode TV scrapes reuse `/tv/{id}` show details instead of re-querying TMDB per episode.
- **Coil 3 `ImageLoader`**: Registers `VideoThumbnailFetcher.ThumbKeyer` + `VideoThumbnailFetcher.Factory` alongside `OkHttpNetworkFetcherFactory`, with a `25%` memory cache and a `512 MB` disk cache at `<cacheDir>/image_cache`. `VideoThumbnailFetcher` throttles extraction with `Semaphore(permits = 2)`, rethrows `CancellationException` on fast-scroll cancellation without blacklisting items, reuses `SmbClientManager.sharedClient` (closing `Session` cleanly), decodes `file://` URIs via `UsbStorageBrowser.resolveLocalPath`, and caches decoded JPEGs under `<cacheDir>/video_thumbs/`.

---

## 3. Database Schema, Library Isolation & Content Fingerprinting

### Room Schema (`HarborDatabase` — Version 7)

Schemas are exported to `app/schemas/com.harbor.tv.data.db.HarborDatabase/` (`1.json` through `7.json`).

| Table | Entity | Primary Key / Notes |
|---|---|---|
| `media_sources` | `MediaSourceEntity` | `id` (`upnp:<udn>`, `smb:...`, `usb:...`); includes **`macAddress`** (`MIGRATION_2_3`) and **`rootPath`** (`MIGRATION_4_5` for pinned SMB subfolder sources) |
| `media_items` | `MediaItemEntity` | `fingerprint`; indexed by `(sourceId, parentId)`, `mediaType`, `(showKey, seasonNumber, episodeNumber)`, `dateAddedEpoch` |
| `media_items_fts` | `MediaItemFts` | `@Fts4(contentEntity = MediaItemEntity::class)` indexing `title`, `parsedTitle`, `showKey`, `hdrFormat`, `videoCodec` |
| `metadata` | `MetadataEntity` | `fingerprint`; stores TMDB movie/TV details, cast/genres JSON, poster/backdrop/still URLs, **`tmdbShowId`**, **`customTitle`**, **`customEpisodeTitle`**, **`isTitleLocked`**, **`userRating`**, **`showRating`**, and **`showUserRating`** (`MIGRATION_4_5`) |
| `playback_state` | `PlaybackStateEntity` | `fingerprint`; stores `positionMs`, `durationMs`, `watched`, `selectedAudioTrackId`, `selectedSubtitleTrackId`, `subtitleOffsetMs`, `audioOffsetMs` |
| `playlists` | `PlaylistEntity` | `id`; `pinnedToHome` flag |
| `playlist_entries` | `PlaylistEntryEntity` | `(playlistId, fingerprint)` + `sortOrder` |
| `view_preferences` | `ViewPreferenceEntity` | `screenKey`; persists `viewMode` (library `ViewMode` or `FileBrowserViewMode`), `sortOrder`, `lastFocusedIndex`, `lastFolderId`, `lastFolderPath` |
| `library_folders` | `LibraryFolderEntity` | `(sourceId, folderId)` added in **`MIGRATION_1_2`**; stores `contentType` (`MOVIES`, `TV_SHOWS`, `AUTO`), `folderPath`, `lastScannedEpoch` |
| `track_rule_overrides` | `TrackRuleOverrideEntity` | `scopeKey` added in **`MIGRATION_3_4`**; per-item/show audio/subtitle language & offset rules |
| `excluded_library_items` | `ExcludedLibraryItemEntity` | `fingerprint` added in **`MIGRATION_4_5`**; indexed by `(sourceId, relativePath)` to exclude user-removed items from future scans |

| `sync_base` | `SyncBaseEntity` | `(kind, key)` added in **`MIGRATION_6_7`**; the value each shared record had when this TV and Beacon last agreed, plus a `_cursor` row (server, epoch, revision) |

### Sync Between TVs (`BeaconSync`)

- Beacon stores opaque JSON records, each with a revision. A TV pulls everything after its last revision, merges, and pushes; Beacon refuses the push (`409`) if another TV wrote in between, and the TV pulls and merges again.
- `planSync` compares local, `sync_base` and remote values, so it knows which side changed without trusting any TV's clock. If both changed, the most recently played wins for watch history and the local value wins for the rest. With no `sync_base` entry (a TV joining), the shared value wins.
- Deleting a source clears `sync_base` in the same transaction. Otherwise the history and playlist entries removed with it would be deleted on every TV.
- A new setting is not synced until it is added to the allow-list in `SettingsRepository`.

### Scraped-Only Library Isolation, Search & Live Backup/Restore

- Casual browsing (`SourceRepository.browse*` with `persistToLibrary = false` by default) builds in-memory `MediaItemWithDetails` entries enriched via batched `getByFingerprints` lookups for `MetadataEntity` and `PlaybackStateEntity` without inserting unscraped rows into `media_items`.
- Library, Home, and Playlist DAOs (`Daos.kt`) join live `media_items` + `metadata` so unscraped or deleted media never leaks into library rows or phantom playlist counts; `MediaItemDao.deleteUnscrapedOrphans()` cleans up legacy orphan rows on demand, and `ViewPreferenceDao` uses atomic column `UPDATE` + `insertIfAbsent` mutations.
- Movie search runs `sanitizeFts4Query()` + `escapeSqlLikeQuery()` (`searchMoviesCombined` / `searchMoviesByLike`) so punctuation/FTS operators never trigger `SQLiteException` and queries also match scraped `MetadataEntity.title` and user `customTitle` values.
- **`DatabaseBackupManager`** exports atomic single-file snapshots via `VACUUM INTO` (falling back to `PRAGMA wal_checkpoint(TRUNCATE)`) into unique temp files, validates candidate restore files read-only (`PRAGMA quick_check`, `user_version in 1..5`, required tables), backs up the live DB to `.bak` with automatic rollback if Room fails to reopen, and invokes `HarborDatabase.notifyRestored()`. `HarborViewModel` chains all Room `Flow`s via `HarborDatabase.dbEpoch.flatMapLatest` (stopping playback first via `onBeforeRestore`) so the UI refreshes live without restarting the process.
- File Browser preferences use **`FileBrowserViewMode`** (`FILE_LIST` / `FILE_DETAILS` / `FILE_TILES`) with backwards-compatible ID mapping from legacy `ViewMode` strings.

### `MediaFingerprint` Stability

`MediaFingerprint` generates a deterministic SHA-256 hex digest:

- **UPnP**: `sha256("upnp|" + serverUdn.lowercase() + "|" + normalizeTitle(title) + "|" + fileSizeBytes)` (appending `objectId` as a tie-breaker when `fileSizeBytes <= 0L`)
- **SMB / USB**: `sha256(sourceType.lowercase() + "|" + sourceId + "|" + normalizePath(relativePath) + "|" + fileSizeBytes)`

Extension stripping is restricted to real media/subtitle extensions so dotted titles like `.1x01`, `.2024`, or `.Inc` stay intact. Because `metadata`, `playback_state`, and `playlist_entries` reference `fingerprint`, re-indexing or manually playing from **Files & Sources** preserves resume positions, watched flags, and playlists cleanly.

---

## 4. Source Browsing, Wake-on-LAN & Content-Aware Indexing

`SourceRepository` unifies UPnP/DLNA, SMB/CIFS, and USB/SAF behind `BrowseNode.Folder` and `BrowseNode.VideoFile`, while `WakeOnLanClient` supports sleeping LAN hosts:

- **`WakeOnLanClient`**: Normalizes MAC strings, builds standard 102-byte UDP magic packets (`6 × 0xFF` + `16 × MAC`), broadcasts to `255.255.255.255` (ports `9` and `7`) and active IPv4 subnet broadcast addresses, and checks TCP port reachability (`isHostReachable`). Both `HarborViewModel.openFolder` and `HarborPlayerController.onPlayerError` run an automatic 30-second (10 × 3s) wake-and-retry loop when a source has a configured `macAddress`.
- **UPnP / DLNA Hardening (`SsdpDiscoveryClient`, `ContentDirectoryClient`, `UpnpXmlParser`)**:
  - `SsdpDiscoveryClient` probes discovered device description XMLs concurrently with short timeouts (`3s` connect / `4s` read, redirects disabled).
  - `UpnpXmlParser` blocks XML external entities (`EntityResolver`), resolves UPnP 1.1 relative `controlURL`/media/thumbnail/subtitle URLs and owning `<device>` UDN/friendlyName, and filters out non-video audio/image DIDL items.
  - `ContentDirectoryClient.browseAll` guards against stalling/looping pagination responses.
- **Content-Aware Marking (`indexLibraryFolder`) & Exclusions**:
  - **`MOVIES`**: `maxDepth = 0` on UPnP (flat) or `maxDepth = 2` on SMB/USB (skipping extras/sample folders), forcing `MediaKind.MOVIE`.
  - **`TV_SHOWS`**: `maxDepth = 4`, preserving `showTitleHint` across `Season XX` / `Series XX` / `Specials` subfolders, forcing `MediaKind.EPISODE`.
  - **`AUTO`**: `maxDepth = 4`, combining `FilenameParser` signals with season folder heuristics.
  - Indexing (`persistToLibrary = true`) checks `ExcludedLibraryItemDao` before upserting and preserves existing `dateAddedEpoch` timestamps on rescans so Recently Added order stays stable.
- **SMB Operations & Folder Pinning (`SmbClientManager` + `SmbDataSource` + `SourceRepository`)**:
  - `SmbClientManager` shares a pooled `SMBClient` (`sharedClient`) with stale-connection retry and explicit `DiskShare` + `Session` teardown for browse/metadata/thumbnail calls, while `SmbDataSource` uses a dedicated streaming connection with an adaptive ring buffer, clean partial-open teardown (avoiding `BaseDataSource.transferEnded()` NPE), responsive prefetch thread interrupts, and direct socket byte telemetry callbacks.
  - `pinSmbFolderAsSource` adds an SMB subfolder as a dedicated top-level `MediaSourceEntity` with a slash-safe hashed `sourceId` and `rootPath` (and `HarborViewModel.openSource` bounds folder history inside `rootPath`).
  - `renameSmbFile`, `renameSmbFolder`, `deleteSmbFile`, and `deleteSmbFolder` execute remote SMBJ operations (`DiskEntry.rename`, `DiskShare.rm`, `DiskShare.rmdir`) and transactionally migrate or delete matching `media_items`, `metadata`, `playback_state`, `playlist_entries`, `library_folders`, and `excluded_library_items` in chunked 500-item batches using exact `SUBSTR` path matching.
- **USB & Sidecar Subtitles (`UsbStorageBrowser`)**: Resolves percent-encoded `file://` URIs via `resolveLocalPath()` and parses hyphenated sidecar tags (`.en-sdh.srt`, `.eng-forced.srt`) while preserving BCP-47 region subtags (`.pt-br.srt`).

---

## 5. Metadata Parsing, TMDB Scraping & Ratings

- **`FilenameParser`**: Extracts episode markers (`S01E02`, `S01E01E02`, `1x02`), show/movie titles, plausible release years (`1888..2035` so titles like `Blade Runner 2049` keep their title intact), numeric episode titles without false multi-episode splits, normalized `showKey` slugs, video/audio codecs, HDR profiles (`DV + HDR10+`, `DV + HDR`, `Dolby Vision`, `HDR10+`, `HDR10`), and resolution tags including joined release tokens like `1080pWEBRip`.
- **`TmdbScraper`**:
  - Routes episodes to `/search/tv` + `/tv/{id}` + `/tv/{id}/season/{s}/episode/{e}` and movies to `/search/movie` + `/movie/{id}`, automatically retrying yearless queries on zero-hit searches, validating HTTP status codes (including single `429 Retry-After` backoff and `404` handling via `requestJsonOrNull`), using `suspendRunCatching`, and maintaining a bounded thread-safe `showCache`.
  - Supports interactive close-match search (`searchCandidates`, `scrapeMovieByTmdbId`, `scrapeEpisodesByShowTmdbId`), preserving custom locked titles (`mergePreservedFields` keeps `customTitle`, `customEpisodeTitle`, and `isTitleLocked = true`) and clearing or retaining user ratings by TMDB ID match.
  - Supports TMDB Account QR sign-in (`createAuthToken`, `completeAuthSession`, `deleteSession`) and half-step `0.5`–`10.0` rating reads/writes/deletes via `/account_states` (polymorphic `rated` JSON parsing) and `/rating`.

---

## 6. Playback Engine, Persistent PiP & Codec Resilience

- **`HarborRenderersFactory`, `AudioMixProcessor` & `AudioDelayProcessor`**:
  - Extends NextLib's `NextRenderersFactory` (`EXTENSION_RENDERER_MODE_ON`, `DecoderMode.HARDWARE` video + `DecoderMode.AUTO` audio), wraps a live HDMI/eARC-capable `DefaultAudioSink.Builder(context)` in a `ForwardingAudioSink` that dynamically gates bitstream passthrough vs local PCM decode at runtime via `earcPassthroughProvider()`, injects the thread-safe `AudioDelayProcessor` (supporting 16/24/32-bit and float PCM with clean flush/reset), and propagates live subtitle delay to NextLib `OffsetRenderer` instances.
  - `AudioMixProcessor` runs before the delay. `ChannelMixer` folds or spreads the decoded channels to the `SpeakerLayout` of the current output, lowering the whole mix until the main channels can't overload it, because a limiter would flatten loud scenes. Night Mode is one gain for all channels, computed there too rather than by an Android audio effect, so it works the same on every TV and is gone when switched off. A stereo track on a stereo device passes bit for bit.
  - FFmpeg applies the compression stored in AC-3 and E-AC-3 tracks by default (`drc_scale = 1`), and NextLib has no setting for it. With **Dolby & DTS Range** on `Full`, `HarborRenderersFactory` hides the TV's own Dolby and DTS decoders, and `FullRangeDolbyRenderer` (in NextLib's package, where its decoder is visible) creates the decoder and has `DolbyRangeControl` set `drc_scale` to 0 before the first packet. Check both when NextLib is updated: they rely on the private field `FfmpegAudioDecoder.nativeContext`.
  - `HarborPlayerController.applyAudioSettings` follows the settings and the connected devices while a video plays. It restarts the sound only when the decoder or the number of channels changes. A mix is stored for each `AudioOutputKind` (`AppSettings.audioProfiles`) and never synced.
  - `AudioOutputs.resolve` turns the chosen output into the one to mix for. Optical, ARC and the TV speakers keep their mix when Android doesn't list them, while a missing USB device means it's unplugged and the TV's default counts. Passthrough is only honored for `Automatic` and `eARC / ARC` (`allowsPassthrough`).
- **`HarborExtractorsFactory` & `VideoFormatSanitizer`**:
  - Wraps `DefaultExtractorsFactory` (with CBR seeking enabled) to inspect video `TrackOutput.format(...)` headers.
  - Detects ISO/AV1 `av1C` `AV1CodecConfigurationRecord` (`0x81` header + `seq_profile` + reserved bits + OBU forbidden bit) to rewrite mismatched Matroska/MP4 Dolby Vision `dvhe.08.*` tags on AV1 bitstreams to `dav1.10.<level>` (preventing HEVC decoders like `c2.mtk.dvhe.st.decoder` from stalling on AV1 packets).
  - Supports `forceDvBaseLayer` to strip `video/dolby-vision` signalling back to `video/av01`, `video/hevc`, or `video/avc` (dropping trailing `dvcC` CSD on HEVC/AVC fallback while skipping DV Profile 5 streams that have no compatible base layer). The stall watchdog uses it, and so does the **Preferred HDR Format** setting (`preferHdr10`, not synced), but only when `hasHdr10BaseLayer` finds an HDR10 picture in the file.
- **`AutoFrameRateController` & `CodecStatsResolver`**:
  - `AutoFrameRateController` scores `1x`–`5x` exact/near display cadence matches without ever selecting `hz < contentFps - 0.1f` (so `25fps` on a `24/60Hz` panel picks `60Hz` rather than down-converting to `24Hz`), checks `surface.isValid`, and resets surface frame rate on `restore()`.
  - `CodecStatsResolver` identifies hardware vs software video decoders, detects `HDR10+` hybrid streams, reports accurate eARC passthrough vs PCM audio output in Nerd Stats, and exposes `FrameRateEstimator.sampleCount` so AFR re-applies cleanly once FPS settles (`sampleCount >= 12`).
- **`HarborPlayerController` & `AdditiveSeekController`**:
  - Builds ExoPlayer with `HarborExtractorsFactory`, `DefaultTrackSelector` governed by **`TrackSelectionPolicy`** (`Media Default` audio and `Forced Only` subtitles by default, ignoring non-forced `SELECTION_FLAG_DEFAULT` text flags unless overridden), and **`C.WAKE_MODE_NETWORK`**.
  - Captures synchronous Main-thread playback snapshots before persisting to Room on an independent `persistScope` (`SupervisorJob + Dispatchers.IO`), preserves `"OFF"` subtitle choices and `nextUpDismissedForIndex`, and uses a monotonic `System.nanoTime()` clock in `AdditiveSeekController`.
  - Arms the **4.5-second Dolby Vision first-frame stall watchdog** from both `onVideoDecoderInitialized` and `onVideoInputFormatChanged` (alongside `onPlayerError` fallback), setting `forceDvBaseLayer = true` and preserving resume position across DV fallback and Wake-on-LAN retries.
  - Feeds both HTTP (`TransferListener`) and SMB (`onNetworkBytesRead`) socket bytes into **`BufferHealthTracker`** (sampling rolling Mbps history every 500 ms for Nerd Stats' `BufferSparkline`), and builds contextual queues (`HarborViewModel.buildContextualPlaybackRequest`) so OSD Prev/Next works from folders, shows, or playlists.
- **Persistent In-App PiP & Navigation (`PersistentPlayerLayer` & `NavigationPolicy`)**:
  - `HarborApp` owns a single `PlayerSurface` inside `PersistentPlayerLayer`, animating smoothly between `FULLSCREEN` and a `320×180dp` `FIT`-aspect `PIP` overlay above a `60.dp` icon-only sidebar (`Home`, `Movies`, `TV Shows`, `Playlists`, `Files & Sources`, `Settings`, `Exit`) without tearing down `SurfaceView` or re-triggering AFR mode switches, while forwarding `KEYCODE_MEDIA_*` remote transport keys during PiP.
  - Highlighting a rail item shows its page after a short pause while focus stays on the rail. Pages still request focus as they load, so a guard around the content refuses it until the user presses Right or OK.
  - `HarborApp` consumes every Back key event and calls the back dispatcher itself: Compose maps Back to "leave this focus group" and would otherwise swallow it.
  - `NavigationPolicy.kt` handles `Hold Back` (go `Home`, or exit from `Home`) vs short `Back` (expand PiP, step up nested menus, return to `Home`, or show `"Hold Back to exit"`).
- **Hold Action Menus, Focus Containment & Input Guards (`HoldActionDialogs`, `LibraryActionController`, `FocusNavigation`)**:
  - `HoldActionDialogs.kt` and `LibraryActionController.kt` provide shared TV-clamped dialogs (`HoldActionMenuDialog`, `RescrapeMatchDialog`, `RenameItemDialog`, `TmdbAccountSignInDialog`, `TmdbRatingDialog`, `ConfirmActionDialog`, and `RatingBadgePill`) wired across Library, TV Shows, Playlists, Sources, and Settings, with live Room observation inside `MediaDetailDialog` and focus recovery when lists become empty.
  - `DialogSelectKeyGate` (`Modifier.guardDialogSelectKeyUp`) intercepts held select key repeats (`repeatCount > 0`) and unpaired `KeyUp` events on dialog roots and player side drawers so releasing OK after triggering `onLongClick` on an `androidx.tv.material3.Surface`/`Card` does not immediately invoke item #0's `onClick`.
  - `HarborApp` attaches a `LifecycleEventObserver` (`ON_STOP` pauses playback) and `FocusNavigation.kt` provides frame-synced focus recovery (`requestFocusWithRetry`) and edge clamping (`containFocusEdges`, `gridEdgeProperties`, `listEdgeProperties`).

---

## 7. On-Demand Web Config (`WebConfigServer`)

- Opening **Settings → Web Config** launches **`WebConfigServer`** (Ktor `CIO`, first free port in **`8080..8089`**, mutex-serialized start/stop) with a `SecureRandom` 6-digit PIN for that session. The QR link carries the PIN after `#`, so browsers never send it in an address.
- `QrCodeView` renders the URL as a scannable QR code via `com.google.zxing:core`.
- `assets/web_config.html` is the whole page. It sends each change as JSON to `POST /api/...` with the PIN in an `X-Harbor-Pin` header. `webConfigModule` is the only way in: it refuses other origins, checks the PIN in constant time and blocks everybody for 30 seconds after five wrong ones.
- `WebConfigApi` carries out the changes with the same repository and view-model functions the TV screens use, and answers with the new state. Saved passwords and the full TMDB key are never sent to the page.
- `WebSettings.kt` lists the settings on the page. A new setting on the TV needs one line there to appear on the page too.
- Leaving the Web Config pane triggers `DisposableEffect.onDispose { webConfigServer.stop() }`, so the page can't be reached during normal TV usage.

---

## 8. Casting from a Phone (`DlnaReceiver`)

- Harbor acts as a DLNA MediaRenderer while **Cast to Harbor (DLNA)** is on and the activity is `STARTED`. `HarborApp` runs `DlnaReceiver.run()` and gives it a `CastPlayer`, which drives the same player and `startPlayback` as the rest of the app.
- The HTTP server takes the first free port in `49494..49499`, so its address normally stays the same between launches. SSDP listens on port 1900, announces every 15 minutes, says goodbye on leaving, and rejoins when the TV's address changes.
- `DlnaRenderer.handle` runs the actions. The files in `assets/dlna/` must list exactly what it supports, and a test compares the two. RenderingControl has no volume actions on purpose.
- **Stream type**: HLS, DASH and SmoothStreaming are recognised by the phone's label, then the link's extension, then the first 512 bytes. It goes to the player in `MediaItemEntity.container`.
- **History**: cast items have a `cast:` fingerprint (`isCast`). `HarborPlayerController` saves no playback state for them, because `BeaconSync` sends every `playback_state` row.
- **Input checks**: only `http`, `https` and `rtsp` links are accepted, commands need a `SOAPACTION` header (which a web page can't send across sites), and events go only to the address that subscribed.

---

## 9. Known Limitations & Deferred Items

- **Screensaver / Idle Timeout**: `WAKE_LOCK`, `WAKE_MODE_NETWORK`, and `FLAG_KEEP_SCREEN_ON` are implemented and held during active playback, buffering, and Wake-on-LAN retry, while long-form TV screensaver timeout testing remains pinned for manual verification.
- **AV1 4K Hybrid Dolby Vision Preference**: Hybrid AV1 4K HDR10/HDR10+ + Dolby Vision files play cleanly via HDR10/HDR10+ hardware AV1 decoding with accurate Nerd Stats FPS/HDR10+ telemetry; preferring Dolby Vision over HDR10/HDR10+ on AV1 hybrid streams on MT5896 hardware remains deferred.
