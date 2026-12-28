# Harbor User Guide

Harbor is built for Android TV and Google TV D-pad remotes. Every library row, folder browser, playback drawer, PiP transition, and settings panel is navigable without a mouse or touch screen.

---

## 1. Navigation & Remote Behavior

Harbor uses a fixed `60.dp` icon-only left navigation rail (`Home`, `Search`, `Movies`, `TV Shows`, `Playlists`, `Files & Sources`, `Settings`, plus a **Now Playing** icon while In-App PiP is active and a bottom **Exit Harbor** button) so browsing grids and backdrops remain unobstructed:

- **Move Left** from the leftmost edge of a screen to focus the left navigation rail at the currently active tab.
- **Move Up / Down on the rail** to show each page right away. The highlight stays on the rail until you press **Right** or **OK** to enter the page.
- **Short-Press Back**:
  - Backs cleanly out of nested sub-menus (Settings category → Settings tiles, Playlist content → Playlist list, Show Detail → Shows grid, subfolder → parent folder → source list) without letting the left rail steal focus.
  - From any non-Home top-level screen (`Movies`, `TV Shows`, the Settings tiles, or the left pane of `Playlists`/`Files & Sources`): focuses the left navigation rail at the active tab.
  - From the left navigation rail on any non-Home tab (when PiP is not active): returns to **Home**.
  - From **Home** (or the rail) while **In-App PiP** is active: **expands the PiP video back to fullscreen**.
  - On **Home** (with no PiP active): displays a brief **`Hold Back to exit`** hint pill.
- **Hold Back (~0.8 s)**: a ring fills while you hold. Let go early and it counts as a short press.
  - From any page other than Home, on the rail or in the page: goes to **Home**.
  - On **Home**: **exits Harbor**. Release Back first; one long hold never does both.
  - The TV's **Home** button leaves Harbor in memory instead, as the TV manages it.
- **Short Press vs Long Press (Hold OK)**:
  - **OK (short press)** on a film opens `MediaDetailDialog` (Play / Resume, Start Over, Mark Watched, Playlist, Rate, Scrape, Close); on TV episodes, playlist entries, and files it starts playback directly.
  - **Long-Press OK (hold)** anywhere in **Movies**, **TV Shows**, **Episodes**, **Home**, **Playlists**, or **Files & Sources** opens a context-aware **Hold Action Menu**:
    - **Movies / Episodes / Home / Playlists**: **Play / Resume**, **Details**, **Mark Watched / Unwatched**, **Add to Playlist** (or **Remove from Playlist**), **Remove from Continue Watching** (in that row only), **Rate on TMDB**, **Rescrape (Match Title...)**, **Rename** (locked on backend against future rescrapes), and **Remove from Library** (removes & excludes from future scans; recoverable in **Settings → Library → Excluded Library Items**).
    - **TV Shows Grid**: **Open Show**, **Mark Show Watched / Unwatched**, **Rate Show on TMDB**, **Rescrape Show (Match Series...)**, **Rename Show** (locked), and **Remove Show from Library**.
    - **Custom Playlists Sidebar**: **Play All**, **Pin / Unpin Home**, **Rename Playlist**, and **Delete Playlist** (with confirmation dialog; header **Delete** also asks for confirmation and restores focus cleanly to the sidebar).
    - **Files & Sources (Folders, Files & Sources Sidebar)**:
      - *Folders*: **Open Folder**, **Mark as Library Folder** (`Films` / `TV Shows` / `Auto-Sort` / `Remove Mark`), **Scan & Scrape Folder**, plus on **SMB** folders: **Pin as Source** (adds the subfolder directly to the Sources sidebar), **Rename Folder**, and **Delete Folder** (permanent).
      - *Files*: **Play / Resume**, **Details**, **Mark Watched**, **Add to Playlist**, **Scrape / Match on TMDB**, plus on **SMB** files: **Rename File** and **Delete File** (permanent).
      - *Sources Sidebar*: **Open Source**, **Wake-on-LAN MAC**, *(SMB)* **Edit SMB Share**, and **Remove Source**.

