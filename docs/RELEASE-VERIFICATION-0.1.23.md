# Release verification — 0.1.23 (123)

Running record, written while the release is being prepared. Nothing here has been
published, tagged or announced.

## Version

`scripts/verify-release-target.sh --tag v0.1.23 --commit <sha>` passes on the tree:

```
Verified release target: tag=v0.1.23 version=0.1.23 code=123 commit=09ae45d
```

The gate checks the version file, the Xcode version, the README banner, the highlights
heading, the planned IPA name, the release workflow's tag default and tag trigger, and
the release notes' header, version line and required download entries. All of them
agree, which is what makes a release labelled 0.1.23 unambiguously 0.1.23.

## Android

- `Run unit tests`: **success** on `5d34d8c9` (run `50257455456`).
- `TraktHistoryServiceTest` failed intermittently on two consecutive commits. The
  cause was a real race, not a flaky assertion: `refreshAsync` read the profile
  generation after suspending, so a refresh queued before a sign-out or profile
  switch could adopt the next generation and overwrite the next snapshot. The target
  is now captured when the refresh is requested, with a regression test in
  `TraktSyncRepositoryTest`.
- The `1.1.0-beta.9` integration pass also repaired the failures from run
  `50229968349`: the episode rating fallback in `DetailSeriesContent`, the `pt`/`ru`
  party strings, the `openPreview` preload that touched `Dispatchers.Main`, the
  download scheduler's `restore()`/subtitle ordering, and the duplicated iOS
  `PlayerSettingsStorage` accessors.
- APK identity from the built artifact, not the config:

  ```
  androidApp-full-arm64-v8a-release.apk
  package=com.streambridge.app version_name=0.1.23 version_code=123
  ```

  That is the check that matters after a bump: the version reached the bytes.

## iOS

- `iOS simulator Kotlin tests`: **success** on `5d34d8c9` (run `50257498388`), which
  compiles and runs the shared `commonTest` suite for Kotlin/Native.
- That job caught three iOS-only defects during this pass, all fixed: `putIfAbsent`
  (JVM-only), duplicated `PlayerSettingsStorage.ios.kt` accessors, and backticked
  `commonTest` names containing commas/parentheses that Kotlin/Native rejects as
  symbol names. The source preflight now reports all three.
- That job is also what found the first real iOS-only defect in this pass: `putIfAbsent`
  is a JVM-only `Map` extension, so `commonMain` compiled for Android and failed for
  Kotlin/Native with `Unresolved reference 'putIfAbsent'`. Replaced with a membership
  check that keeps the same first-writer-wins behaviour.
- The Kotlin source preflight now reports JVM-only members in `commonMain`
  (`putIfAbsent`, `computeIfAbsent`, `computeIfPresent`, `@Synchronized`), with three
  tests: reported in `commonMain`, accepted in `androidMain`, ignored in a comment.

## Script suite

`scripts/tests/run-tests.sh`: **all groups pass**, including the version-wiring group,
after two stale literals were removed (`scripts/ios-signing.py`'s `--version` default and
the pinned version in the APK identity fixtures).

## Not yet done

- The draft release itself: `release-draft.yml` triggers on the `v0.1.23` tag push
  (or a manual dispatch with `tag: v0.1.23`). The v0.1.22 run (`47204888012`) shows
  the production keystore secrets are configured, so both the production-signed APKs
  and the unsigned IPA can be attached once the tag exists.
- Nothing is published automatically: the release is created with `--draft` only.

## The assemble step, and a mistake worth recording

Three dispatches in a row sat in `Assemble Nuvio full debug and release APKs` for
between 50 and 80 minutes, and I cancelled two of them on the theory that the runner was
wedged. The workflow says otherwise, in a comment above the job:

