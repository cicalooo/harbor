<p align="center">
  <img src="harbor-logo.png" height="200" alt="Harbor logo">
</p>

<h1 align="center">Harbor</h1>

<p align="center">
  Your own movies and shows, on your TV.<br>
  Plays from a home server, network share or USB drive on Android TV and Google TV.
</p>

<p align="center">
  <a href="https://github.com/cicalooo/harbor/releases/latest"><b>Download</b></a> ·
  <a href="docs/USER_GUIDE.md">User guide</a> ·
  <a href="#install">Install</a>
</p>

![Harbor's Home page: a large spotlight for one title with play buttons, above rows of posters](docs/screenshots/home.webp)

## What it does

### Turns your folders into a library

Mark a folder as **Films** or **TV Shows**, and Harbor adds posters, descriptions, cast and ratings from TMDB. Search by typing or speaking, sort, and filter by genre, decade, year or picture quality, and pick the view you like, from large posters to a compact list. New files are picked up when you open the app.

| Movies | TV Shows |
|---|---|
| ![Movies page: a grid of film posters with search, sort and filters above](docs/screenshots/movies.webp) | ![TV Shows page: a grid of series posters](docs/screenshots/tv-shows.webp) |
| **Film details** | **Season view** |
| ![Details for one film: artwork, description and play buttons](docs/screenshots/movie-details.webp) | ![Episodes of one season, each with a picture and episode number](docs/screenshots/season.webp) |

Home shows one card per recently added series, never single episodes, so a thumbnail can't spoil one.

### Plays from wherever your files are

Browse DLNA/UPnP servers such as [Beacon](https://github.com/cicalooo/beacon), SMB network shares, and USB drives. You can play anything directly. Only folders you mark show up in your library. If your server is asleep, Harbor can wake it.

![Files & Sources: saved sources on the left, the open folder on the right](docs/screenshots/files-sources.webp)

### Gives you a proper player

- **Picture:** HDR10, HDR10+ and Dolby Vision where your TV supports them, and frame rate matching on TVs that offer it
- **Sound:** passthrough to a soundbar or receiver over eARC, any track from mono to 7.1 mixed to your speakers or headphones, with a mix kept for each output, a night mode that softens loud scenes, and audio delay adjustment
- **Subtitles:** built-in and separate subtitle files, with colour, size, position and timing you can change
- **Series and chapters:** carries on from one episode and season to the next, jumps between chapters, and offers to skip an intro when the file marks one
- **Keep browsing:** press Back and the film moves to a corner while you look around
- **Casting:** send videos and m3u8 streams from phone apps that support DLNA, once you turn it on in Settings

| Player | Subtitles |
|---|---|
| ![A film playing with the progress bar and playback buttons on screen](docs/screenshots/player-controls.webp) | ![The subtitle panel open beside a film](docs/screenshots/player-subtitles.webp) |
| **Playback stats** | **Corner player** |
| ![Playback stats over a film, with a network speed graph](docs/screenshots/player-stats.webp) | ![A film playing in the corner while the Movies page is open](docs/screenshots/player-pip.webp) |

### Fits how you watch

Build your own playlists, or use the ready-made ones for recently played, unwatched and 4K HDR titles. Choose a colour theme, how each page is laid out, and what appears on Home and in the menu.

| Playlists | Settings |
|---|---|
| ![Playlists page: lists on the left, the titles in the selected one on the right](docs/screenshots/playlists.webp) | ![Settings page: ten tiles, each showing its current setting](docs/screenshots/settings.webp) |

### Keeps your TVs in step

Stop a film in the living room and carry on in the bedroom. Harbor can share your watch history, playlists, settings and library folders between TVs through [Beacon](https://github.com/cicalooo/beacon) on your own network. It's off until you turn it on, and each TV chooses what it shares.

![Sync Between TVs settings, with a switch for each thing a TV can share](docs/screenshots/sync.webp)

### Spares you from typing on a remote

Open **Settings → Web Config** and scan the code with your phone to manage sources, playlists and settings there. It's protected by a PIN and turns off when you leave the page.

![Web Config settings with a QR code to scan](docs/screenshots/web-config.webp)

## Install

You need a TV or streaming box with Android TV or Google TV, Android 9 or newer.

Download the `.apk` file from the [latest release](https://github.com/cicalooo/harbor/releases/latest). Then either:

- **Without a computer:** copy it to a USB drive and open it with a file manager app on the TV. The TV will ask you to allow installs from that app.
- **From a computer:** turn on wireless debugging on the TV, then run:

  ```bash
  adb connect <TV_IP>:5555
  adb install -r harbor-<version>.apk
  ```

Installing a newer release over an older one keeps your library and settings.

## Set up

1. **Add your files.** Go to **Files & Sources → + Add** and choose a server, network share or USB folder.
2. **Add a TMDB key.** Get a free one from [themoviedb.org](https://www.themoviedb.org/settings/api) and enter it in **Settings → Metadata (TMDB)**, or from your phone with **Web Config**.
3. **Mark your folders.** In **Files & Sources**, hold **OK** on a folder, choose **Mark as Library Folder**, then **Films**, **TV Shows** or **Auto-Sort** for a mix.
4. **Scan.** Choose **Settings → Library → Scan & Scrape All Library Folders**. Your titles appear in Movies and TV Shows.

## Remote control

| Button | While browsing | While watching |
|---|---|---|
| **OK** | Open or play | Pause or resume |
| **Hold OK** | More options: rename, mark watched, add to playlist, fix a wrong match | Subtitles |
| **Left / Right** | Move, and Left from the edge opens the menu | Skip back or forward, further with each quick press |
| **Up / Down** | Move | Show the controls |
| **Back** | Go back | Move the film to the corner |
| **Hold Back** | Go to Home, or exit if you're already there | |

## Good to know

- **Sync needs Beacon 0.9 or newer.** SMB and USB folders, and SMB passwords, are never synced.
- **Beacon has no login.** Anyone on your home network could read what you sync. That's why sharing your TMDB sign-in is a separate switch, and it starts off.
- **Backup files contain your network share passwords.** Keep them private.
- **Deleting from a network share is permanent.** **Remove from Library** only hides a title. **Delete File from SMB** deletes the file itself.

## Build it yourself

```bash
./gradlew testDebugUnitTest --no-daemon && ./gradlew assembleRelease --no-daemon
```

Run the two steps in that order, not together. The [Build & Deploy Guide](docs/BUILD_AND_DEPLOY.md) explains why, and covers signing and troubleshooting. [Architecture](docs/ARCHITECTURE.md) describes how the app is put together.

## Licence and credits

Harbor is free software under the [GNU General Public License v3](LICENSE). Copyright (C) 2026 Harbor contributors.

This product uses the TMDB API but is not endorsed or certified by TMDB. Other components are credited in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
