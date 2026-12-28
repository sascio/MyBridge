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
- **blocked** — historical label in the matrix for gaps not implemented at the
  time of comparison. It does not mean the feature is technically impossible;
  see the current evidence below.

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
| **Assign a channel to a guide channel by hand** | ported | Searchable, source-scoped XMLTV picker on channel actions; a choice is profile-scoped and can be reset to automatic. Local tests passed; the latest Android replay is still pending. |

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
| **EPG guide: group column, group picker, programme info** | partial | Compose guide with channel groups, forward date/time navigation and programme actions. The Android guide fixture has passed; the latest manual EPG assignment replay and the full reference guide are not established. |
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
| Alternative catch-up link forms on retry | ported | `catchupUrlAlternatives` attaches a bounded set of links to the launch; `PlayerRuntimeFallbackSources` retries without losing channel headers or archive identity. Provider-specific playback remains unverified. |
| Multiview (2–4 simultaneous channels) | ported | `features/livetv/multiview/` — up to four tiles, each its own `PlatformPlayerSurface` engine instance with `liveStream`, one audible tile, tap to hear / tap again to open. Selection rules are a pure model (16 tests). Bounded by device decode capability, not by platform |
| DVR / recording and scheduling | partial | Manual, guide, series and repeating captures, exact windows, partial recovery and cross-profile scheduling are implemented. The Android fixture suite covers these paths with local streams; iOS app, background wakeups and provider behavior remain separate verification. |
| Reminders and notifications for upcoming programmes | ported | `features/livetv/LiveTvReminders.kt` — offer from the guide sheet, due a minute before and for ten after, Watch tunes the channel through the parental gate (11 tests). Surfaces while Live TV is open rather than as an OS notification, so no background wake-up is claimed |
| Parental controls / PIN for channel groups | ported | `features/livetv/LiveTvParental.kt` — PIN locks named groups and optionally adult-looking ones, enforced at the single place a channel can start, session-scoped unlock, managed in Live TV settings (11 tests) |
| Crash reporting / report server | inapplicable | StreamBridge has Sentry-based reporting |
| Add-from-phone / restore servers | inapplicable | TV-only companion device pairing |
| Profile handling inside Live TV | partial | Playlist, guide, parental settings, session unlocks, and `LiveTvRecorder` (`recordingsByProfile`, `repeatsByProfile`, `seriesByProfile`, `onProfileChanged()`) are profile-scoped and isolated on profile selection; all paths still need multi-profile device verification. |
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
and its resolver, launcher channel rows, crash reporting server, add-from-phone pairing, and cross-device settings sync.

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


### Current branch evidence (through `17a39d0`)

