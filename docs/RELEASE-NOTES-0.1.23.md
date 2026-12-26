## StreamBridge 0.1.23

StreamBridge version 0.1.23 (version code 123). Android package and iOS bundle:
`com.streambridge.app`.

## 🌐 StreamBridge website and community

[🌐 Visit StreamBridge](https://streambridgeapp.pages.dev) ·
[Telegram](https://t.me/StreamBridge_App) · [Discord](https://discord.gg/T9apykrjW)

StreamBridge 0.1.23 is a Live TV release. The section was brought up to the
behaviour of the reference implementation: an archive you can actually replay, a
guide you can filter down to the channels you watch, names you can correct, and a
set of fixes to long-standing playback and navigation faults across the rest of
the app.

## Changes

### Live TV — your own channel names, numbers and logos

- Rename any channel, set its number, rename a group, and give a channel a logo.
  A name you choose is never cleaned afterwards, so it stays exactly as you typed it.
- **Name cleaning** strips provider decoration from the edges of names: `USA: ESPN HD`
  becomes `ESPN`, and `|US| ESPN` and `ESPN (US)` do the same. Plain words must stand
  alone, so `HD` is not stripped from `XHD` and `4K` is not stripped from `4KIDS`.
- Group names can be cleaned by the same rules, and the cleaning can be limited to a
  chosen set of terms.
- A space alone counts as a separator only when the playlist itself uses it that way:
  `USA ` is treated as a prefix when five or more of that playlist's channels start
  with it, so a lone `USA Network` keeps its name.
- Search, categories and sorting all use the name and group you see, not the
  provider's.

### Live TV — hiding, tags and ordering

- Hide individual channels, whole groups, and whole playlists. A hidden playlist's
  channels never reach the grid, and a favourite that a rule has hidden stays hidden
  rather than reappearing.
- Hide by **group tag** — country, language or any word the group titles share — with
  matching on whole words only. `AR` hides `AR | Arabic` and `Sky Sports AR`, and does
  not touch `Arena`, which is the failure a substring match would produce.
- Channels can be kept individually even when their group matches a hidden tag.
- Channel order is now the playlist's own order by default, with name and channel
  number available as explicit choices. Recently watched always stays in recency
  order, whatever the sort is set to.

### Live TV — archive (catch-up) playback

- A finished programme in the guide now opens the provider's archive through the
  shared player, with the same headers and the same launch path as live playback.
- Supports the `append`, `default`, `shift`/`timeshift`, Xtream and Flussonic archive
  forms, including `{utc}`, `{start}`, `{end}`, `{lutc}` and `{duration}` templates.
- A programme is offered for replay only once it has finished and only while it is
  still inside the playlist's archive window.

### Live TV — recordings, reminders, parental controls and multiview

- Record a channel, or schedule a recording from a guide listing with two minutes of
  padding at each end. A capture that produced a usable file stays playable and is
  marked partial rather than failed.
- Set a reminder on a programme and be notified when it starts.
- Parental controls can lock groups behind a PIN, and locked groups stay out of the
  guide.
- Watch several channels at once in multiview.

### Playback fixes

- A source that ends long before its duration is no longer saved as finished. The
  last position is kept, the title is not marked watched, and you are offered a retry
  or another source.
- An outro timestamp past the end of the file no longer pins the next-episode card
  to a position you can never reach.
- Preloading works correctly before the post-credits skip.
- An installed subtitle font keeps its own line height.

### Other fixes

- Live TV sub-screens and the selected tab survive the app being killed.
- A remembered profile that is not the first one is restored correctly.
- Profile biometric unlock.

### Integrations

- A new in-app **integration credentials** page collects Trakt, Simkl, MDBList,
  AniList and WeTrakr keys, so a build with no compiled-in secret still works.
- Trakt signs in with **PKCE**; a client secret is optional and is only needed for
  applications registered before 2026-10-01.

### Live TV reliability

- A playlist refresh that fails no longer empties a working grid.
- Channels that disappear from a playlist are detected, listed by name, and can be
  restored, so a provider reshuffle does not silently cost you a channel.
- Addon-provided Live TV appears inside the main Live TV experience alongside playlist
  channels, with a per-addon reason shown when an addon contributes nothing.
- M3U parsing was widened for the attribute spellings and header forms providers
  actually ship.
- Added 24/7 channel scheduling, deterministic shuffle-bag playout, episode/title
  matching, next-episode preloading policy, and stall-recovery logic.
- Added low-heap Live TV memory policy, bounded guide cleanup gate, cooperative
  work pacing, playlist retry backoff, multiview initial-channel pane tracking,
  and sports index budget limits.
- Redesigned the mobile Live TV screen with a Now & Next hero card (quick Play,
  Favorites, Multiview and Guide actions), rounded icon-pill section tabs,
  compact filter chips, a compact horizontal channel row layout with monogram
  logo fallbacks, channel numbers, resolution badges (`4K`/`FHD`/`HD`/`SD`),
  catch-up indicators, inline EPG progress bars, and a Multiview quick button.
- Added support for Kodi-style JSON ClearKey `keyids` DRM declarations, a
  catch-up retention cap helper, and a cross-device recording resume/watched
  merge codec.

### Security, stability and tracker fixes

- Removed Debrid API keys from memory and iOS storage at sign-out, and reloaded
  Debrid and Cloud library state safely across profile switches.
- Guarded background plugin refreshes so a cancelled refresh cannot overwrite the
  next profile's plugins or re-save a removed repository.
- Fixed false playback completion when a stream dies mid-way or a seek lands on
  missing data, keeping the real reached position instead of marking items watched.
- Handled video files returned from playlist-style URLs without buffering them in
  memory, and improved numbered opening/ending and movie End Credits chapter matching.
- Prevented off-main-thread Metal layer mutations during iOS video output startup.
- Kept tracker watch history intact when a series gains a new episode, and skipped
  already-watched episodes during multi-episode marks on Trakt, Simkl and MDBList.
- Showed the default primary profile for newly created accounts before setting a PIN.
- Standardized app network User-Agent headers on `StreamBridge/<version>`.

## Downloads

- `androidApp-full-arm64-v8a-release.apk`
- `androidApp-full-armeabi-v7a-release.apk`
- `androidApp-full-x86-release.apk`
- `androidApp-full-x86_64-release.apk`
- `StreamBridge-0.1.23-iOS-unsigned.ipa`
- `checksums.sha256`
- `checksums-ios.sha256`

The iOS IPA is intentionally unsigned so AltStore and SideStore can re-sign it with
your own Apple ID.

**Your Media, Your Way.** Made with ❤️ by Saif.
