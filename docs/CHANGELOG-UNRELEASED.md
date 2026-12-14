# Unreleased changelog — StreamBridge `0.1.23` (123)

Internal working notes for the changes merged in PR #382. **Not a release
announcement.** Nothing here has been published; there is no new version, tag or
release for these entries.

> **Keep adding to this file.** Every subsequent fix must be appended here too, so
> the eventual release notes are assembled from one place instead of being
> reconstructed from commit history.

## Status at merge

- Merged into `main`; no release, no tag, no published APK/IPA, no announcement.
- Android: built and verified in CI (all four ABIs, release and debug).
- **Device testing: confirmed.** The diagnostic CI build was installed on a
  device and verified working — see [Device testing](#device-testing) for exactly
  what that establishes and what it still leaves open.

---

## Tracking credential injection — root-cause fix

The 0.1.22 reports of "every provider unconfigured" despite credentials being
supplied at build time came from a key-name mismatch between the generator and
the resolver:

- `composeApp/build.gradle.kts` emitted `IntegrationCredentialBuildConfig` keyed by
  the **UPPER_SNAKE** build names (`"TRAKT_CLIENT_ID"`).
- `IntegrationCredentials.registerBuildConfig()` looks up
  `values[key.storageId]` — the **lower_snake** storage ids (`"trakt_client_id"`).

Every lookup missed. The values were compiled into the APK and verified present,
and the app still reported every provider as unconfigured.

Fix: the generator lowercases each property name, and the build now **fails
generation** unless the emitted key set equals the exact nine storage ids the
resolver reads. A rename on either side is a build error rather than a silent
"unconfigured" on a device.

Runtime precedence is unchanged and consistent across providers: value entered in
Settings → build-time value → compiled-in default.

## Trakt PKCE authentication

- Trakt moved to PKCE (`S256`), which is what apps created today require; a
  `client_secret` is not issued and not needed.
- The authorization-code exchange sends `code_verifier`; `client_secret` is
  omitted from the request body unless a legacy secret is actually configured, so
  no `"client_secret": null` field is sent.
- Refresh-token handling preserved.
- Corrected the misleading "missing credentials" copy, which told users a client
  secret was required. It now explains that no client id was compiled in and that
  PKCE needs no secret. Applied to the base string table and 31 locale files.

## AniList and WeTrakr configuration support

Both providers resolved their client id **once at class initialisation**, so
replacing the id in Settings had no effect until the process was killed:

- `AniListConfig.CLIENT_ID` and the WeTrakr client id are now `get()` properties,
  resolved on each read.
- AniList ignores a non-numeric stored id rather than letting it break the working
  default (AniList's registration check requires a numeric id).
- Precedence: Settings value → build-time override → compiled-in public client id.

## PublicMetaDB connection and API-key flow

PublicMetaDB is the one provider with **no build-time credential**: the Bearer
token a user pastes in Settings is the credential.

- The settings card passed `credentialsConfigured = auth.isAuthenticated`. The
  shared card uses that flag as `enabled = credentialsConfigured && !isLoading` on
  Connect and renders "unavailable in this build" when it is false — so a profile
  with no key yet had a **disabled Connect button plus a spurious error**, and the
  API-key dialog was unreachable. A fresh install could never configure the
  provider at all. It now passes a constant `true`, matching the reference
  implementation the feature was ported from.
- The API key is supplied to requests: `PublicMetaDbApiClient` sends
  `Authorization: Bearer <key>`, taken from the encrypted store on every request.
  A missing or revoked key throws before any request leaves the app.
- Validation: input is trimmed; empty input is rejected without a network call;
  the key is verified against the API and only persisted when the server accepts
  it. 401 clears the stored key so the UI stops claiming a connection.
- The raw key is never rendered or logged; the card shows only the last four
  characters.

## Encrypted credential storage and profile isolation

- Credentials are stored per profile: AES/GCM with a key that never leaves the
  AndroidKeyStore, ciphertext in a private `SharedPreferences` file, AAD bound to
  the profile id.
- **These storage files are not modified by this change** — only tests were added,
  so existing encrypted credentials and profile isolation are unaffected.
- Added coverage that a value saved for one profile is not visible to another, and
  that a corrupted entry is dropped rather than surfaced as garbage.

## Settings structure

- Removed the generic "Integration credentials" page. It let a user paste raw
  client ids into a screen no provider required, duplicating configuration that
  already lives on each provider's own card. Its removal does **not** remove the
  credential *storage* the providers depend on.
- Tracking sits at the root of Services, where the provider cards live, and
  remains reachable on both phone and tablet layouts.
- No provider-specific screen was removed or redesigned.

## Regression tests and packaged-APK verification

The recurring failure mode in this area is a check that reads the *input* to a
build and declares it healthy while the packaged app behaves differently. The
tests target the packaged output and the request that is actually sent:

- **Tracking credential injection** — asserts the secret→`local.properties`
  plumbing, that the required properties are the tracking ids, and that a missing
  secret fails the build instead of shipping a bad APK.
- **Build-config resolution** — asserts the generated map's keys are the exact
  storage ids the runtime reads (this is the regression above).
- **Credential inspection of the packaged APK** — parses the DEX string table to
  report which credential key shapes are present and whether they carry a value;
  presence and shape only, never a value.
- **PublicMetaDB key** — asserts on recorded HTTP requests, not UI state: the
  `Authorization: Bearer <key>` header is present, an updated key is used by the
  next request, a missing key sends nothing, a 401 clears storage, and a blank key
  is never persisted. Plus a wiring test that the Connect gate is not derived from
  an existing session.
- **PublicMetaDB key absence in the APK** — fails if a build-time credential
  channel for PublicMetaDB appears in the packaged APK, and fails if the
  persistence identity that saved keys are read back by is missing.

One check had to be corrected after being run against a real release APK: an
initial "scan for key-shaped strings" gate reported eight false candidates in a
shipping binary (R8-mangled names and hex digests are indistinguishable from an
opaque token by shape). String shape cannot establish that no key was hardcoded,
so it is no longer treated as a verdict.

## Android build verification

Verified from the built artifacts, not from the Gradle configuration: all four
ABIs, `com.streambridge.app`, version `0.1.22` (122), signature verifies, and the
expected credential key shapes resolve inside the packaged DEX.

CI APKs are **debug-signed**; the released app is production-signed.

## CI build stamp, and the debug-vs-production signing trap (stamp removed)

**The stamp described below was temporary and has since been removed.** It did
its job during device testing and would otherwise ship in a user-visible
footer, so `AppVersionConfig.CI_BUILD`, the `STREAMBRIDGE_CI_BUILD` export, the
About footer line and the packaged-APK read-back step are gone. About shows the
normal version line only; `versionName`/`versionCode` were never touched.
The rest of this section is kept because the signing trap it describes is
still real.

A CI APK and the published release both report `0.1.22` (122), so an installed
test build cannot be told apart from a release on the device. Worse: a
debug-signed CI APK **cannot replace** a production-signed install, and the
Full variant's in-app updater auto-checks at startup — so an "installation" can
silently leave the old app in place, or the updater can reinstall the published
release.

- Every CI build now stamps `<short sha>-run<run id>` into the app, shown as a
  second line in About (`CI build …`). Local and release builds carry an empty
  stamp and the About footer is unchanged; **versionName/versionCode are
  deliberately untouched** so a test build never looks like a release.
- The stamp is read back **out of the packaged APK's DEX** and reported as a check
  annotation, so the artifact's identity does not depend on trusting a build log.
- To test a CI APK: uninstall `com.streambridge.app` first, then install, and
  confirm the About footer shows the expected stamp. If the footer shows no stamp,
  the installed binary is not the artifact.

## Device testing

**Confirmed for the PublicMetaDB fix.** After the earlier "unavailable in this
build" report, the diagnostic CI build (identified by its About-footer build
stamp) was installed on a device and confirmed working: the PublicMetaDB card is
reachable and the API-key connection flow behaves as intended, instead of being
gated off at build time.

That is the one item this change was being held on, and it is now closed on real
hardware rather than inferred from a green build.

What the confirmation does **not** cover, and what the per-provider checklist in
`docs/DEVICE-TEST-CHECKLIST-0.1.22.md` is still for:

- the approval/connect round trip for each of the other providers;
- the account shown after connecting, a sync completing, and data appearing on
  the provider's site;
- a key rejected by the server, versus a client-side failure.

Why this distinction is kept explicit: this area has twice had a fix declared
done from a successful build, and once had a report of "still broken" that turned
out to be a binary other than the one built. A device confirmation is worth
recording precisely, so a later release note does not extend it to providers that
were never exercised.

To reproduce: uninstall `com.streambridge.app` first, install the artifact of
record (its identity comes from the run and the artifact checksum), and check
that a fresh profile can connect PublicMetaDB. Releases carry no build stamp
any more, so identify an install by the artifact you installed rather than by
the footer.

## Not done

- No version bump, no tag, no release, no published artifact.
- No CI secrets modified; nothing needs regenerating to install a CI build.

## iOS release build — the simulator test compile failure

The iOS release workflow was failing, and the failing job was **not** the IPA job:
that one was cancelled as a downstream consequence. The real failure was
`iOS simulator Kotlin tests`:

```
KonanCompilationException: Compilation finished with errors
e: .../PublicMetaDbConnectGateTest.kt:83:26 Unresolved reference 'java'
e: .../PublicMetaDbConnectGateTest.kt:87:48 Unresolved reference 'isFile'
e: .../PublicMetaDbConnectGateTest.kt:88:68 Unresolved reference 'java'
e: .../PublicMetaDbConnectGateTest.kt:89:21 Unresolved reference 'readText'
```

The PublicMetaDB wiring test read `PublicMetaDbProviderCard.kt` off disk with
`java.io.File` to assert on its source text. `commonTest` compiles for the JVM
**and** for Kotlin/Native, and Native has no `java.*` package, so Android stayed
green while iOS failed to compile. It was also a weak test: it passed on text
rather than on behaviour.

- The Connect gate moved into two pure functions,
  `trackingConnectEnabled(configured, isLoading)` and
  `trackingShouldExplainMissingCredentials(configured)`, used at all three call
  sites. The test asserts the rule directly, with no filesystem access, so it
  compiles and runs on every target.
- `scripts/tests/common-test-portability-test.py` now fails if `commonTest`
  references JVM-only APIs, ignoring comments and string literals so a mention in
  prose is not a false positive. Verified against a planted `java.io.File`.

Result: `iOS simulator Kotlin tests` passes (it had never completed before), the
IPA job completes, and the required iOS release gate is green.

## A second iOS failure, caused by removing the stamp

Removing the stamp deleted a line **and its newline** from the `AppVersionConfig`
heredoc in `composeApp/build.gradle.kts`, welding the closing brace onto the last
constant:

```kotlin
const val <SOME_CONSTANT> = "..."                |}
```

The Kotlin DSL itself still compiled — the heredoc is only a string — so the next
iOS run spent 25 minutes and failed on generated code:

```
AppVersionConfig.kt:7:97 Syntax error: Property getter or setter expected.
```

- The missing line break is restored.
- `scripts/tests/trim-margin-integrity-test.py` scans `.gradle.kts` `trimMargin`
  blocks and fails when a margin character follows other content on the same line.
  Verified it reports this exact line and passes on the fix.

## iOS release build — verified

- `iOS simulator Kotlin tests`: **success** (previously never completed).
- `iOS IPA (Release)`: **success**, `streambridge-0.1.22-full-release.ipa`,
  76.33 MiB, app bundle 254.91 MiB.
- Unsigned, as published for AltStore/SideStore: no signing material configured
  and the `Decode provisioning profile` step is skipped by design.
- The build script fails the job unless the packaged app's bundle identifier is
  `com.streambridge.app*`, its version matches `STREAMBRIDGE_VERSION_NAME`, and it
  is unsigned — so a green IPA job is itself evidence of those properties.
- Required iOS release gate: green.

## Live TV — archive (catch-up) playback

An EPG is mostly useful for what already aired. StreamBridge could show a finished
programme but not play it, even when the provider keeps an archive.

- New `features/livetv/LiveTvCatchup.kt`: the archive model, parsing of the
  playlist's `catchup`, `catchup-type`, `catchup-source`, `catchup-days`
  (and `tvg-rec`/`timeshift`) and `catchup-correction` attributes, and URL
  construction for the `append`, `default`, `shift`/`timeshift`, `xtream` and
  `flussonic` forms.
- Templates fill `{utc}`, `{start}`, `{end}`, `{lutc}`/`{now}`, `{duration}`
  (and `{duration:N}`), `{offset}`, `{utc:YmdHMS}`-style patterns and the bare
  `{Y}{m}{d}{H}{M}{S}` fields. A decimal comma in `catchup-correction` is accepted.
- A programme is offered for replay only once it has finished and only while it
  is still inside the playlist's archive window.
- The archive metadata is stored in the existing channel cache as a new optional
  field, so a cache written before this change still decodes.
- In the guide, a finished programme now opens the archive through the shared
  player (same headers, same launch path); a live one still opens the channel, and
  a channel without an archive still falls through to details.
- Written against `kotlinx-datetime` and `kotlin.time.Instant`, not
  `java.util.Calendar`/`SimpleDateFormat`, because `commonMain` also compiles for
  Kotlin/Native; date formatting is explicit so both targets produce identical
  bytes.
- 20 regression tests run on JVM and Kotlin/Native. Attribution is recorded in
  `NOTICE`; the full feature-by-feature comparison is in
  [`LIVE-TV-PARITY.md`](LIVE-TV-PARITY.md).

Two bugs in the first version were caught by the iOS simulator job, which
compiles and runs `commonTest`:

- `assertEquals(2.5, Double)` is ambiguous in this module and broke host-test
  compilation; it now uses the explicit-tolerance overload.
- A `shift` channel whose URL ended in `/1.ts` also matched the Xtream pattern, so
  the builder produced a `/timeshift/` path the server would not answer. `shift`
  now uses `?utc=&lutc=` whenever the URL can carry a query.

## Streams that end long before their duration

A source that cannot be reopened at the paused position — a host without
byte-range support, or an expired link after the app was backgrounded — reports
end-of-file immediately. That was saved as a finished watch, so the position was
lost and the title was marked watched.

An end reported more than a minute before the duration, right after a position
further back, now keeps the last position, does not mark the title watched, and
shows an error offering a retry or another source. The rule is a plain function
(`endedBeforeTheEnd`) with six tests pinning both sides of the threshold, so a
genuine ending is never mistaken for a failure.

## Source-sync status

The code base StreamBridge derives from remains at `1.1.0-beta.4`. The
`1.1.0-beta.7` delta is 1,258 commits; the security-relevant ones were verified
as **already present** (stale PIN verifier cleanup on Android and iOS, and
profile-lock cleanup reporting). The review, the classification of the delta and
what remains is recorded in
[`SOURCE-SYNC-MATRIX.md`](SOURCE-SYNC-MATRIX.md), which is an
internal engineering document rather than release-note text.

## Live TV — multiview

Up to four channels play at once, each on its own player engine instance built
from the same `PlatformPlayerSurface` the full player uses, with `liveStream =
true` so every tile gets live buffering and recovery. Exactly one tile is audible;
the others are muted at the engine rather than by hiding video, so the grid costs
decode time but only one audio path. Tapping a silent tile moves audio to it,
tapping the audible tile opens that channel full screen.

The selection rules are a pure model because the failure modes are not visual:
the same channel cannot be added twice (two decodes of one stream), removing the
audible tile moves audio rather than leaving a silent grid, and removing a middle
tile does not re-flow the others out from under the user. A new channel reuses the
lowest free slot. 16 tests.

Reached from the grid action on a channel card; the second channel opens the grid
and later additions stay on the Live TV screen so the user keeps their place.

**Platform note.** Each tile is a real decode on both platforms because both
implement `PlatformPlayerSurface`. Four simultaneous 1080p streams is a device
capability, not a code path: on a host that cannot sustain four decodes, tiles will
drop frames or fail individually and the grid reports the failure per tile rather
than failing as a whole.

## Live TV — parental controls

A PIN of four digits or more locks chosen channel groups, and optionally any group
whose name looks adult. The gate is enforced at the single place a channel can
start playing, so grid, guide, recents, favourites and the reminder dialog all obey
it without each carrying its own check. An unlock lasts for the session only, so
closing the app re-locks and no extra secret is written to disk. The PIN itself
lives in the profile-scoped Live TV store alongside the rest of the module's
settings.

Adult-name matching is word-bounded on purpose. A substring test locks
"Sex Education" because it contains "sexy", so a test pins that false positive
alongside the true positives. A channel with no group is never locked by name,
because there is nothing the user could have locked.

Managed in Live TV settings: set or remove the PIN, toggle automatic adult
grouping, and lock individual groups taken from the loaded playlist. 11 tests.

## Live TV — programme reminders

From a channel's guide sheet, any programme that has not started yet can be
reminded about. A reminder is offered a minute before the start and for ten
minutes after, earliest first, never twice in a session, and is dropped once its
programme has long finished. The due-reminder dialog offers Watch, which tunes the
channel through the same path a tap on the channel would, including the parental
gate.

The rule is a pure function over (reminders, now, already-shown) so it is tested
without a clock. The host lives with the Live TV screen rather than at app level,
so it costs nothing when the user is elsewhere. Reminders persist per profile.
12 tests.

## Live TV — recording

Record from a channel (manual, no planned end) or from a guide listing (scheduled
with two minutes of padding at each end). Capture reuses the app's existing
download transfer rather than opening a second HTTP path, so headers, redirects,
resume, partial-file cleanup and both platforms' storage come with it.

**The limitation, stated plainly:** capture runs until the provider ends the
response or the user stops it. An endless live stream cannot complete on its own,
so a scheduled recording stops by cancelling at its planned end and keeps what was
written. That is why there is a PARTIAL status rather than treating an early stop
as a failure: a capture that produced a usable file stays playable and is shown
with the reason it stopped. Only a capture with nothing usable is FAILED. A
process death settles an in-flight capture as partial on next load.

The recordings list shows newest first with plain-language status and size, plays
finished files through the ordinary player so seeking and tracks behave normally,
and can stop or delete. Scheduled captures are driven by an app-level tick, so
they start while the user is elsewhere. 15 tests.

**Platform note.** Both platforms record, because both implement the download
transfer the recorder drives. A recording that finishes while the app is not
running cannot be started by the app, because neither platform schedules a
background wake-up for it; a schedule that comes due is started the next time the
app runs, and one whose programme has entirely passed is dropped after a day
rather than started late.

## Player — outro timestamps past the end of the file

A provider can report an outro for a longer cut than the file we have. The
next-episode card is only shown at the outro start, so an outro past the end of
the file pins the card to a position the viewer can never reach and it silently
stops appearing, only on the affected titles. Outros that start beyond the
duration are now dropped, letting the configured percentage/minutes threshold take
over exactly as it would for a title with no outro data. An outro that starts
inside the file and ends past it is kept, because only the start matters. 5 tests.

## Player — preloading before the post-credits skip

When the credits are followed by a scene, the skip button jumps to that scene and
the next-episode card only appears after it. Preloading from the card's threshold
therefore began the source fetch while the scene was already playing — too late to
hide the wait. The preload now also triggers when the lead time reaches the point
where that jump starts, using the same interval logic the skip button itself
consults. A provider that reports the credits twice resolves to the earliest jump,
and an outro past the end of the file is not treated as one. 6 tests.

## Subtitles — an installed font's own line height

Wrapped subtitle lines were spaced by the text engine's default leading, which for
a custom font is often tighter than the font intends: a two-line subtitle looked
cramped on the second line. The font's own metrics are now used — the OS/2 Windows
ascent plus descent when present, otherwise hhea ascent minus descent, ignoring the
line gap — which is the same rule libass uses, so a converted font looks the way it
did in the reference player. The default family is unchanged because it is already
laid out correctly. 8 tests, including truncated, empty and zero-metric files.

## Profiles — a remembered profile that is not the first one

Startup biometric unlock was hardcoded to profile index 1, so every other
PIN-protected profile was dropped to the profile grid on relaunch even though the
app had remembered it: the viewer asked to be remembered and was not. Any locked
profile now gets the biometric offer, and still falls back to the PIN screen when
biometrics are unavailable or declined. The decision is a pure function with three
explicit outcomes (enter, unlock, none) instead of a nullable profile that
conflated "locked" with "nothing remembered". 9 tests.

## Navigation — Live TV sub-screens and process death

The recordings and multiview screens were declared and reachable, but neither was
registered for saved-state restore. That compiles and navigates correctly, then
crashes when the system reclaims the process while one of them is open — the kind
of failure a UI test never reaches. Both are registered now. The source preflight
checks every declared route against both its navigation entry and its saved-state
registration, so the gap cannot reopen silently; 5 tests.

## Live TV — hiding, tags and ordering wired into the grid

The visibility policy, the channel-name editor and the display overrides were
already written and tested, and nothing called them. A policy that nothing calls is
not a feature; this branch had already parked an estimator with no caller and a
parsed channel number dropped at a conversion boundary, so the same gap was checked
for and found here.

- `LiveTvUiState` now carries the state the rules need: hidden groups, channels and
  playlists, hidden group tags, kept channels, display overrides, name cleaning, and
  the channel sort.
- `filterLiveTvChannels` applies, in order: display overrides, then visibility, then
  the filter mode, then search, then sort. Search and the category filter therefore
  use the name and group the viewer sees, so a channel displayed as `BBC One` is
  found by typing `bbc` even when the playlist calls it `UK: BBC One HD`.
- The default order is the playlist's own. The provider's order is meaningful — it is
  how the playlist was authored — so sorting by name is an explicit choice rather
  than an unannounced default. Recently watched keeps recency order whatever the
  setting says.
- Both production call sites pass the rules and list every new field as a `remember`
  key, so a change to any of them recomputes the grid.

`LiveTvUiState.visibilityRules()` is a hand-written field-by-field copy, and the first
version of it silently dropped `overrides` and `cleaning`. The wiring test calls that
bridge rather than building rules itself, which is why it caught a real defect instead
of agreeing with itself.

## Visibility, not just access

Three compile errors in a row came from one mistake in different places: declarations
that did not match the visibility of the types they expose. `LiveTvUiState` has to
stay public because `LiveTvRepository.uiState` is a public `StateFlow` read from
twelve call sites, so the three types it now carries are public too; only the parsed
term list on `ChannelNameCleaning` stays internal, because returning it publicly would
drag the internal name editor into a public signature.

The compile-error annotations added to the build earlier are what made these readable:
for the first time on this branch the exact file, line and reason came back through the
API instead of an unreadable failed run.

## Not done

- No tag, no published artifact, no announcement. The draft is prepared but the
  release has not been published, per instruction.

## Release readiness

Version bumped to `0.1.23` (123) together with everything the release gate checks as a
set: the properties file, the Xcode version, the README banner and highlights, the
release workflow's tag input and trigger, and `docs/RELEASE-NOTES-0.1.23.md`.
`scripts/verify-release-target.sh --tag v0.1.23` passes on the tree, and
`scripts/tests/run-tests.sh` passes including its version-wiring group.

Two stale literals were removed while doing it, because a hardcoded version turns the
next bump into a failure in a file unrelated to the bump: `scripts/ios-signing.py`
defaulted `--version` to `0.1.22` and would have rejected a correct IPA, and the APK
identity fixtures built and asserted a pinned version instead of following the tree.

`store.json` deliberately still ends at `0.1.22`: it lists published releases, and
0.1.23 is not published. `docs/RELEASE-STATUS-0.1.23.md` records the earlier decision
not to draft; that decision is now superseded by the instructions for this pass.

