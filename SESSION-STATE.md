# Live TV parity - session state

Worktree: `.wt/livetv-parity.restore`, branch `feat/livetv-full-parity`.
The original `.wt/livetv-parity` lost its `.git` in a snapshot restore and was rebuilt
here. PR #429 (`feat/livetv-full-parity` -> `main`) is open and holds this work.

## Verified green (cite these)

- `e1c6dcc` - run `49050609230`: unit tests 3649 pass; built APK reports
  `version_name=0.1.23 version_code=123` (proves the bump reached the bytes).
- `757b8d6` - iOS simulator Kotlin tests pass (after the putIfAbsent fix).
- `15f7787` - iOS simulator Kotlin tests pass.
- `2e4b706` - full build green, `Assemble` 42s, whole Android job 4m31s.
- `03c127c` - run `49031808254`: unit tests pass with the grid wiring + ordering defaults.

## Facts that cost cycles to learn

- **No concurrent builds.** `build.yml` has no `concurrency` group, so a
  `workflow_dispatch` runs alongside the automatic `pull_request` build of the same
  commit and both crawl (50-80 min in Assemble instead of 42s). Never dispatch while a
  PR build of the same head is running. The 240-minute timeout is not the problem.
- **`putIfAbsent`, `computeIfAbsent`, `computeIfPresent`, `@Synchronized` are JVM-only.**
  They compile for Android and fail Kotlin/Native. The Kotlin source preflight now
  reports them in `commonMain` (3 tests).
- `LiveTvUiState` must stay public (`LiveTvRepository.uiState` is a public StateFlow);
  `ChannelNameCleaning.terms` must stay internal.
- `LiveTvUiState.visibilityRules()` is a hand-written field copy; it had silently dropped
  `overrides` and `cleaning`. Add any new field there.
- `clean("4KIDS | HD", "4K, HD")` -> `"4KIDS"`: a prefix term needs a separator, so the
  leading `4K` does not cascade.
- Test hiding as a **set** and ordering separately; asserting an exact list made an
  ordering change look like a broken filter for several cycles.

## Latest verified CI (branch `arena/944f306e-mybridge`)

- **FINAL VERIFIED HEAD `597ab21f`** (docs/state only on top of `32c04b02`):
  Android `Build Stream Bridge` run `50521420975` **success on rerun** (APK and
  Tracking credential pipeline check passed first try; the Script tests job flaked
  once with `ERROR: test_clock_reversal_or_slow_final_scan_leaves_ledger_unready`
  in `scripts/tests/telegram-auto-test.py`, which passes 12/12 locally and on
  `98e6a962`). Earlier docs head `98e6a962` also green (`50518662565`).
  iOS simulator run `50507582088` @ `32c04b02` **success** including the Swift
  app-shell build+launch. No merge, PR, tag or release was created. Any commit
  after `597ab21f` in this session is docs/state only.
- Earlier head `a8aee034`. Chain: `97bcfc16` (MetalLayer simulator-SDK
  guard) → `fb7980d5` (docs; its build run `50492399297` failed the
  `unreleased-changelog-test.py` "names no external project" check because the
  entry said "Enhanced PR #457" — fixed in `b9c8ee80`, build `50493147515`
  **success**) → `12e41422` (SOURCE-SYNC-MATRIX note) → `a8aee034` (the
  Build-and-launch simulator step now names the failing simctl command, emits an
  error annotation, prefers the newest available booted iPhone, retries a
  transient `simctl launch` failure, reports missing app bundle / background-task
  id, and tolerates a failed `terminate`). iOS run `50500255337` @ `a8aee034`
  (`verify_app_shell=true`) is in progress.
- iOS run `50492299025` @ `97bcfc16`: `Run iOS simulator Kotlin tests` **success**,
  the Swift simulator build **compiles now** (the `addPresentedHandler` annotation
  is gone), but the step then failed with bare exit code 22 and no diagnostics.
- iOS run `50500255337` @ `a8aee034`: same Kotlin pass; the new diagnostics named
  the fault — `Simulator bootstatus failed (exit 1) Unrecognized subcommand:
  <UDID>`. `simctl_report` had swallowed the subcommand as its label; it now
  forwards `"$label"` as the subcommand (`32c04b02`, verified with a stub).
  **iOS run `50507582088` @ `32c04b02` (`verify_app_shell=true`): SUCCESS** — every
  step passed, including `Build and launch the Swift app on an iOS simulator`
  (Swift simulator compile, Info.plist checks, boot, install, launch, screenshot,
  terminate). `Build Stream Bridge` run `50507607241` @ `29c6b6c0`: **success**.
  This closes the iOS Simulator failure: the beta.9 port now builds and launches
  on both Android and the iOS Simulator.
