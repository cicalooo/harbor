# Web Config page: design

**Why:** today's page has four forms that each ask for the PIN, and nothing already saved can be seen, edited or removed. Typing on a TV remote is slow, so the page should cover the jobs people would rather do on a phone.

**Goals**
- Enter the PIN once, or skip it by scanning the QR code.
- Sources: see, add, edit, test, remove. Playlists: create, rename, reorder, add by search, pin, remove. Settings: the TV's groups, saved as they change.
- Say what removing a source erases (watch history and playlist entries) before it happens.
- Say clearly when the TV has stopped listening, without losing what was typed.

**Not on the page:** backup and restore (backups contain share passwords and the page isn't encrypted), clearing the artwork cache, TMDB account sign-in, adding USB drives.

**Approaches**
1. *One page in the app that sends each change as JSON (chosen).* No reloads, so reordering and searching feel direct. No new libraries.
2. *More server-made forms.* Less script, but a reload per change makes reordering and searching clumsy.
3. *A web framework.* A build step and dependencies for three screens.

**How it fits together**
- `assets/web_config.html`: the whole page. Text from the TV is only ever inserted as text, never as HTML.
- `WebConfigServer.kt`: start and stop, the PIN gate, and one `/api/` entry point, so no request can skip the PIN. The PIN travels in a header and sits after `#` in the QR link, which browsers never send.
- `WebConfigApi.kt`: what each request does, through the functions the TV screens already use.
- `WebSettings.kt`: the settings list, using the TV's own option lists.

**Rules**
- Saved passwords and the TMDB key never leave the TV. An empty password field keeps the saved one.
- Same limits as before: five wrong PINs block the page for 30 seconds, other sites are refused, and the server stops when Web Config closes on the TV.
- The page follows the TV's colour theme and needs no internet.
