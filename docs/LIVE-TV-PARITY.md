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
- **ported** — source implementation exists; this label is not device or parity verification.
- **inapplicable** — depends on an Android TV / platform facility StreamBridge
  does not have on iOS, or duplicates functionality StreamBridge already
  provides differently.
- **partial** — source integration exists but functionality or parity is incomplete.
- **blocked** — compatible in principle, but not implemented in this pass.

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
| **Assign a channel to a guide channel by hand** | blocked | Needs the parsed guide's own channel list, which `LiveTvEpgGuide` does not keep (it maps names straight to programmes). A per-channel EPG override table would have to be added to the guide model and to the guide cache. The reference's panel is also a TV side-panel with focus handling; on a phone the same thing is a searchable list. Recorded rather than half-built |

### Browsing and discovery

| Feature | Status | Notes |
|---|---|---|
| Channel listing and grid/list modes | present | `LiveTvScreen` (grid min cell width) |
| Groups / categories | present | `group`, group filters |
| Search | present | `searchQuery` in `LiveTvScreen` |
| Sorting and filtering panel | present | `LiveTvChannelControls` with `LiveTvPanelFilterChip` |
| **Hide a channel or a group** | **ported** | Channel sheet menu → hide channel / group; listed in settings with per-entry Show and Show all. Applies to the grid and the guide through `LiveTvVisibilityRules` (5 tests in `LiveTvFilterWiringTest`) |
| **Channel rename, number, group rename, chosen logo** | **ported** | Channel sheet menu, stored per profile via `ChannelDisplayOverridesCodec` (11 tests). Applied in `applyChannelDisplayOverrides` |
| **Channel list order (playlist / number / name)** | **ported** | `LiveTvChannelSort`; set in Live TV settings → CHANNEL LIST |
| **Group tag filter ("US", "4K", …)** | **ported** | `LiveTvGroupTags.scan` + a switch per tag in Live TV settings; a tag is a whole segment or word, never a substring |
| **Provider decoration removal (`nameCleaning`)** | **ported** | `ChannelNameCleaning`; storage and model wired, edited in settings |
| **EPG guide: group column, group picker, programme info** | blocked | The reference's TV guide is a 5,300-line screen built for a remote; StreamBridge's guide is a compact list with a per-channel sheet. The behaviour it provides (now/next, programme info, archive, reminders, recording) is present |
| **Logo side panel / logo sources** | blocked | Depends on the logo corpus above; a viewer-picked logo URL is honoured (`channelLogos`) |
| Favorites | present | `favoriteChannelIds` |
| Recently watched | present | `recentChannelIds` |
| Last-watched channel restore | present | `loadLastWatchedChannelId` |
| Channel logos | present | `logoUrl` |
| Sports events | present | `LiveTvSports` (leagues, competitors) |
| **Sports channel matching engine (guide, channel name, network, user picks)** | **ported** | `LiveTvSportsMatcher` — the reference `SportsMatcher`'s four steps and scores: guide show 100, channel name 95, ESPN network 62/52, the network's own pick 75, the viewer's pick 200 / team 150 / competition 140, blocked channels left out. Ranking by picks, preferred groups, region, confidence, quality. Reads the guide through `LiveTvSportsGuideScan`; a half-hour's finds are kept between searches. 25 cases in `LiveTvSportsMatcherTest` |
| **Sports screen (hub, game page, My Teams, tables, league networks, picker)** | partial | A Compose destination connects the matcher, event pages, standings, follow picker and matched-channel playback. Parity and actual rendering/playback are not verified; feeds, settings, reminders, localization and other reference behaviors remain incomplete. |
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
| Multiview (2–4 simultaneous channels) | ported | `features/livetv/multiview/` — up to four tiles, each its own `PlatformPlayerSurface` engine instance with `liveStream`, one audible tile, tap to hear / tap again to open. Selection rules are a pure model (16 tests). Bounded by device decode capability, not by platform |
| DVR / recording and scheduling | partial | `features/livetv/recording/` contains manual and guide-scheduled transfer code, statuses and a recordings screen. Profile isolation, cold-start scheduling, stopping/playing partial captures and real streams are not verified and need fixes. |
| Reminders and notifications for upcoming programmes | ported | `features/livetv/LiveTvReminders.kt` — offer from the guide sheet, due a minute before and for ten after, Watch tunes the channel through the parental gate (11 tests). Surfaces while Live TV is open rather than as an OS notification, so no background wake-up is claimed |
| Parental controls / PIN for channel groups | ported | `features/livetv/LiveTvParental.kt` — PIN locks named groups and optionally adult-looking ones, enforced at the single place a channel can start, session-scoped unlock, managed in Live TV settings (11 tests) |
| Crash reporting / report server | inapplicable | StreamBridge has Sentry-based reporting |
| Add-from-phone / restore servers | inapplicable | TV-only companion device pairing |
| Profile handling inside Live TV | partial | Some settings use profile-scoped storage. Playlist, guide, parental settings and session unlocks are reset on profile selection. The recordings repository still needs profile-switch isolation, and all of this needs device verification. |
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

