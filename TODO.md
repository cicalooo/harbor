# To do

Ideas for future passes, in the order they're planned. Size: **S** is a few lines, **M** is one feature, **L** has several parts or is uncertain.

## Pass 1: Finish 1.2.0

The rest shipped in 1.2.1.

- **Retake screenshots after a redesign (S).** `playlists` now that the badges are fixed, and `web-config`, ideally with the page on a phone. Hide the address, PIN and QR code again.
- **Test sync with two TVs (M).** So far it has only run on one TV, and in an automated test with two simulated TVs. Check Beacon's server ID before the second TV joins. An Android TV emulator might stand in for it.

## Pass 2: Everyday watching

- **Keep shows in Continue Watching (M).** A show leaves the row when you finish an episode. Offer the next unwatched one.
- **Carry on into the next season (S).** Autoplay stops at the end of a season.
- **Don't autoplay another film (S).** When a film ends, the next film in the list starts. Limit this to playlists.
- **Chapters (M).** Marks on the progress bar and a way to jump between them. The installed Media3 version includes MKV chapter support.
- **Skip Intro (S, after chapters).** A button when a file's chapters are named "Intro" or similar.
- **Voice and system media controls (M).** Harbor doesn't register with Android as a media player.
- **Pictures while seeking (L).** A second 4K decode during playback may stutter, so try it on the TV first.

## Pass 3: Finding things

- **Search everything (M).** Only films can be searched. Add shows and episodes.
- **Show the cast (S).** Up to eight names per title are already stored, but never shown.
- **TMDB language (S).** Harbor never asks for a language, so descriptions use TMDB's default.
- **More sorting and filters (S).** By length, last watched, decade and 4K/HDR.
- **Film collections (M).** Group films in the same series. Needs a database update.
- **Your own smart lists (M).** Today there are three fixed ones.

## Pass 4: Speed and safety

- **Cap Beacon's log (S).** It's cleared at each start but has no size limit while running.
- **Automatic tests on GitHub (S).** Run the tests and the build on every push.
- **Save crash details (S).** Store the last crash on the TV and show it in Settings.
- **Quicker launch scan (M).** Every marked folder is rescanned on launch, at most every 30 minutes. Beacon could tell Harbor that nothing changed.
- **Accurate HDR and codec labels (M).** Library badges are guessed from file names. Beacon already inspects each file, so it could report the real values.
- **Password for Beacon (M).** An optional login for the dashboard and sync. Both apps need changes.
- **Encrypted share passwords (M).** On the TV and in backups.

## Not planned

- **Maybe later:** separate profiles. They would touch the database, sync and Home.
- **Ruled out:** subtitle downloads and Trakt. TMDB stays the only online service.
- **Still deferred:** preferring Dolby Vision over HDR10+ on AV1 files that contain both.
- **No cleanup-only pass:** split `PlayerScreen.kt` and `HarborViewModel.kt` only where a pass already changes them.
