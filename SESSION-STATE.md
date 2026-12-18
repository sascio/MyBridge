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

- `93ad9c8a3` build run `50046022804` (attempt 2): **success** - Android unit tests
  (including the certificate/playlist fixtures), APK assemble, lint, and all
  verification steps. Attempt 1 failed only `Script tests` on
  `test_bootstrap_fast_forwards_pinned_ancestor_verifies_and_never_sends`
  (an ERROR, passed 5/5 locally, passed on rerun -> CI flake).
- iOS simulator run `50045955713` (`99dbde185`) still in progress; the previous
  failure `Unresolved reference 'setActive'` in
  `LiveTvMultiviewAudio.ios.kt` is fixed by importing `platform.AVFAudio.setActive`
  (Objective-C category -> Kotlin/Native package-level extension).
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
- A Draft Release needs `release-draft.yml`, which needs `v0.1.23` to exist as a tag
  (`--verify-tag-ref`). Creating the tag by hand does not build anything.
- Its `android` job **fails closed** without four secrets:
  `NUVIO_RELEASE_STORE_BASE64`, `NUVIO_RELEASE_STORE_PASSWORD`,
  `NUVIO_RELEASE_KEY_ALIAS`, `NUVIO_RELEASE_KEY_PASSWORD`. Debug-signed APKs must never
  substitute. The `ios` job needs no signing secrets.
- `store.json` stays at 0.1.22: it lists published releases only.

Safety confirmed: nothing auto-publishes. `gh release create` is hardcoded `--draft`;
Telegram delivery triggers only on `published`; the announcement workflow is retired.