| Area | What is implemented | Verification and remaining scope |
|---|---|---|
| Custom groups | Filtered bulk selection, drag ordering for groups/members, accessible move actions, and a single scroll surface for form and results. Individually hidden channels/playlists and PIN-locked channels are not offered in the picker. | [Android replay at `63c8950`](https://github.com/sascio/MyBridge/actions/runs/49547812435/job/152553659709) still failed selecting the hidden-provider-group channel in the editor after IME Done (line 202). The failure recurred at the same action in the [`5571420` run](https://github.com/sascio/MyBridge/actions/runs/49549469870/job/152559502652) (line 288). The single-scroll viewport and targeted search/drag replay are newer; do not count them as passed. Full provider-group ordering remains a separate gap. |
| Add-on channels | Discover `tv` catalogs, page through them, keep profile-scoped rows on transient failure, and restore installed sources even when their manifest cannot be fetched on startup. Tune with stream headers; disabling or removing a source hides its rows. | In [the `b60cab0` Android dispatch](https://github.com/sascio/MyBridge/actions/runs/49548300591/job/152555389045), the add-on pagination/outage/header-bearing playback case and 15 other cases passed; the group case failed at line 254, so the suite was red. The expanded offline cold-load, disable/re-enable and removal replay is not yet verified on-device. |
| Manual XMLTV assignment and logo override | The channel action menu can assign an XMLTV listing, disambiguate equal channel IDs by source, restore automatic matching, or set a logo URL. Unmatched channels can open the guide editor without already having an EPG. | Local source-isolation, fallback and stored-format tests passed. A new Android case imports an unmatched fixture, selects the guide, verifies programme data and resets to auto. Device result pending. The reference's downloadable logo library is not implemented. |
| Protected playlists | Compatible Enhanced Kodi DRM metadata is carried per channel, including channel changes, catch-up and multiview. Android uses Media3 for ClearKey and device-supported Widevine/PlayReady. License requests use the system trust store and do not inherit stream headers. iOS supports local ClearKey via its mpv bridge in source, not Media3 license systems. Protected channels are not offered to the recorder, Cast or external players that do not receive DRM metadata. | Parser and JWK tests passed. The encrypted fragmented-MP4 fixture decoded with its key and did not decode without it in FFmpeg. Its decoded-playback case passed on [Android at `5571420`](https://github.com/sascio/MyBridge/actions/runs/49549469870/job/152559502652), where the custom-group case was the only fixture failure. This does not verify iOS playback or the newer Android suite. Widevine/PlayReady need a compatible device and provider license; the current iOS engine does not implement their license exchanges. |
| Sports | Session pins (three at most), spoiler-gated/delayed score overlays, and official finished-game clip rows from ESPN, NHL and MLB, including lazy NHL clip resolution and the regular player. | ESPN/MLB fixture parsers passed locally. No official endpoint or device playback result yet. Source-equivalent YouTube discovery, additional feed/card coverage and notification delivery still need work or verification. |
| Public provider | Opt-in Android smoke test imports the public playlist, searches the channel UI, uses the production tune preparation and requires decoded video with an advancing clock. There is no provider-specific code in the app. | `https://lodalahsun.com/` failed from the sandbox with curl 35 (`SSL_ERROR_SYSCALL`). [The separate Android provider run](https://github.com/sascio/MyBridge/actions/runs/49548450904/job/152555919952) reported “no playable channel list returned”; import did not succeed and playback was not reached. The smoke test was tightened to wait for an import or error explicitly, and a fresh run was queued. Neither failure identifies the provider's actual format or proves incompatibility. |

- **Local:** `scripts/kotlin-test.sh` — **824 passed, 0 failed**.
  `scripts/tests/run-tests.sh` passed, including the runner, instrumentation-report
  and changelog self-tests. The source preflight passed across 53 changed Kotlin files. These are not
  Android/Native compilation or screen/playback evidence.
- **Android:** [build/regression run](https://github.com/sascio/MyBridge/actions/runs/49552991395)
  and [Android dispatch](https://github.com/sascio/MyBridge/actions/runs/49553000449) /
  [Android dispatch](https://github.com/sascio/MyBridge/actions/runs/49553000608)
  cover the required emulator suite and separate provider smoke test. No latest
  Android regression pass was available when documented. The required suite
  includes 19 cases and still needs a green run on the latest code.
- **iOS:** [Kotlin/Native and Swift simulator run](https://github.com/sascio/MyBridge/actions/runs/49553000457)
  queued when documented. App launch in the simulator would not, by itself,
  verify actual background delivery, a recording deadline or licensed playback.
  iOS schedules background tasks at the OS's discretion; Android TV launcher
  integration cannot be reproduced on iOS. Neither limitation excuses remaining
  compatible product work or an unverified iOS build.

Full parity and release readiness have **not** been established. No merge, tag,
release, APK/IPA publication or announcement was made in this work.

### Nuvio-One 1.2.0-beta.7.5 / 1.2.0-beta.7.6 multiplatform additions

Standalone pure-Kotlin policy and schedule modules ported into `commonMain` with
`commonTest` unit coverage (zero JVM APIs), ready for runtime/UI wiring in a
follow-up pass rather than claiming end-to-end custom 24/7 channel UI parity:

| Area | Ported file | Scope |
|---|---|---|
| 24/7 series schedule & shuffle bag | `features/livetv/series/LiveTvSeriesSchedule.kt` | Pure-Kotlin `LiveTvSeriesEpisode`, `LiveTvSeriesSlot`, deterministic seeded shuffle-bag playout, `nowNextAt`, `programsInWindow`, and runtime parser (zero JVM APIs) |
| 24/7 playback, preloading & stall recovery | `features/livetv/series/LiveTvSeriesPlaybackPolicy.kt` | `STALL_MS`, `RECONNECT_MS`, `MAX_RECOVERY_TRIES`, `RECOVERED_MS`, `recovery()`, `stallLimit()`, `chooseLink()`, `queueNext()`, `episodeEnding()`, `playOut()`, `startOf()`, and strict show/episode/IMDB conflict rejection (`filterAndRank`) |
| Low-heap memory policy & pacing | `features/livetv/LiveTvMemoryPolicy.kt` | `LiveTvMemoryPolicy`, bounded `LiveTvGuideMemoryGate`, and cooperative coroutine `LiveTvWorkPacer` |
| Playlist retry backoff | `features/livetv/LiveTvPlaylistRetryPolicy.kt` | 5–60 minute exponential retry window for transient playlist/EPG failures |
| Multiview initial channel queue | `features/livetv/multiview/LiveTvMultiviewInitialChannels.kt` | Deduplicates launch panes, selects initial layout, and tracks pending pane assignment/cancellation |
| Sports channel index budget | `features/livetv/sports/LiveTvSportsChannelIndex.kt` | Row and byte budgets for optional Sports channel search indexing |

Test fix: `LiveTvFixturePlaybackTest.customGroupCanShowAChannelFromAHiddenProviderGroup`
previously matched the search `OutlinedTextField` containing `"Fixture Sport"` instead of
the toggleable checkbox row (`expected:<[live:...:1]> but was:<[]>`); it now targets
`hasText("Fixture Sport") and isToggleable()`.

### Nuvio-One-M 1.1.0-beta11.1 mobile Live TV UI & core additions

Ported from `zoga2o3-ops/Nuvio-One-M` (`1.1.0-beta11.1`, `84d55096d`; `1.1.0-beta11 -> 1.1.0-beta11.1` had zero Live TV file changes) using StreamBridge theme tokens in `commonMain` so Android and iOS share the same layout and behavior:

| Area | File(s) | Scope |
|---|---|---|
| Mobile Now & Next hero + monogram fallback + quality badge | `features/livetv/LiveTvNowNextHero.kt` | Gradient Now & Next hero card (channel logo/monogram, current show/category, time range, Play pill, 4dp progress bar, Favorites/Multiview/Guide quick chips), `LiveTvMonogramLogo`, and `liveTvQualityBadge` (`4K`/`FHD`/`HD`/`SD` whole-word match) |
| Rounded icon-pill section tabs | `features/livetv/LiveTvScreen.kt` (`LiveTvSectionTabs`) | Icon + label pills for Channels, Guide, Sports, On Demand, plus an icon-only Recordings shortcut pill (`live-tv-section:recordings`) |
| Compact channel rows & 16:10 grid | `features/livetv/LiveTvScreen.kt`, `LiveTvPanelFilterChip.kt` | Horizontal row cards (`66x48dp` monogram logo, separate muted channel number, quality badge, catch-up indicator, inline EPG progress + Next line, direct tap-to-tune, compact favorite + guide buttons), `16:10` grid tiles, `Channels <count>` header with Grid/List toggle, Multiview `SmallFloatingActionButton`, and compact `8dp` filter chips |
| Kodi JSON ClearKey parsing | `features/livetv/m3u/M3uDrm.kt`, `M3uPlaybackDrmTest.kt` | Parses `drm={"org.w3.clearkey":{"license":{"keyids":{...}}}}`, `license.keyids`, top-level `keyids`, and `drm_legacy` fallback into `"kid:key"` pairs |
| Catch-up days cap helper | `features/livetv/LiveTvCatchup.kt` | `applyLiveTvCatchupDaysCap(catchup, capDays)` pure helper with unit tests |
| Recording resume & watched codec | `features/livetv/recording/LiveTvRecordingResumeCodec.kt` | Pure-Kotlin stored-value format (`<pos>,<dur>,<ts>`, `W,<ts>`, `X,<ts>`) and cross-device merge rules (zero JVM APIs), tested in `LiveTvOneMAdditionsTest.kt` |

### Upstream release audit (`2026-12-26`)

- **Nuvio Official `1.1.0-beta.11` (`d1f88ea7`):** Core PRs ported in `84365bb`. Intentionally skipped: `#3138` (StreamBridge's 8 MB stack thread in `PluginRuntime.ios.kt` is stronger) and `#3114` (preserves StreamBridge's `TraktRefreshCoordinator`), plus optional i18n packs and `store-beta.json`. Post-`beta.11` commits on `cmp-rewrite` through `b44e8039` (`bb409992`, `#3026`, `#3101`, `#3044`) are left for a follow-up sync so this release tracks the `beta.11` tag cleanly.
- **Nuvio Enhanced `1.1.0-beta.11` (`a69544a0`):** Post-`beta.10` fix `54630d1a` is ported. The two Enhanced-only commits in `beta.11` are intentionally not ported: `99e7cffd` (adds "Enhanced" branding to the launch animation, excluded for StreamBridge identity) and `812ba940` (targets upstream Lottie `LaunchAnimation.kt`; StreamBridge uses `StreamBridgeBrandLockup` in `AppIntroContent.kt`).
- **iOS simulator test fix:** `AppUpdaterRepository.selectUpdate` and `chooseBestApkAsset` accept an optional `packageExtension` parameter (defaulting to `AppUpdaterPlatform.packageExtension`) so `AppUpdaterRepositoryTest` validates both `.apk` and `.ipa` selection on Kotlin/Native.
