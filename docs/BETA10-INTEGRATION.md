# StreamBridge 0.1.23 source integration — 1.1.0-beta.10

Base: `913e2899e33e3a982a8882f45c3107c8eba0a372` on `arena/944f306e-mybridge`.
Reviewed source range: `0fd2c2881f4bcd0fbe666003ec098cbf54ed5a68` → `a798470469fdc1c2ab495d8d07891ca4ee6a8a70` (63 commits, 199 changed files).
Source and required attribution are retained in NOTICE; no upstream release/store identity or version bump was copied. Current StreamBridge app version remains 0.1.23.

## Delta reconciliation

Applied the source-level range with three-way reconciliation, preserving app identity, credential wiring, local profile data, existing downloads and Live TV enhancements. The upstream store beta metadata and version file are intentionally excluded; the external supporters page does not exist in StreamBridge. Its one-line scroll-container change is not applicable. Duplicate localized resources were reconciled by key rather than replacing complete locale files. MDBList scrobble attribution uses StreamBridge.

## Live TV inventory

| Source subsystem | Integration |
|---|---|
| Playlist file picker, portals, stream headers, cache and storage | Existing fork implementations retained |
| Channel models, repository and guide | Existing fork implementation retained; source changes outside these files reconciled |
| EPG UI | Updated sheet scrolling / short-window layout, catch-up and reminders retained |
| Category filter | Ported searchable, safe-area-aware bottom sheet with selection; retains recents, favorites and custom-group controls |
| On demand | Updated lazy sheet scrolling |
| Sports sources, event matching | Ported catalog discovery, source settings, parsing, refresh, matching and addon chips; integrated into dedicated Sports event page as well as inline list |
| Sports hub / guide matching | Existing score delay, standings, highlights, follows, parental gate, multi-view and recording integrations retained |
| Live TV settings | Added Sports Sources toggles; existing channel-source and visibility controls retained |

All 16 shared Live TV source filenames from the reference are represented in the fork, alongside the fork's additional Live TV modules. This is an inventory, not proof of physical-device feature parity. Previously documented limitations (provider-specific playback, platform-specific DVR, cross-device sync and device verification) remain until verified. See LIVE-TV-PARITY.md.

## Validation requirements

Run source preflight, script suite, full Android build, common tests, iOS simulator tests and Live TV instrumentation. Physical Android validation must include category picker, sources, guide, EPG, sports addon event details, catch-up, multiview, recording and controls/navigation. No publish, merge, tag or production credential changes as part of this patch.
