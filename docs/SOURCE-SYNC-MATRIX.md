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
