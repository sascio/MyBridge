# Engineering report — 0.1.22 (Stage A + Stage D)

Status: **Stage A and Stage D are complete and verified by a green CI run.**
Stages B/C (upstream feature ports) are scoped and deferred in a documented
order. Stage E/F (release execution) has not been started.

## Verified evidence

| Item | Value |
|---|---|
| Branch | `arena/44a0924a-mybridge`, branched from `main` @ `b3290f6` |
| Head commit | `cdec6c9` |
| Green CI run | [run 46838026829](https://github.com/sascio/MyBridge/actions/runs/46838026829) |
| Jobs | `Nuvio-core full Android APK` **pass**, `Script tests` **pass**, `Tracking credential pipeline check` **pass** |
| Unit-test report | artifact `Stream-Bridge-unit-test-report` (1.1 MiB) — the suite compiled and ran |
| APKs produced | 4 x `androidApp-full-<abi>-release.apk` (52–55 MiB each) + debug APK |
| Version | `0.1.22` / code `122` in `streambridge.version.properties`, `Version.xcconfig`, README, release notes |

Telegram jobs are `skipped`, which is their expected state for a non-release
push: they only run for a confirmed release event.

## What was actually broken and fixed

The credential architecture (Stage D) was written in one pass and then validated
entirely through CI, since no JDK or Gradle exists in this environment. Eight
rounds of real compiler diagnostics were required. Each fix below is a defect that
had to be corrected before the build could be trusted:

1. **`build.gradle.kts` — generator did not compile.** `credentialEntries`
   escaped values with a helper defined only on `Property<String>`, but the tuple
   destructuring yields a plain `String`. Added a `String` overload; added as a
   `Property` overload delegate so the escaping still runs once.
2. **`IntegrationCredentialStorage` (Android + iOS) — invalid actuals.**
   `actual override fun` inside an `expect object` that declares no supertype.
   Nothing was being overridden. Corrected to `actual fun`.
3. **`TraktPkceCrypto` (Android + iOS) — the opposite mistake.** That expect
   *does* declare `: PkceCrypto`, and initially declared no members, so
   `actual override` had no expected declaration. The expect now re-declares the
   two interface members, matching the existing
   `PlatformAniListAuthPersistence` pattern already proven in this codebase.
   I introduced and then reverted a wrong intermediate fix here; the final form
   is the one consistent with the repo.
4. **`IntegrationCredentials.resolve()` — `val` cannot be reassigned.** It
   assigned definite-but-uninitialised `val`s inside a `synchronized` lambda,
   which Kotlin only permits where the lambda runs exactly once. Replaced with a
   single lock-scoped read returning an immutable pair. This also removes a torn
   read: a concurrent save could otherwise pair a new user value with a stale
   build value.
5. **`IntegrationConnectionTester` — six `when` branches rejected.** A
   subject-less `when` used `0 ->` as a condition; `0` is an `Int`, not a
   `Boolean`. Changed to `status == 0`, matching the surrounding
   `status in 200..299` style.
6. **`IntegrationCredentialsPage` — `weight` import shadowed `RowScope`.**
   The explicit `androidx.compose.foundation.layout.weight` import broke
   `Spacer(Modifier.weight(1f))` inside a `Row`. Removed; the `RowScope`
   receiver supplies it.
7. **`TraktAuthRepository.credentialMode()` — visibility leak.** Public function
   on a public object returned the internal `TraktCredentialMode`. Made internal;
   it has no callers outside the file.
8. **Two tests asserted the wrong thing.**
   - Trakt credential row count `2` vs the real `3` (client id, optional legacy
     secret, redirect URI). Also stopped asserting a bare count and now names the
     storage ids in order.
   - The build-mapping test compared generated `UPPER_SNAKE` build keys against
     `lower_snake` storage ids. It now asserts the real, one-directional contract:
     nine known build keys emitted exactly, every generated key resolving to a
     `CredentialKey`, and `ANILIST_CLIENT_SECRET` explicitly user-entered-only.
   - The test SHA-256 helper was an instance member called from a nested
     (non-`inner`) class; hoisted to top level. I re-verified the algorithm by
     porting it to Python: it reproduces the RFC 7636 Appendix B challenge
     `E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM` exactly.

Two further defects were in the CI guard and release plumbing, not product code:

9. **The credential guard failed on a correct build.** It asserted that *no*
   name/value pair was populated without `local.properties`, but
   `TRAKT_REDIRECT_URI` has a public default (the app's own callback scheme) and
   is therefore never blank. The guard now names the eight real credentials and
   separately asserts the redirect URI keeps its default.
10. **The release gate pinned `v0.1.21`.** `verify-release-target.sh` hardcoded
    tag/version/code, so every version bump broke an unrelated build step. It now
    derives the expected identity from `streambridge.version.properties` and
    still fails closed if the tag, Xcode config, README or release notes
    disagrees. `audit-preflight-assets.sh`, `verify-unsigned-ipa.py`,
    `ios-signing.py` and the script tests read the same file.

An unrelated pre-existing failure was also fixed: a cutover test hardcoded a
reviewed cutoff of `2026-12-01T04:00:00Z`, which is now in the past, so
`collect()` rejected it before reaching the assertion under test. It is anchored
to the real clock now.

## Stage A — parity matrix

Written to [`UPSTREAM-1.1.0-beta.4-AUDIT.md`](UPSTREAM-1.1.0-beta.4-AUDIT.md),
built from the GitHub compare API rather than by inspection:

- Delta: **292 commits, 300 files** (166 added, 133 modified, 1 renamed) between
  `4135f96` (0.6.12-beta) and `6a4c781f` (1.1.0-beta.4).
- Five large new clusters: `audiosync` (58 files, ASR lip-sync),
  `usenet` (38), `autosync` (21, mostly hardening), Plex/Silo servers, and
  `downloads` presentation (6 new files).
- Every cluster carries a disposition and a rationale. Large new dependencies
  (ONNX Runtime + a VAD model asset, NNTP) are **deferred, not dropped**: they are
  self-contained, so they can be ported without touching StreamBridge-owned code,
  but each needs its own dependency and security review before it can compile.
- Enhanced lineage resolved: `luqmanfadlli/NuvioMobile-Enhanced` @ `f2c471d4` is
  the correct source; `yesnt10/NuvioMobile-Enhanced` is divergent and older and is
  documented as not a source.

## Stage D — credential architecture

Delivered and now compiling/testing:

- Device-stored developer credentials: Android `KeyStore` AES/GCM with the
  credential key bound as GCM AAD, iOS Keychain
  (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, matching the existing
  AniList/Discord storage so a credential is not restored onto another device).
- Precedence: **user (device) > build (`IntegrationCredentialBuildConfig`) >
  compiled default.**
- Settings → Integrations → **Integration credentials**: per-provider state, the
  distinction between "key present" and "signed in", masked secrets,
  Save/Remove/Reset, and a read-only **Test connection** that reports
  "cannot run" rather than faking success. Session-scoped test results.
- Trakt sign-in moved to the current documented flow: `auth.trakt.tv` for every
  `/oauth/*` route, fresh PKCE verifier per sign-in, `S256`, validated `state`,
  **no client secret** for apps registered after 2026-10-01, optional deprecated
  secret retained for older registrations, and single-use refresh tokens
  persisted immediately after rotation. Data API stays on `api.trakt.tv`.
- Simkl and MDBList authentication paths are unchanged; no working integration was
  replaced or downgraded.
- [`INTEGRATION_CREDENTIAL_SETUP.md`](INTEGRATION_CREDENTIAL_SETUP.md) documents
  registration steps, credential names, secret requirements, redirect URIs,
  configuration locations, testing, troubleshooting and a post-install checklist.

## What CI has actually verified on this branch

**Run `46914028067` at `fa22e41` is a complete green build.** Every job passed:
script tests, the tracking credential pipeline check, and the whole Android Full
APK job -- unit tests, assembly of the four-ABI debug and release APKs, release
lint, the CloudStream runtime packaging check, and the Play Store distribution
check.

| Check | Run | Result |
| --- | --- | --- |
| Full Android build: unit tests, 4-ABI APKs, lint, distribution checks | `46914028067` | pass |
| Script tests (Telegram delivery, release lookup, store.json, version wiring) | `46914028067` | pass |
| Tracking credential pipeline check | `46914028067` | pass |
| iOS `iosSimulatorArm64Test` (Kotlin/Native compile + tests) | `46872181901` | pass |

The iOS job is a separate workflow, so the green Android build does not speak for
it; that run is what establishes the iOS side.

Defects this work surfaced, all fixed on the branch:

1. **Two same-signature `formatBytes` functions** in the downloads package, from
   porting a file whose helper duplicated one the screen already had. Caught by
   the first CI run that compiled the port.
2. **The addon response limit was never enforced.** `readAtMostBytes` and
   `readResponseBodyLimited` existed but nothing called them; `readResponseBody`
   still read the whole body. Now wired, so an oversized addon response is cut
   off at the limit and marked instead of being buffered whole.
3. **Two Keychain readers were missing `kotlinx.cinterop.get`**, so indexing the
   `CFData` byte pointer did not resolve. One was written in this branch, one
   predated it; both would have failed to compile for iOS. Only the iOS workflow
   could find these.
4. **The Trakt store latched its `SharedPreferences`** on the first
   `initialize` call, which made the profile-removal test write and then assert
   against different instances. Re-binding is idempotent in production.
5. **Three publish tests depended on the runner's environment.** They passed a
   relative `fixture.json` that exists nowhere in the repository, read the
   tooling commit by shelling out to `git` in the process directory, and relied
   on a sibling test's `setUp` to turn the ledger mode off first. The committed
   publishing config enables ledger mode, so from the repository root these took
   a different branch than the one they assert about.

6. **Four branch-policy tests inherited the runner's event.** `publish.main`
   branches on `GITHUB_EVENT_NAME`; a `workflow_dispatch` run is the reviewed-manual
   case, which refuses before the code those tests assert about. The suite passed
   on push and failed on manual dispatch, which looked like flakiness until the
   run events were compared. `setUp` now pins the event. A duplicate `setUp`
   further down the class had been silently shadowing the first, which is why an
   earlier attempt to patch it changed nothing.

That last one was first written up here as an unexplained flake. It was not; the
comparison between a push run and a manual-dispatch run identified it, and the
fix is verified green under `workflow_dispatch`, `release`, `push` and an unset
environment.

## Known limitations, stated plainly

- ~~Trakt OAuth tokens are still stored in plaintext~~ — **fixed.** The account
  session is now encrypted at rest on both platforms, and an existing plaintext
  session is migrated in place rather than dropped. Android encrypts with
  AES/GCM under an AndroidKeyStore key, binding the real storage key in as
  additional authenticated data so a ciphertext copied into another profile fails
  to decrypt instead of opening as the wrong session. iOS stores the session in
  the Keychain with `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, so it is
  not carried to another device by a backup. The SharedPreferences file and
  profile-scoped key names are unchanged, so `PlatformLocalAccountDataCleaner`
  keeps erasing the session on an account reset; on iOS the wipe now also clears
  the Keychain service, which the defaults-only wipe previously missed. A session
  that cannot be decrypted is reported absent and removed rather than leaving a
  stuck "connected" state, and a failed write keeps the in-memory session and
  retries the migration on the next launch. Covered by a pure decision-policy
  test suite (8 cases) and Android host tests for the key names, profile
  isolation and removal.
- The connection tests are read-only probes. A passing test proves the credential
  reached the provider, not that the account has the scopes a feature needs.
- `ANILIST_CLIENT_SECRET` is user-entered only and has no build input; that is
  intentional and asserted by a test.
- No release was published. `store.json` still points at the published 0.1.21
  artifacts, which is correct until 0.1.22 artifacts exist and are verified.
- Stage B/C is **in progress, not finished.** Ported so far: five download
  presentation helpers, the download row composables with their three missed
  resources, the bounded addon reader (which existed but was never wired in, so
  oversized addon responses really were buffered whole), the built-in Usenet
  addon ordering, the Usenet source/engine-settings/statistics models and the
  Usenet stream-ranking profiles. Everything else the 1.1.0-beta.4 audit lists is
  still pending; see the parity matrix for the per-cluster state. Nothing in this
  report should be read as feature parity with upstream.
- **iOS is verified by its own simulator-test workflow, which is green.** Run
  `46872181901` at `0756a70` passed every step: the Kotlin/Native toolchain, the
  shared iOS dependencies, and `:composeApp:iosSimulatorArm64Test` itself, so the
  Trakt Keychain store, the PKCE crypto and every other iOS credential actual
  compile and their tests ran on the simulator. That workflow earned its keep: it
  caught two Keychain readers missing the `kotlinx.cinterop.get` operator import,
  which the Android build can never see. Its diagnostic excerpt was also broken --
  it matched the phrase "Could not find" in thousands of KLIB resolver warnings
  and truncated the real compiler error away -- so that is fixed too.