---

## 2. Files & Sources Browser and Library Isolation

Open **Files & Sources** from the left rail to browse network shares, UPnP servers, and USB/local storage in a dedicated two-pane browser (saved sources on the left, active directory explorer on the right):

### Adding & Managing Sources
- **+ Add** opens a unified picker for **UPnP URL**, **SMB Share**, or **USB / SAF Folder** (plus **Scan UPnP** and **Refresh USB**).
- **Manage Sources & Sidebar Hold Menu**: Use **Manage** (or **Long-Press OK** on a source row) to inspect saved sources, edit Wake-on-LAN MAC addresses, edit SMB credentials, or remove entries. On SMB folders, **Long-Press OK → Pin as Source** adds any subfolder directly to the Sources sidebar.
- **UPnP / DLNA Servers**: Harbor runs an automatic SSDP multicast scan when appropriate; if multicast is blocked or a server uses a non-standard port, add its base URL or `rootDesc.xml` (for example, `http://192.0.2.10:8322/`).
- **SMB / CIFS Shares**: Configure name, host IP/hostname, share name, optional username/password, and optional **MAC Address** (Wake-on-LAN). Streams directly over SMB2/SMB3 via SMBJ and automatically attaches sibling sidecar subtitles (`.srt`, `.ass`, `.vtt`, etc.).
- **USB Drives & SAF Folders**: Mounted external volumes appear automatically; scoped Android 11+ external folders can be granted persistent access via **USB / SAF Folder** (`OpenDocumentTree`).

### Compact File Browser Views & Static Thumbnails
- Switch the right-pane browser between **List**, **Details** (compact metadata columns with size/resolution/codec), and **Tiles** (grid cards) independently from library poster/wall views.
- Unscraped video files in **Files & Sources** generate throttled, disk-cached static frame thumbnails (`VideoThumbnailFetcher`) over SMB, HTTP, USB, and SAF without waiting for TMDB.

### Scraped-Only Library Isolation & Wake-on-LAN
- **Library Isolation**: Casual folder browsing or direct playback inside **Files & Sources** never adds unscraped files to **Home**, **Movies**, **TV Shows**, or Smart Lists. Only items in marked library folders that have TMDB metadata appear in Library screens.
- **Filters and sorting on Movies**: filter by unwatched, 4K, HDR, genre, decade or year; sort by title, date added, year, rating, length or last watched. TV Shows filters by unwatched and genre. The 4K and HDR filters use the same labels as the badges, which come from the file name or your server.
- **Search**: press **OK** on the magnifier in the menu; highlighting it alone does nothing. Then press **OK** on the search bar to type, or on the microphone left of it to speak. Android asks for the microphone the first time. Your words appear in the bar as you say them; **OK** or **Back** stops listening. The microphone is only on while the button is lit. The TV's own speech service does the recognising (Google's on Google TV, which may use the internet), and the button is hidden on TVs without one. Results change as you type, in rows for films, shows and episodes. A film opens its details, a show opens its page (**Back** returns to your results), and an episode plays with the rest of its show queued. Titles are matched, not file names or cast. Accents, punctuation and word order don't matter, so "avengers endgame" finds "Avengers: Endgame".
- **Wake-on-LAN Auto-Retry**: If a source has a saved **MAC Address** and browsing or playback fails with a network reachability/timeout error, Harbor automatically broadcasts magic packets and retries up to 30 seconds while displaying live waking status.

---

## 3. Marking Folders & TMDB Metadata Scraping

Because UPnP servers and NAS/USB shares organize movies and TV shows differently, Harbor lets you tag specific folders with their content type so indexing and TMDB matching stay accurate.

Harbor also scans the marked folders by itself when it opens, or when you return to it after half an hour, and scrapes new files. It stays quiet unless it adds something. Turn this off with **Settings → Library → Scan on Launch**.

### How to Mark a Folder
1. Open **Files & Sources** and browse into a server or drive (for example, `Beacon` showing `Movies` and `TV`).
2. Highlight a folder row and **Long-Press OK** to open the Folder Hold Menu → **Mark as Library Folder** (or use **Mark** in the right-pane header when inside the folder).
3. Choose one of three content modes in `MarkFolderContentDialog`:

