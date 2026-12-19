# Upstream integration matrix — beta.4 pin → 1.1.0-beta.7

Internal record for the enhanced/official update pass. Companion to
[`CHANGELOG-UNRELEASED.md`](CHANGELOG-UNRELEASED.md).

## Where StreamBridge actually stands

`docs/UPSTREAM.md` pins StreamBridge at upstream `1.1.0-beta.4`
(`6a4c781f4a90`). The two release targets named in this assignment are the same
lineage:

| Target | Repository | Ref | Commit |
|---|---|---|---|
| `1.1.0-beta-7` | NuvioMobile-Enhanced | tag `1.1.0-beta.7` | `02378b6ff053` |
| `1.1.0 (7)` / `1.1.0-beta.7` | NuvioMobileEnhanced → official NuvioMobile `cmp-rewrite` | tag `1.1.0-beta.7` | same tag |

The official `cmp-rewrite` and the Enhanced fork are the **same Compose code
base**; Enhanced is a fork that carries additional commits. `1.1.0-beta-7` is an
Enhanced-only tag. So there is one delta to evaluate, not two independent ones.

Measured from the pin:

- `6a4c781..1.1.0-beta.7`: **1,258 commits** (234 merges), ~551 files.
- `6a4c781..af12a56` (what issue #424 reports as latest): 248 commits,
  408 files, +20,054 / −3,453.

Both are integration deltas on an identical architecture. That matters: it means
individual commits can be cherry-picked onto StreamBridge without a rewrite,
which is exactly how this repository has been maintained.

## Method

StreamBridge does not merge upstream history; it integrates reviewed source
deltas (`docs/UPSTREAM.md`). The correct unit of integration is therefore a
commit or a small coherent group, not the whole range: 1,258 commits cannot be
applied blind, and applying the range diff wholesale would overwrite
StreamBridge's own customizations and branding.

Each candidate is judged on three things: does StreamBridge already have the
behaviour, is the code architecture-compatible with Compose Multiplatform, and
is the change meaningful to StreamBridge's users.

## Already-present security fixes (verified in source)

These are the highest-value commits in the range. All three were **already
integrated**; the check below is what proves it.

| Change | Upstream commit | StreamBridge state |
|---|---|---|
| Clear stale iOS PIN verifier before replacement | `7707f4af9` | **present** — `ProfilePinCacheStorage.ios.kt` deletes the legacy plaintext key, verifies removal, and fails closed |
| Clear stale Android PIN verifier before replacement | `441b3c9b1` | **present** — `savePayload` removes the previous verifier and cleans up a failed commit |
| Report incomplete profile-lock cleanup | `601cf9422` | **present** — `ProfileRepository` propagates `pinCacheRemoved && biometricRemoved` |

This is the load-bearing finding: the security-relevant part of the delta is
already in. The remaining 1,200+ commits are feature and polish work.

## Commit classification (1.1.0-beta.7 range)

| Class | Representative commits | Status |
|---|---|---|
| Security fix | the three above | already present |
| New feature — Cloud/WebDAV | `15d77bc7d` add WebDAV servers under Integration settings; `bf0cf9882` list WebDAV servers in the Cloud library; `e2a371ca4` list each WebDAV video once | not present; separate feature |
| New feature — calendar | 22 new files under `features/calendar` | not present; see Live TV parity (calendar/reminders blocked) |
| New feature — Usenet | `composeApp/src/*/features/usenet` | not present; needs a backend design decision |
| Bug fix — player iOS | `a39fbe9a0` keep Metal layer changes off mpv's video thread | platform-specific; evaluate separately |
| Bug fix — player | `ad3d1ac7b` keep watch progress when a stream ends far before its duration | candidate |
| Bug fix — downloads | `9da522187` fit expanded Dynamic Island download activity (iOS) | iOS UI, StreamBridge-specific surface |
| UI/UX | `a63fb3260` drop night-mode toolbar toggle for audio panel levels | conflicts with StreamBridge settings layout |
| Feature — streams | `bd4c53007` mark last used source; `809501a22` remember last link when Reuse Last Link is off | candidate |
| i18n | Traditional Chinese, Hungarian, French, Vietnamese strings | low value; StreamBridge maintains its own 31 locales |
| Build | `b727960da` raise iOS release timeout | StreamBridge sets its own (180 min) |
| Chore | version bumps, store publishes | not applicable; StreamBridge has its own release flow |

## Why the range is not applied wholesale

- It would replace StreamBridge's `com.streambridge.app` identity, updater,
  branding and 31-locale string set with upstream's.
- It would revert StreamBridge-owned work that upstream does not have (public
  credential injection, the tracking-provider cards, CloudStream runtime
  selection, the unsigned-IPA pipeline).
- Roughly a third of the delta is Android-TV-adjacent or iOS-only UI that
  StreamBridge does not render.

## What this pass did

- Live TV archive support, ported from the Nuvio-One reference — see
  [`LIVE-TV-PARITY.md`](LIVE-TV-PARITY.md). This is the assignment's headline
  Live TV deliverable.
- Verified, rather than assumed, that the range's security fixes are present.

## Remaining integration work (recorded, not silently dropped)

Cherry-picking the remaining candidates is mechanical but needs one reviewed
change per commit with a build per batch. The clearly valuable ones, in the
order I would take them:

1. `ad3d1ac7b` — watch progress when a stream ends early (shared player, small).
2. `bd4c53007`, `809501a22` — last-used/last-played stream memory.
3. WebDAV cloud integration (`15d77bc7d`, `bf0cf9882`, `e2a371ca4`) as one
   feature branch.
4. Calendar (`features/calendar`) once the Live TV reminders design exists, since
   the two share a data model.

Each needs its own verification pass; batching them blindly is how regressions
enter a player.

## 1.1.0-beta.9 pass (2026-12-17)

Upstream `1.1.0-beta.9` is `0fd2c2881f4bcd0fbe666003ec098cbf54ed5a68`
(Enhanced) / `d800aa160f2fce67f4b9bfabc5b86ff1900b9387` (Official `cmp-rewrite`,
issue #528). The pin in `docs/UPSTREAM.md` is still `1.1.0-beta.4` because this
pass ports individual commits, not the range.

| Ported | Commits |
|---|---|
| External rating provider ordering (settings + per-profile storage + sync key) | `95050f5e7` (`#3007`) |
| Skip button TV parity (swipe, stable alpha, fixed duration) | `075076af6`, `c82aaaaa6`, `b33a8ff16` |
| Subtitle font stable content id, libass external ASS track | `e442dcdd3`, `b116919ff`, `92fb0793c` |
| Position-aware continue-watching resume | `aaceeca8f` |
| Buffering ring, post-splash status bar, jelly tab font | `1f3b54353`, `fbba9a3ad`, `f60d4fe29` |
| `nuvio-engine` 0.1.7 → 0.1.9 (Android AAR + iOS pin) | engine release |
| Torrent/P2P offline downloads (`NuvioStreamMode.DOWNLOAD`, download stream stats, queueing) | `e7256b12c` + engine 0.1.9 |
| Live TV section refresh progress (spinner, tap guard, completion/failure toast) | `802a45810` |
| Download speed sampling at 500 ms with ms-precision rates | beta.9 `DownloadSpeeds.kt` |
| `DownloadItem.bingeGroup` from stream behavior hints | `014d5cee4` |
| AniList title matching without an id mapping, caught-up airing seeds | `7febde4b8`, `ef0569cfa` |
| Supporters' gold app icon and per-icon splash/launch art | `5321f0659`, `cfe16f13b`, `fb0254c8f` |
| Beta.9 base/locale strings, rating-icon PNGs and `strings_cloud_posters.xml` | beta.9 resource tree |

Status after the `ef43385f` integration and its compile fixes — every item the
earlier pass recorded as "not ported" is now present and wired in the tree
except the last one:

| Item | Where it lives now |
|---|---|
| Seek-bar filmstrip / picture-maker tuning | `SeekPreview*.kt` under `features/player` |
| Library status sync / tabs | `features/library/LibraryStatus*.kt` + 3 test suites |
| Trakt snapshot sync rewrite | `features/trakt/Trakt{AddonEpisodeCache,HistoryService,MutationReceipt,RefreshPolicy,SnapshotProjection,SyncEngine,SyncModels,SyncRemote,SyncRepository,SyncStorage,WatchedEpisodeMappings}.kt` + `WatchProgressSourceSettingsOutbox.kt` |
| Simkl rewatch consent / runs | `SimklRewatch{ConsentRepository,Mode,Runs}.kt`, `RewatchPromptHost`, `RewatchRunPosition` |
| Tracking completion bar / player run reporting | `TRACKING_COMPLETION_BAR_PERCENT` in `tracking/TrackingWrites.kt`, used by the player runtime |
| ClearKey add-on DRM | `player/ClearKeyLavfOptions.kt`, `player/ClearKeyDrmSessionManager.kt`, wired in `PlayerEngine.android.kt` / `PlayerEngine.ios.kt` |
| Subtitle RTL BiDi | `PlayerSubtitleRtlFix.kt` (Android), `PlayerSubtitleSyncRtlFix.*`, `iosApp/iosApp/Player/MPVSubtitleRtlFix.swift` |
| Smart Downloads | `downloads/SmartDownloadsManager.kt` and the rest of the 14-file set, wired into the player runtime, settings and profile cleanup |
| Live peer / rate statistics on download rows | `DownloadRows.kt` (`connectedPeers` / `connectedSeeds`) |
| Server original-file downloads (`34324278e`) | **still absent** — no download path in the tree |
| Android storage stats for the custom download folder (`c984d208c`) | `DownloadsStorageStats.android.kt` present, no consumer yet |
| iOS torrent background note (`5c7bfea1c`) | reverted upstream in `284058afd`; not carried, as before |

Also in the beta.9 pass: `DownloadItem.bingeGroup` and the AniList resolver
below are cherry-picks; `values-pl` only supplied the two new download
strings (the rest of the locale gaps are tracked separately).

Post-merge cleanup on `arena/944f306e-mybridge`: the `ef43385f` merge dropped the
consumers of the in-player toolbar customizer (`PlayerToolbarLayout` /
`PlayerToolbarSidePanel` / `LegacyPlayerButtonsSidePanel`), the five
`UsenetPlayback` startup markers plus the first-frame and next-release hooks, and
left duplicate hero and skip-buttons blocks in `HomeRepository.kt` /
`PlaybackInterfaceSettings.kt`. All restored (`b5b39d28`, `556f946d`).
`iosApp/iosApp/Player/MetalLayer.swift` also guards `MTLDrawable.addPresentedHandler`
with `#if !targetEnvironment(simulator)` (`97bcfc16`) because the iOS 26/27
Simulator SDK no longer declares it.

Deliberately not carried: upstream's split Media3 AARs (`lib-common`,
`lib-datasource`, `lib-datasource-okhttp`, `lib-extractor`,
`lib-exoplayer-hls`). StreamBridge pins the Enhanced 1.0.0 Media3 set
(`composeApp/libs/NOTICE.md`, `scripts/verify-enhanced-media3.py`), which
rejects those module names; adding `lib-extractor-release.aar` would break that
gate and overlap the Maven Media3 dependencies. The splash-logo drawables and
`splash_<icon>.json` files are the beta.9 versions so the launch logo matches
the selected icon.