- `97bcfc16` Android run `50492123429`: **success**. (MetalLayer guard
  `#if !targetEnvironment(simulator)` around the capture-path
  `drawable.addPresentedHandler`, matching upstream PR #457.)
- `556f946d` Android run `50472161522`: **success**. Restored the merge-dropped
  `UsenetPlayback` hooks in `PlayerEngine.android.kt` and
  `PlayerScreenRuntimeUi.kt` and removed the duplicated hero block in
  `HomeRepository.kt` and skip-buttons row in `PlaybackInterfaceSettings.kt`.
- `b5b39d28` Android run `50467995427`: **success**. iOS run `50471430957`:
  Kotlin simulator tests passed, the Swift app build failed at
  `MetalLayer.swift:364` (`addPresentedHandler` absent from the Simulator SDK) —
  fixed in `97bcfc16`.
- All five fork `UsenetPlayback.markStartup` call sites in
  `PlayerEngine.android.kt` are present again (checked against the fork tip).
- Git note: a snapshot restore once reset the ref to `35488f2a` while the
  worktree kept the session's edits; `git reset --mixed origin/<branch>` plus a
  re-commit fixed it. If a push is rejected as non-fast-forward, check
  `git merge-base HEAD origin/<branch>` before doing anything else.

- **`5d34d8c9`**: `Build Stream Bridge` run `50257455456` **success** and
  `iOS simulator Kotlin tests` run `50257498388` **success**.
- `TraktHistoryServiceTest` flaked on `31ccc565` and `99df2d01` (two different
  tests). Root cause: `TraktSyncRepository.refreshAsync` read `profileGeneration`
  after suspending, so a refresh queued before a sign-out/profile switch adopted the
  next generation and overwrote the next snapshot (in tests, the next test's seeded
  fixture). Fixed in `5d34d8c9`: the target profile/generation is captured when the
  refresh is requested; `awaitPendingRefreshes()` lets the test fixture settle queued
  refreshes; regression test in `TraktSyncRepositoryTest`.
- Run `50229968349` (`d46a7665`) had 12 unit-test failures, all fixed in `61678d0f`:
  `DetailSeriesContent` episode-rating fallback, `pt`/`ru` party strings,
  `openPreview` `MetaDetailsRepository.load` preload (`Dispatchers.Main`),
  `AndroidDownloadScheduler.restore()` pause + subtitle-before-video ordering.
- `b83f74ec` removed duplicated `PlayerSettingsStorage.ios.kt` accessors;
  `31ccc565` renamed backticked `commonTest` names containing `,`/`()` for
  Kotlin/Native and taught `scripts/kotlin-source-preflight.py` to reject them.
- `93ad9c8a3` build run `50046022804` (attempt 2): **success** (earlier baseline).
- The certificate test in `LiveTvPlaylistHttpAndroidTest` binds its HTTPS fixtures to
  `127.0.0.1` and addresses the loopback literal so it reaches TLS instead of failing
  to connect on `::1`.
- nuvio-engine bumped to `0.1.9` (Android AAR
  `lib-nuvio-engine-android-0.1.9.aar`, iOS `engine_version=0.1.9`). The torrent
  download stream feature (`e7256b12c`, engine 0.1.8+ `NuvioStreamMode` / peer
  stats) IS ported in `ef43385f` and live (`DownloadRows.kt` shows
  `connectedPeers`/`connectedSeeds`; `AndroidTorrentDownload.kt` and
  `P2pStreaming*.kt` wire the engine).

## Release state - 0.1.23 (123)

Done and passing locally:
- version bump across properties, xcconfig, README, release workflow, plus
  `docs/RELEASE-NOTES-0.1.23.md`
- `scripts/verify-release-target.sh --tag v0.1.23 --commit <sha>` -> "Verified release
  target: tag=v0.1.23 version=0.1.23 code=123"
- `scripts/tests/run-tests.sh` -> "All script tests passed" (two stale version literals fixed)
- `docs/RELEASE-VERIFICATION-0.1.23.md` records all of the above

Remaining, and why:
- `release-draft.yml` triggers on the `v0.1.23` tag push (or manual dispatch), and its
  `android` job **fails closed** without four secrets: `NUVIO_RELEASE_STORE_BASE64`,
  `NUVIO_RELEASE_STORE_PASSWORD`, `NUVIO_RELEASE_KEY_ALIAS`,
  `NUVIO_RELEASE_KEY_PASSWORD`. The v0.1.22 draft run (`47204888012`) succeeded end to
  end, so those secrets are configured.
- `store.json` stays at 0.1.22: it lists published releases only.

Safety confirmed: nothing auto-publishes. `gh release create` is hardcoded `--draft`;
Telegram delivery triggers only on `published`; the announcement workflow is retired.