> Without a cap a wedged Gradle daemon holds the job open indefinitely: one run sat in
> "assemble" for five hours while the same build finished in twenty minutes elsewhere.
> `timeout-minutes: 240` rather than 120: a run on main with a cold Gradle cache spent
> 109 minutes in the assemble step alone (the same step takes ~14 minutes warm), and 120
> cancelled it mid-build with no APKs. The cap is here to break a wedge, not to race a
> legitimate cold build.

So a cold cache really does take that long, and the correct action was to wait. The
cancels threw away most of an hour of work each time and produced nothing. The useful
lesson is that the job already has a bound: let it hit 240 minutes and fail, rather than
guessing earlier.

Confirmed afterwards, and the explanation was not the one I first wrote down: the next
dispatch on `2e4b706` ran the same step — `Nuvio-core full Android APK` — in **4m31s**,
with `Assemble` itself taking **42 seconds**. A step that takes 42 seconds when the
machine is free does not take 60 minutes because a cache is cold.

The difference is concurrency. `build.yml` declares no `concurrency` group for the
build job, so a `workflow_dispatch` and the automatic `pull_request` run of the same
workflow on the same commit both start, both compile the whole app, and both assemble
four APK variants on runners that are also running two iOS jobs. `ios-release.yml` and
`ios-simulator-tests.yml` do have groups, with `cancel-in-progress: true`; the build
workflow does not. Every stall in this pass coincides with overlapping runs.

The lesson is narrower than "wait for the timeout": do not dispatch a build while a
`pull_request` run of the same commit is already going, because nothing will stop you
and both will crawl.

Everything that mattered for correctness had already passed before assemble:
- unit tests (3649) on both `e1c6dcc` and `757b8d6`,
- the APK identity check on `e1c6dcc`, which proved `version_name=0.1.23 version_code=123`
  reached the bytes,
- iOS simulator Kotlin tests on `757b8d6` and `15f7787`.

Assemble only re-produces APKs; it does not change whether the code is correct.

## 1.1.0-beta.9 delta follow-up (branch `arena/944f306e-mybridge`)

The Enhanced `1.1.0-beta.9` import (merged at `55ac67d0`) was followed by a
correctness delta on the same branch. None of it is released.

- Restored the subtitle format badge wiring lost in the merge: the libmpv
  `getSubtitleTracks`/`extractLibmpvTracks` maps, the ExoPlayer text-track builder,
  and the iOS `MPVPlayerBridge.getSubtitleTrackCodec` + `TrackInfo.codec`.
- Ported **Show End Time** (`PlayerEndTime.kt`, settings storage/repository,
  Playback Interface toggle): the remaining-time label beside the seek bar can be
  hidden.
- Ported the offline saved-metadata fallback in `MetaDetailsRepository`, the
  downloaded-source `displayName`/`displayAddonName` labels in the streams UI, and
  the `HomeRepository.allComeFrom`/`heroSourceItems` hero resolution.
- Ported the bottom-end skip-button stack (`PlayerPlaybackOverlays`), the
  `PlayerEndTimeAnchor` on the main end-time row, and the `rememberSaveable`
  episode-navigator state.
- iOS: audio route-change handling in the MPV bridge (`ef7b1cc0`), and the
  tracks-generation cache (`MPVPlayerBridge.getTracksGeneration`, `TrackInfo`
  `Equatable`, `PlayerEngine.ios.kt` audio cache).
- Restored the four row-placement tests in
  `HomeCatalogSettingsRepositoryTest` (pin top/bottom, hidden-row reorder, sync
  payload exclusion, remote apply preserving local placement).

Not ported by design: `assSubtitleStyle` (StreamBridge folds ASS into one style),
`setDemuxerLavfOptions` (unused in the fork; our `demuxerOptions` covers the load
path), and the Android-TV-only official files that the Enhanced fork also lacks.

Verification status at the time of writing: CI run `50459391638` (head `55ac67d0`)
was still in progress with no failed steps; the delta commits above are local to
the branch and have not yet been pushed or built. The Android build job is the
only compiler available in this environment, so a green Android build does not by
itself prove the iOS source sets.

