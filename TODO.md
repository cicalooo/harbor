# To do

- **Test sync with two TVs.** So far it has only run on one TV, and in an automated test with two simulated TVs. Check Beacon's server ID before the second TV joins. An Android TV emulator might stand in for it.

## Not planned

- **Maybe later:** separate profiles. They would touch the database, sync and Home.
- **Ruled out:** subtitle downloads and Trakt. TMDB stays the only online service. Film collections and custom smart lists too, because they add more than they give, and pictures while seeking, because a second 4K decode is too heavy.
- **Not needed on a trusted network:** a login for Beacon, and encrypted share passwords. Harbor and Beacon are made for a home network you trust.
- **Measured, not worth it:** a quicker launch scan (Beacon lists 75 videos in 0.05 seconds), and HDR and codec labels from Beacon (none of those 75 file names had a wrong 4K, HDR or codec label).
- **Still deferred:** preferring Dolby Vision over HDR10+ on AV1 files that contain both.
- **No cleanup-only pass:** split `PlayerScreen.kt` and `HarborViewModel.kt` only where a pass already changes them.