| Mode | Best Used For | UPnP Behavior | SMB / USB Behavior |
|---|---|---|---|
| **Films** | Dedicated movie directories | Flat scan (`maxDepth = 0`, no subdirectories); forces `MOVIE`. | Scans up to 2 levels deep (flat files or per-film folders), skipping `extras`, `featurettes`, `sample`, and `behind the scenes`; forces `MOVIE`. |
| **TV Shows** | Root TV folder or individual show folder | Recursive (`maxDepth = 4`); uses immediate child folder names (e.g. `Dark Matter`, `Mobland`) as show hints, preserving show names inside `Season XX` / `Series XX` / `Specials` folders; forces `EPISODE`. | Recursive (`maxDepth = 4`) supporting `Show / Episode` and `Show / Season XX / Episode` layouts; extracts season hints from folder names and forces `EPISODE`. |
| **Auto-Sort** | Mixed roots | Recursive (`maxDepth = 4`); classifies episodes vs movies from `SxxExx` / `NxNN` filename patterns and season subfolders. | Recursive (`maxDepth = 4`); classifies episodes vs movies from filenames and season subfolders. |

### Setting Up & Running TMDB Scraping
1. Go to **Settings → Metadata (TMDB)** and select **TMDB API Key / Bearer Token** (or configure it quickly from your phone via **Settings → Web Config**).
   - Harbor accepts either a **TMDB v3 API key** or a **v4 Read Access Token** (`eyJ...` or any token longer than 48 characters, sent as `Authorization: Bearer`).
2. Tap **Test TMDB Connection** to verify connectivity against `api.themoviedb.org`.
   - **Language** sets the language of titles, descriptions, genres and posters fetched from then on. A description nobody has translated stays in English.
   - **Refresh All Titles** fetches everything you already have again in that language. Your own names, ratings and matches stay, and a title that can't be reached keeps its old details.
3. Trigger scans and scrapes from:
   - **Settings → Library → Scan & Scrape All Library Folders**
   - The **Scan & scrape all folders** icon on **Movies** or **TV Shows**. Both scan every marked folder.
   - **Files & Sources → Mark / Index & Scrape**

Marked library folders can be reviewed or removed under **Settings → Library**, along with **Clean Unscraped Cache** to purge leftover unscraped `media_items` rows from earlier versions.

---

## 4. Video Player, Persistent PiP & Remote Controls

While watching video (`PlayerScreen` / `PersistentPlayerLayer`), active playback holds network wake locks (`WAKE_MODE_NETWORK`) and keeps the TV display awake (`FLAG_KEEP_SCREEN_ON`):

| Remote Key | Context | Action |
|---|---|---|
| **D-Pad Left / Right** | OSD hidden | **Kodi-style additive step seek**: rapid presses within 1.5s escalate step size (`+10s → +30s → +1m → +3m → +5m` or `-10s → ...`); reversing direction resets step size to `10s`. |
| **D-Pad Center / Enter** | OSD hidden (short press ≤500ms) | Toggle **Play / Pause** and show the OSD. |
| **D-Pad Center / Enter** | OSD hidden (long press >500ms) | Open the **Subtitles** drawer. |
| **D-Pad Up / Down** | OSD hidden | Show the OSD (auto-hides after 5 seconds while playing). |
| **Menu** (`KEYCODE_MENU`) | Any time in fullscreen | Toggle the **Subtitles** drawer. |
| **Play / Pause / Play-Pause** | Any time in player | Direct media transport control and show OSD. |
| **Back** | Drawer open → OSD visible → OSD hidden | Closes open drawer → hides OSD → **minimizes playback into floating 320×180dp In-App PiP** while returning to the UI. |