All in `composeApp/src/commonTest/.../livetv`, so they run on the JVM and on
Kotlin/Native (the iOS simulator job executes the same suite):

| File | Cases | Covers |
|---|---|---|
| `LiveTvCatchupTest.kt` | 20 | attribute parsing, availability windows, every URL format, template substitution, the server-time-zone path |
| `LiveTvParentalTest.kt` | 11 | PIN gating, per-group locks, adult-name matching and its false positives, session unlock |
| `LiveTvRemindersTest.kt` | 12 | due window, ordering, no repeats, pruning, toggle semantics |
| `recording/LiveTvRecordingModelTest.kt` | 15 | padding, scheduling, start/stop selection, partial vs failed, staleness |
| `multiview/LiveTvMultiviewModelTest.kt` | 16 | no duplicates, audio never lost, layout stability, cycle, swapping |

The catch-up suite is the one that caught the `shift` routing bug described in
the changelog.

## Remaining limitations

Platform coverage differs by feature. Android emulator fixtures cover HLS playback,
recording, and partial recovery; they do not establish device parity. Known limitations:

- **Multiview** is bounded by device decode capability; behavior when a device
  cannot sustain all tiles has not been demonstrated.
- **Recording** uses Android WorkManager and iOS BGProcessing in addition to the
  foreground timer. Android emulator fixtures cover exact-window recording and
  representative HLS recovery. iOS background work is opportunistic, not a
  guarantee of recording at the requested start time; iOS playback and recovery
  still need device verification.
- **Reminders** retain their in-app Watch and Dismiss actions. Android schedules
  permission-gated WorkManager notifications, and iOS schedules permission-gated
  local notifications. Only the selected profile's next 16 alerts are queued;
  sports team reminders use events from the last loaded feed. Notification taps
  open the app without bypassing the player or parental gate. Background delivery
  and profile-switch cancellation still need platform verification.
- **Parental controls** unlock for the session only. Closing the app re-locks, and
  no PIN derivative is stored anywhere beyond the profile-scoped settings blob.

Still recorded as blocked or inapplicable, unchanged: the per-channel logo corpus
and its resolver, alternative catch-up retry forms, launcher channel rows, crash
reporting server, add-from-phone pairing, and cross-device settings sync.

### Sports destination and playlist retry — work in progress

The Sports tab now routes to a dedicated Compose hub with event pages, following,
standings and matched-channel playback with parental checks. It uses the full feed
models rather than reconstructing team IDs. This is an initial integration, **not
full Sports parity**: broader feed coverage, reminder delivery verification, complete
follow/settings controls, localization and device verification remain to be completed.
Multiview controls are connected in source, but playback and parental behavior need
device verification. The local pure-Kotlin harness does not compile this UI.

Playlist address completion and a player-agent retry for HTTP 403/406 have been
added, with tests. Access to a particular provider and end-to-end playback still
require verification on a network and device that can reach that provider.
