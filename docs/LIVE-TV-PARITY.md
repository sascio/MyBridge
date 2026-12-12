# Live TV parity — StreamBridge vs the reference implementation

Internal engineering record for the Live TV port. Companion to
[`CHANGELOG-UNRELEASED.md`](CHANGELOG-UNRELEASED.md).

## What was compared

The reference is the Live TV feature set of Nuvio-One
(<https://github.com/zoga2o3-ops/Nuvio-One>, GPL-3.0): 249 Kotlin files,
~80,500 lines across 20 packages (`branding`, `calendar`, `crash`, `data`,
`home`, `model`, `multiview`, `ondemand`, `parental`, `player`, `profile`,
`record`, `reminders`, `sports`, `stalker`, `startup`, `sync`, `thumbs`, `ui`).

It is an **Android TV app** (`com.nuvio.tv`) built on Views/XML, Hilt and
`androidx.lifecycle` ViewModels. StreamBridge is `com.streambridge.app`, Compose
Multiplatform, Android **and iOS**, and already ships its own Live TV module
(16 files, ~6,300 lines) in `composeApp/src/commonMain/.../features/livetv`.

That difference drives the classification below. A TV-box feature that depends
on Views, Hilt, Android recording APIs or a television launcher cannot be copied
into a multiplatform screen tree, and doing so would break iOS — which the
project scope forbids.

## Status

- **present** — StreamBridge already had it; verified in source.
- **ported** — was missing and architecture-compatible; implemented here.
- **inapplicable** — depends on an Android TV / platform facility StreamBridge
  does not have on iOS, or duplicates functionality StreamBridge already
  provides differently.
- **blocked** — compatible in principle, but the work is disproportionate to this
  pass and is recorded rather than silently dropped.

## Matrix

### Playlists, portals and data

| Feature | Status | Notes |
|---|---|---|
| M3U playlist parsing | present | `LiveTvRepository.parseM3uPlaylist` |
| Multi-playlist management, per-playlist enable | present | `LiveTvPlaylist`, `LiveTvStorage` |
| Xtream Codes portal | present | `LiveTvPortalProviders.fetchXtreamChannels` |
| Stalker portal | present | same file; session/token handling |
| Local playlist file picker | present | `LiveTvPlaylistFilePicker` |
| Per-channel HTTP headers (VLC options, EXTHTTP, KODIPROP) | present | `LiveTvStreamHeaders` |
| Channel cache across restarts | present | `LiveTvCache` (JSON payload) |
| **Archive / catch-up attributes (`catchup*`, `timeshift`)** | **ported** | `LiveTvCatchup`; see below |
| EPG via XMLTV, gzip | present | `LiveTvEpg`, `LiveTvEpgGzip` |
| EPG source list, auto-detect from M3U | present | `parseM3uEpgUrls`, `LiveTvEpgSource` |
| EPG-to-channel matching | present | `matchEpgToChannels`, `normalizeEpgChannelName` |
| EPG database (SQLite) | inapplicable | StreamBridge keeps EPG in a JSON cache; no SQLite layer in `commonMain` |

### Browsing and discovery

| Feature | Status | Notes |
|---|---|---|
| Channel listing and grid/list modes | present | `LiveTvScreen` (grid min cell width) |
| Groups / categories | present | `group`, group filters |
| Search | present | `searchQuery` in `LiveTvScreen` |
| Sorting and filtering panel | present | `LiveTvFilterPanelRow` |
| Favorites | present | `favoriteChannelIds` |
| Recently watched | present | `recentChannelIds` |
| Last-watched channel restore | present | `loadLastWatchedChannelId` |
| Channel logos | present | `logoUrl` |
| Sports events | present | `LiveTvSports` (leagues, competitors) |
| VOD / on-demand catalogue | present | `LiveTvOnDemand` |
| Home-screen Live TV rows | present | `MainAppContent` Live TV tab |
| Per-channel logo library / poster resolution | blocked | Requires a downloadable logo corpus and a resolver service; out of proportion here |
| Launcher channels (TV home integration) | inapplicable | Android TV launcher API; not iOS-compatible |
| Calendar screen / calendar-driven reminders | inapplicable | Depends on Android calendar + TV UI; see reminders |

### Guide and playback

| Feature | Status | Notes |
|---|---|---|
| EPG guide with timeline, now/next | present | `LiveTvGuide`, `LiveTvEpgUi` |
| Current programme + progress | present | `currentProgram`, `progressAt` |
| Programme details | present | `guideChannelId` detail path |
| Live playback through the shared player | present | `PlayerLaunch` (`contentType = "live"`) |
| Stream headers on playback | present | `defaultLiveTvStreamHeaders` |
| **Archive playback of a finished programme** | **ported** | `onCatchupClick` → `PlayerLaunch` with the built archive URL |
| Audio/subtitle track selection | present | shared player (`PlayerLaunch`), not per-feature |
| Aspect ratio and playback settings | present | shared player settings |
| Buffering/error handling and retry | present | shared player |
| **Catch-up availability window (`catchup-days`)** | **ported** | `liveTvCatchupAvailable` |
| Catch-up formats: append/default/shift/xtream/flussonic | **ported** | `buildLiveTvCatchupUrl` |
| Catch-up template placeholders | **ported** | `fillCatchupTemplate` |
| Catch-up clock correction (`catchup-correction`) | **ported** | `correctionHours` |
| Alternative catch-up link forms on retry | blocked | Needs per-provider retry memory in the player; follow-up |
| Multiview (2–4 simultaneous channels) | blocked | 3,820 lines, Android surface composition; needs a player rewrite |
| DVR / recording and scheduling | blocked | 4,721 lines on Android `MediaRecorder`/foreground services |
| Reminders and notifications for upcoming programmes | blocked | Needs platform notification scheduling on both targets |
| Parental controls / PIN for channel groups | blocked | Needs a settings surface and gating across guide, grid and player |
| Crash reporting / report server | inapplicable | StreamBridge has Sentry-based reporting |
| Add-from-phone / restore servers | inapplicable | TV-only companion device pairing |
| Profile handling inside Live TV | inapplicable | StreamBridge handles profiles globally |
| Sync of settings between devices | blocked | Would need a StreamBridge-side sync design, not a port |
| Channel thumbnails pipeline | blocked | Depends on the logo corpus above |

## The ported piece: archive (catch-up)

An EPG is mostly useful for what already aired. StreamBridge could show a
finished programme but not play it, even when the provider keeps an archive.

Ported from the reference's `CatchupUrlBuilder` and M3U `catchup` parsing, as
`composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv/LiveTvCatchup.kt`:

- `LiveTvCatchup` on `LiveTvChannel`, parsed from `catchup`, `catchup-type`,
  `catchup-source`, `catchup-days`, `tvg-rec`, `timeshift` and
  `catchup-correction` (decimal comma accepted).
- URL construction for `append`, `default`, `shift`/`timeshift`, `xc`/`xtream`
  and `flussonic`, including the `?utc=&lutc=` query form and the
  `/timeshift/<user>/<pass>/<minutes>/<stamp>/<id>` path.
- Template filling: `{utc}`, `{start}`, `{end}`, `{lutc}`/`{now}`,
  `{duration}` (and `{duration:N}`), `{offset}`, `{utc:YmdHMS}`-style patterns,
  and the bare `{Y}{m}{d}{H}{M}{S}` fields.
- Availability: a programme must have finished and still fall inside the
  playlist's archive window.

Deliberate differences from the reference:

- `kotlinx-datetime` and `kotlin.time.Instant` instead of
  `java.util.Calendar`/`SimpleDateFormat`, because `commonMain` also compiles
  for Kotlin/Native. The date formatting is written out so both targets produce
  identical bytes.
- Persisted in the existing JSON channel cache (new optional field, so a cache
  written before this change still decodes), rather than in SQLite.
- The guide opens the archive through a new `onCatchupClick` callback; the live
  path is untouched.

Attribution is recorded in `NOTICE`.

## Tests

`composeApp/src/commonTest/.../livetv/LiveTvCatchupTest.kt` — 20 cases covering
attribute parsing, availability windows, every URL format, template
substitution and the server-time-zone path. These run on JVM and Kotlin/Native
(the iOS simulator job executes them, which is what caught the `shift` routing
bug described in the changelog).

## Remaining limitations

Blocked items above are real product gaps, not oversights. The largest are
multiview, recording, reminders and parental controls; each needs Android and
iOS implementations behind a common interface, and none can be satisfied by
copying the reference's TV-only code. They are recorded so a later pass can
scope them honestly instead of assuming parity has been reached.