### In-App Picture-in-Picture (PiP)
- Pressing **Back** from fullscreen playback (with OSD and drawers closed) smoothly shrinks the live video surface (in `FIT` aspect mode) into a floating `320×180dp` corner PiP overlay while keeping audio, subtitles/timing, and Auto Frame Rate active.
- Browse **Home**, **Movies**, **TV Shows**, **Playlists**, or **Files & Sources** while watching; dedicated remote media transport buttons (**Play**, **Pause**, **Play/Pause**, **Stop**) control the PiP stream from any screen.
- Press **Back** on **Home** (or select the cyan **Now Playing** icon at the bottom of the left navigation rail above **Exit Harbor**) to expand back to fullscreen. Open the OSD and select **Stop** to terminate playback completely.

### Casting from a Phone (DLNA)
1. On the TV, turn on **Settings → Playback & HDR → Cast to Harbor (DLNA)**. It is off by default, and each TV has its own switch.
2. Keep Harbor open. It leaves the phone's list when you go to another app or the TV goes to standby.
3. In a phone app that supports DLNA, such as Web Video Cast or BubbleUPnP, pick **Harbor (your TV's name)** and play something.

- **Plays**: MP4, MKV, WebM, MPEG-TS, MPEG-PS, AVI and FLV files, HLS (`.m3u8`) recorded or live, DASH (`.mpd`), SmoothStreaming, and RTSP cameras. FLV can't be seeked.
- **Doesn't play**: WMV, RealMedia and copy-protected streams.
- The phone can play, pause, seek and stop. Which buttons you see depends on the app. The phone's volume doesn't change the TV's.
- A new cast replaces what is playing. Casts aren't added to your library, watch history or sync.
- If a website's video won't start, look in the phone app for an option to send the video through the phone. Some sites only accept the app that opened the page.

### OSD Controls & Drawers
- **Transport Bar**: Play/Pause, **Previous** / **Next** contextual queue skip (`Next Episode`, folder neighbors, or playlist items), Seekbar with speed-adjusted **"Ends at"** wall-clock time, and **Stop**.
- **Audio**: Switch audio tracks (defaults to **Media Default**, selecting the container's default track unless overridden), toggle **eARC Passthrough** (hidden while an output is chosen that doesn't use it) or **Night Mode (DRC)** (softens loud peaks and lifts dialogue, equally on all channels so the balance stays; off leaves the sound untouched), set the mix for the current audio output (under **Sound Mix**, see [Sound for each audio output](#sound-for-each-audio-output)), and adjust live **A/V Audio Delay** (ms) with a one-click reset to `0 ms`.
- **Subtitles**: Switch embedded or sidecar subtitle tracks (defaults to **Forced Only**, suppressing full default subtitles while preserving forced tracks and detecting hyphenated sidecar tags like `.en-sdh.srt`, `.eng-forced.srt`, and `.pt-br.srt`) and adjust live **Subtitle Sync Offset** (ms) with a one-click reset to `0 ms`.
- **Video**: Cycle **Aspect Mode** (`Auto / Fit (16:9)`, `Zoom / Fill`, `Stretch 16:9`, `Original (90%)`), inspect **Auto Frame Rate** (matches `1x`–`5x` panel cadence without dropping below content FPS), and toggle **Codec Nerd-Stats** (decoder, hardware vs software, resolution + aspect ratio, HDR/HDR10+ profile, FPS, bitrate, dropped frames, eARC passthrough vs PCM audio output status, channels sent out, audio output, Night Mode, Dolby compression, buffered seconds, and the live SMB/HTTP **Buffer Health Sparkline** graph in Mbps).
- **Queue**: View and jump between queued items or episodes (automatically scrolls and focuses the currently playing item).
- **Chapters**: For files with chapters, marks on the progress bar, the current chapter's name beside the time, and a list to jump from.
- **Skip Intro**: When a chapter is named "Intro", "Opening" or similar and lasts up to three minutes, press **OK** while the prompt shows to jump past it. Files without named chapters don't get the prompt.
- **Next-Up Prompt**: Offers the next episode near the end of an episode when **Next-Up Auto-Play** is enabled (receives D-pad focus cleanly for one-click skip or dismiss).
- **What plays next**: A show carries on from one season into the next; specials are kept separate. A film leads on to another title only in a playlist. When nothing follows, the player closes. **Continue Watching** keeps one card per show: the episode in progress, or the next unwatched one. To drop a film or a whole show from it, hold **OK** on its card and pick **Remove from Continue Watching**. Your place and watched marks stay, and playing it again brings it back.
- **Voice and system controls**: Play, pause, stop, skip and seek commands from the TV's assistant or other system media controls reach Harbor while it's on screen.

### Sound for each audio output

Harbor mixes every track, mono to 7.1, to the speakers or headphones it plays through, and keeps a separate mix for each output. Set it under **Settings → Sound**. While a video plays, **Audio → Sound Mix** changes the mix of the current output. It applies while Harbor decodes the sound, not to sound passed through.

**Audio Output** offers:

- **Automatic**: follows the TV's own sound setting. The row shows where that leads, such as `Automatic (USB audio)`. Bluetooth and wired headphones are found this way and share a mix of their own.
- **TV speakers**
- **Optical**: folds surround down to stereo, because optical has no room for more uncompressed channels.
- **eARC / ARC**: a soundbar or receiver on HDMI.
- **USB audio**: headphones, a wireless dongle or a sound card. While it's unplugged, Harbor follows the TV.

Many TVs don't list optical or ARC for apps, or only mirror their speakers to them. Harbor then can't send the sound there itself, so choose the output in the TV's sound settings too. The mix you set for it applies either way, and the help beside the setting says when this is the case.

**Passthrough (eARC / ARC)** is the other way to use a soundbar: it sends Dolby and DTS untouched, and the soundbar does the mixing. Harbor's mix and Night Mode then only apply to tracks the soundbar can't take. Passthrough works with `Automatic` and `eARC / ARC`. With any other output chosen Harbor always decodes, and the switch is hidden.

| Option | What it does |
|---|---|
| **Speaker Layout** | `Automatic` folds surround down to stereo for optical, USB and headphones, and otherwise sends what the track holds. Or always `Mono`, `Stereo`, `5.1` or `7.1`. `As in the track` leaves the mixing to the TV. |
| **Dolby & DTS Range** | `Full` decodes them in Harbor and ignores the compression stored in Dolby tracks. `Compressed (TV)` leaves them to the TV's own decoder. |

**Sound Levels** opens a page of its own, for the same output:

| Option | What it does |
|---|---|
| **Dialogue Level** | The center channel, which carries nearly all speech. |
| **Surround Level** | The side and back channels, also when they are folded into stereo. |
| **Bass Effects (LFE)** | The track's own bass channel. Turn it up when a subwoofer is fed from a stereo signal. |
| **Volume Boost** | Folding surround down makes it about 8 dB quieter, so that loud scenes keep their full height. A boost brings the level back but holds down the very loudest peaks. |
| **Fill All Speakers** | Spreads mono and stereo over the center and surround speakers of a 5.1 or 7.1 layout. |

**If loud scenes sound flat:** turn on **Codec Nerd-Stats** and read the **Audio Out** line. It should say `Night Mode off` and, for a Dolby track, `Dolby compression off`. If it does, the rest comes from the TV or the headphones: look for volume leveling, a night or dialogue mode or Dolby processing in the TV's sound settings.

---

## 5. Settings & On-Demand Web Config

Settings opens as a grid of tiles, each showing its current state. **OK** opens a category, where a panel explains the highlighted setting. **Back** returns to the tiles, or from **Sound Levels** to **Sound**.

1. **Appearance**: Choose Color Theme (`Harbor Cyan`, `Cinema Amber`, `Emerald Slate`, `Crimson Noir`, `Amethyst Dusk`, `Pure OLED Mono`), **Ambient Effects** (blurred artwork behind pages, see-through rail, blur behind dialogs; blur needs Android 12 or newer), default view modes independently for **Movies**, **TV Episodes**, **Playlists** (`Poster Grid`, `Wide Grid`, `Detailed List`, `Compact Wall`), and **Files & Sources Default View** (`List`, `Details`, `Tiles`), plus **Show Ratings on Library Media** (`Off` / `TMDB Rating` / `My Rating` / `Both`).
2. **Home & Menu**: Spotlight size (`Full Banner`, `Compact Banner`, `Hidden`), transition (`Crossfade`, `Slide`, `Rise`, `Cinematic Zoom`, `Instant`), timer (off, or 5 to 30 seconds), number of titles, and whether it keeps cycling while highlighted; Home card style (`Poster 2:3` / `Wide 16:9`), section toggles, and side-rail item visibility. On Home, press **Right** on **Details** for the next spotlight title.
3. **Playback & HDR**: Default Aspect Ratio Mode (`Auto / Fit (16:9)` default), **Auto Frame Rate (AFR)**, **Preferred HDR Format** (`Dolby Vision` default, or `HDR10+ / HDR10`; only matters for files that hold both), **HDR-Safe Dimmed OSD**, **Next-Up Auto-Play**, and **Cast to Harbor (DLNA)** (off by default).
4. **Sound**: **Audio Output**, **Passthrough (eARC / ARC)**, **Speaker Layout**, **Sound Levels** and **Dolby & DTS Range** (see [Sound for each audio output](#sound-for-each-audio-output)), **Night Mode (Late-Night DRC)**, and **Preferred Audio Language** (`Media Default` first, or force a language code).
5. **Subtitles**: **Color** (`SBS Yellow` default), **Font** (`SBS Broadcast (Sans)` default), **Edge Style** (`Black Outline (SBS)` default), **Font Size**, **Background Opacity**, **Vertical Offset**, **Override Embedded Styles**, and **Preferred Subtitle Language** (`Forced Only` default, or force a language / `und`).
6. **Library**: Turn **Scan on Launch** on or off, review or remove marked library folders, run **Clean Unscraped Cache**, and restore or clear **Excluded Library Items**.
7. **Metadata (TMDB)**: Set TMDB v3 API key / v4 Bearer token, test TMDB connectivity, and sign in to your **TMDB Account (QR Code)** to submit, update, and sync star ratings (`0.5`–`10.0`). Enable rating badges on Library cards under **Settings → Appearance → Show Ratings on Library Media** (`Off` / `TMDB Rating` / `My Rating` / `Both`).
8. **Sync Between TVs**: Share settings, watch history, playlists and library folders with other TVs through **Beacon 0.9 or newer** (off by default). Turn it on on each TV and choose what that TV shares.
   - A TV that joins takes over the shared settings and keeps the newest watch history.
   - Harbor syncs when it opens, after changes, every minute while it is on screen, and when you leave it.
   - eARC, night mode, the audio output and its mix, frame rate matching, ambient effects and audio delay stay per TV. SMB and USB folders and SMB passwords are never sent.
   - **TMDB Sign-In** is off by default because Beacon has no login: anyone on your network could read it.
   - Renamed titles, removed (excluded) items and ratings are not synced.
9. **Web Config**: Manage Harbor from a phone or laptop on the same network. Scan the **QR code**, or open the address and enter the **6-digit PIN** once. Keep this page open on the TV while you make changes: leaving it turns the web page off.
   - **Sources**: add, edit, test and remove SMB shares and DLNA servers, including Wake-on-LAN addresses. Removing a source also erases watch history and playlist entries for its videos; your files are not touched.
   - **Playlists**: create, rename, reorder, pin and remove them, and add films or episodes by searching your library.
   - **Settings**: the same groups as on the TV. Each change is saved straight away.
   - Backup and restore, clearing artwork, TMDB account sign-in and adding USB drives stay on the TV. The page isn't encrypted, so use it on a network you trust.
10. **Storage & Backup**: Clear artwork disk cache, switch target SMB share (when multiple SMB shares are saved), and export or restore atomic `VACUUM INTO` `.db` backups via USB/SAF or SMB. Restores display a confirmation dialog, validate the SQLite schema before applying (rolling back automatically if corrupt), stop any active playback, and refresh all library views immediately without restarting Harbor.
11. **About Harbor**: Version and engine overview. If Harbor has crashed, **Last crash** shows when and why. It stays on the TV and is never sent anywhere; open it to clear it.
