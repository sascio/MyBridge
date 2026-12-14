# Upstream 1.1.0-beta.4 feature-parity matrix (Stage A)

This is the Stage A assessment for the **Official `1.1.0-beta.4`** integration
(`NuvioMedia/NuvioMobile`). Every upstream change in the delta is classified here
before anything is ported, so "missing" is a decision rather than an oversight.

## Delta under review

| Role | Ref | Commit |
|---|---|---|
| Previous verified pin (Stage A baseline) | `0.6.12-beta` | `4135f96cd29f235b7c412f78dcfc13164c4b1e80` |
| Official target | `1.1.0-beta.4` | `6a4c781f4a901a0c7488f5f8a4c9ac08357dc0ce` |

Delta size, from the GitHub compare API (`4135f96…6a4c781`): **292 commits,
300 changed files — 166 added, 133 modified, 1 renamed.**

Note that 0.6.13-beta → 1.0.0 → 1.1.0 happened in between, so this delta is much
larger than a normal beta bump. Most of the file count is concentrated in five
new feature clusters; the rest of the tree is small edits.

## Disposition categories

| Code | Meaning |
|---|---|
| **IMPL** | StreamBridge already has equivalent behaviour; nothing to port. |
| **MISSING** | Upstream behaviour StreamBridge lacks; a candidate port. |
| **PARTIAL** | StreamBridge has the feature but not this specific fix. |
| **EQUIV** | Upstream changed something StreamBridge implements differently but with the same user-visible result. |
| **PLATFORM** | Android-only (or iOS-only) runtime dependency; cannot be portable as-is. |
| **EXCLUDED** | Deliberately not adopted. |

## Matrix by cluster

### New feature clusters

| Cluster | Files | New | Disposition | Rationale |
|---|---|---|---|---|
| `features/audiosync` (+ `androidx/media3/.../AudioSyncFfmpegDecoder.kt`, `silero_vad_v5_16k.bin`, `audio_sync_NOTICE.md`) | 58 | 58 | **ported; ASR on Android only** | ASR-driven audio/subtitle lip-sync (Sherpa ONNX + Silero VAD + FFT + PCM timestamp tracker). Android runs the full pipeline: the sherpa-onnx AAR is pinned by URL and SHA-256, the VAD asset ships with the app, and the FFmpeg decoder shim feeds the spot reader. iOS ports the spot decode, model download and network monitor through `AudioSyncNativeBridge.swift`, but **the on-device recognizer is unavailable**: sherpa-onnx v1.13.8 publishes no Apple framework (288 release assets, none for iOS), so `supportsRecognizer()` returns false, the settings row reports the model as unsupported, and sync falls back to the mpv-based path. Nothing claims ASR works on iOS. |
| `features/usenet` (+ `strings_usenet.xml`) | 38 | 38 | **MISSING — deferred** | NNTP client, Newznab indexer client, stream ranking/tuning/diagnostics, settings pages. Large, self-contained, and gated by `AppFeaturePolicy`. Deferred for the same reason: it is a whole new source of streams that needs its own review for what it does with user-supplied indexers. |
| `features/autosync` | 21 | 2 | **EQUIV (mostly IMPL)** | StreamBridge already has autosync. The delta is reliability/edge-case hardening (HTTP index, libmpv coordinator, player coordinator). Individual fixes are portable; the whole directory is not a new feature. |
| `features/servers/plex`, `features/servers/silo` (logos, sign-in sheets) | (in `other`) | — | **MISSING — deferred** | Plex and Silo media-server integrations. New sign-in flows and server model. Needs its own credential/security review; not a drop-in. |
| `features/downloads` (8 new files) | 8 | 6 | **MISSING — portable** | `DownloadActionSheet`, `DownloadArtwork`, `DownloadDisplay`, `DownloadRows`, `DownloadSpeeds`, `DownloadWatchStatus`. Pure presentation helpers over the existing download queue. Low risk; good candidate for a follow-up port. |
| `features/player` | 17 | 6 | **PARTIAL** | Player fixes: Matroska chapter loader, `NightModeAudioProcessor`, player source fallback (+2 tests). Testable, isolated changes. Candidate for a follow-up port. |
| `features/details` | 8 | 1 | **PARTIAL** | `EpisodeRatingsAlignment` is new; the rest are parser/model/screen fixes. Small and testable. |
| `features/addons` | 7 | 3 | **PARTIAL** | `AddonEvents` + `AddonHttpTextLimit` + `TrackingAddonConsentDialog`. The HTTP text limit is a robustness fix worth porting. |
| `features/streams` | 1 | 1 | **PARTIAL** | `SmartStream*` ranking/quality/languages/labels settings. StreamBridge has its own stream selection, so adopting upstream's ranker wholesale would change playback behaviour. Excluded as a wholesale replacement; individual grading fixes only. |
| `core/ui` | 4 | 2 | **PARTIAL** | `MappedState` is a small state helper; `MixedDirectionTextTest` is a test. `Components.kt` / `DropdownChip.kt` edits are incremental. |
| `core/format` | 3 | 0 | **PARTIAL** | `ReleaseDateDisplay` fixes (already identified as a clean take). |
| `home`, `library` | 8 | 0 | **PARTIAL** | Repository and screen fixes. Each needs an individual read; none is a new feature. |
| `p2p`, `debrid`, `core/sync`, `core/storage`, `membership`, `party`, `plugins` | 11 | 0 | **PARTIAL** | Small fixes. Notably `LocalAccountDataCleaner` and `MediaServerSync` touch storage/sync, which StreamBridge owns its own version of — see the security note below. |

### Platform, build and asset changes

| Item | Files | Disposition | Rationale |
|---|---|---|---|
| `composeApp/libs/*.aar` | 4 | **SPLIT** | The Media3 modules stay excluded: StreamBridge ships the Enhanced 1.0.0 set hashed by `scripts/verify-enhanced-media3.py`, and the Official split modules overlap the Maven Media3 dependencies. `nuvio-engine` **is** adopted at `0.1.7`, because the ported P2P code needs `NuvioStorageMode` and `NuvioEngineConfig.memoryStorageCapacityBytes`, which `0.1.6` does not have. The iOS pin follows in `scripts/prepare-ios-dependencies.sh`. |
| `baselineprofile/` + generated baseline profiles | 6 | **ADOPTED** | The Gradle plugin and build type were already present; only the committed profiles and the `baselineProfiles` source directory were missing. Both are now wired, so release builds compile them. Regenerating them needs a device benchmark run and is a separate change. |
| `androidApp/src/benchmark/` | 2 | **PLATFORM** | Benchmark-only variant. Excluded. |
| `androidApp/.../AsrOrtCompatibilityTest.kt` | 1 | **PLATFORM** | Only meaningful with the audiosync port. Deferred with it. |
| `composeApp/compose_stability_config.conf` | 1 | **PLATFORM** | Compose compiler stability config. Could be adopted, but it changes compiler behaviour globally; needs A/B checking. Deferred. |
| `.github/workflows/android-release.yml`, `update-store-source.yml` | 2 | **EXCLUDED** | StreamBridge has its own release pipeline (verified gate, signing continuity, Telegram ledger). Upstream CI is not applicable. |
| Localisation: `values*/` (+ `zh-Hant`, `iw`, `uk`) | ~60 | **MISSING — deferred** | Takes, as strings only, once the features they label exist. A translation of a page that does not exist would add dead resources. Exception: translatable strings for *existing* StreamBridge pages are safe to take individually. |

### App-shell files

`App.kt`, `AppGate.kt`, `AppShellComponents.kt`, `DownloadsDestinations.kt`,
`LaunchScreen.kt`, `MainAppContent.kt`, `PlayerDestination.kt`,
`StreamDestination.kt`, `StreamLoadingScreen.kt`, `MainActivity.kt`,
`NuvioApplication.kt` are modified. These are the exact files where StreamBridge
carries its own branding, navigation modes, CloudStream gating and credential
initialisation, so each is **EQUIV/PARTIAL** and resolved per hunk rather than
copied. Copying these wholesale would regress StreamBridge-owned behaviour.

## Security note

Two upstream changes touch areas StreamBridge treats as security boundaries:

- `core/storage/LocalAccountDataCleaner.kt` — StreamBridge extends this to clear
  integration credentials on account deletion. The upstream version does not, so
  it is **PARTIAL** and must be merged, not replaced.
- `core/sync/MediaServerSync.kt` — sync payload handling. Reviewed on its own;
  StreamBridge's profile scoping is preserved.

Neither is in the 0.1.22 scope below.

## 0.1.22 scope decision

Delivered in this release:

- **Integration credential architecture** (Stage D), which is StreamBridge-owned
  and independent of this delta: device-stored developer credentials, the
  Settings → Integrations → Integration credentials page, read-only connection
  tests, Trakt PKCE sign-in, and `docs/INTEGRATION_CREDENTIAL_SETUP.md`.
- Release plumbing needed for the 0.1.22 version bump and for the build to
  compile and verify: the runtime-config generator fix, the credential CI guard
  corrected to distinguish real credentials from public defaults, and the
  release gate deriving its expected identity from
  `streambridge.version.properties` instead of pinning a version.

Deferred to a follow-up, in this order (each is self-contained and independently
testable):

1. `ReleaseDateDisplay` / `AirDateUtils.formatShortReleaseDate` fixes.
2. `MdbListProgressProjection` MOVIE-only fix and the shared completion threshold.
3. `downloads/*` presentation helpers (6 new files).
4. `AddonHttpTextLimit` robustness fix.
5. `EpisodeRatingsAlignment`.
6. `features/player` fallback and chapter-loader fixes.
7. `features/audiosync` as its own reviewed change (dependency + asset review).
8. `features/usenet` as its own reviewed change.

Not planned: baseline profiles, upstream AAR bumps, upstream release CI,
wholesale `SmartStream` replacement, Plex/Silo until they are scoped as their own
feature work.

This ordering is deliberate: everything in the deferred list is a change to code
StreamBridge already ships, so each can be verified against existing behaviour
instead of requiring a new dependency to be trusted first.
