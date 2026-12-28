# Unreleased changelog — StreamBridge `0.1.22` (122)

Internal working notes for the changes merged in PR #382. **Not a release
announcement.** Nothing here has been published; there is no new version, tag or
release for these entries.

> **Keep adding to this file.** Every subsequent fix must be appended here too, so
> the eventual release notes are assembled from one place instead of being
> reconstructed from commit history.

## Live TV: provider checks, add-on resilience, groups and Sports (not released)

- Keep add-on channel catalogs on disk per profile, including offline startup
  when an installed source's manifest cannot load. Preserve rows during a catalog
  outage and resolve channel links only when tuned.
- Add drag and bulk selection to custom-group editing. Give the name, search,
  channel results and ordering controls a single scroll viewport.
- Carry Kodi playlist DRM separately from stream credentials. Add Media3
  ClearKey/Widevine/PlayReady configuration and iOS mpv local ClearKey wiring;
  unsupported declarations fail explicitly. Add an encrypted playback fixture.
- Assign XMLTV guide channels and edit logo URLs directly from channel actions,
  including channels without a working automatic guide match.
- Pin live scores in the player and open official ESPN, NHL and MLB clips from
  finished games. The optional `lodalahsun.com` Android check returned no
  playable channel list; it did not establish playback.
- Verification: **824 local Kotlin tests** and the offline repository script
  suite passed. The older Android add-on
  and encrypted ClearKey playback fixtures passed in separate Android runs, but
  the runs were red on custom-group selection. Latest Android
  build, emulator and iOS simulator runs were queued when documented. See
  [the parity record](LIVE-TV-PARITY.md#current-branch-evidence-through-17a39d0)
  for the exact run links, scope and limits. No release readiness claim.

## Pending profile and Live TV fixes (not released)

- Refuse profile creation when the authoritative account profile read fails; refresh
  before choosing a slot, serialize local creation requests, and display errors instead
  of closing the editor on failure, preventing accidental profile overwrite.
- Preserve playlist channel numbers in the Live TV disk cache and invalidate older
  cached channel lists so those numbers can be repopulated from the source.
- Decode UTF-8 percent-encoded playlist request headers correctly while tolerating
  malformed escapes and legacy single-byte values.
- Decode declared Latin-1, Windows-1252 and UTF-16 playlist bodies, including BOMs,
  while retaining UTF-8 as the default. Added HTTP fixture coverage for redirects,
  gzip, request headers and relative channel/guide metadata.
- Require Android's normal certificate trust and hostname verification for playlist
  downloads instead of silently accepting untrusted TLS certificates. Providers using
  invalid or self-signed certificates must fix their TLS configuration.
- Retain a failed add-on's previously loaded channels independently of successful
  add-on refreshes; distinguish failed catalogues from removed or disabled sources.
- Preserve configured playlist channels when only one source fails and retain add-on
  rows during playlist refresh; keep distinct entries sharing a stream URL.
- Cancel and reload Live TV playlist and guide state when switching profiles; recording
  state isolation is not yet complete.
- Add Sports settings for event scores, channel filtering and match ordering; remove
  notification copy for a reminder function that is not yet available. Refresh all followed
  competitions even beyond the default suggestion limit, with bounded request concurrency.
  Keep prior results for individual failed feeds and indicate when they may be stale.
  Align Sports day boundaries and labels with ordinary daylight-saving changes.
- Resolve device subtitle languages before filtering the subtitle picker, and show
  available languages when no preference is configured.
- Mark expired scheduled recordings as missed rather than capturing a later programme;
  recording remains incomplete and should not be used for production captures.
- Add an opt-in GitHub-hosted macOS runner for independent iOS simulator checks;
  production release workflows continue to use their pinned Apple toolchain.
- Add a dispatch-only Android emulator fixture for playlist import, channel browsing,
  two-channel playback and screenshots. It uses local synthetic media and does not
  establish compatibility with any particular external provider.

## Status at merge

- Merged into `main`; no release, no tag, no published APK/IPA, no announcement.
- Android: built and verified in CI (all four ABIs, release and debug).
- **Historical diagnostic build:** that CI build was installed on a device and
  verified working — see [Device testing](#device-testing) for exactly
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

## Live TV — the list belongs to the viewer

The visibility and display rules were written and tested but nothing in the app
could set any of them, so a viewer who wanted one channel hidden, or one name
changed, had no way to say so. Each rule now has a place to set it:

- **Hide a channel or a group** from the channel sheet's menu. Settings lists
  what is hidden, with Show per entry and Show all.
- **Rename a channel, give it a number, rename its group**, and pick its logo,
  from the same menu. Stored per profile, one record per kind, so setting a
  number never rewrites a name and a provider renaming its channel does not lose
  the viewer's name for it.
- **Order the list** by playlist, number or name, in settings.
- **Group tags**: a switch per tag scanned from the loaded channels ("US", "4K"),
  hiding every group whose name carries it. A tag is a whole segment or word,
  never a substring, so "AR" matches "AR | Arabic" and not "Arena".
- **Clean names**: words to strip from the edges of channel and group names.

Two things the previous state hid:

- `LiveTvFilterPanelRow` was dead code that the parity document listed as the
  sorting/filtering panel; the live screen uses `LiveTvChannelControls` and
  `LiveTvPanelFilterChip`. The dead composables are gone and the document now
  names the code that runs.
- A playlist that failed to load reported only its name. The reason now travels
  with it, so a link that answered with a web page reads as that.

Tests: 11 codec cases (a rename survives the file, a name containing a separator
comes back whole, an unknown record kind is ignored) and the filter suite is now
compiled by `scripts/kotlin-test.sh`, which had been running only the sports
tests — 62 filter cases existed and passed only in CI.

## Live TV Sports — the matching engine

The sports helpers ported over the last weeks were never called: nothing in the app matched a
game to a channel, so the Sports section could list a scoreboard and nothing else. The engine
that does the matching now exists, as `LiveTvSportsMatcher`, ported from the reference
`SportsMatcher` with the same four steps and the same scores:

- **the guide** — a show around kick-off naming both teams (score 100), the description too, a
  replay or a show far from kick-off excluded;
- **the channel's own name** — "NFL 03: Bears @ Lions" (95), never a playlist separator row;
- **the network ESPN lists** — with a sports show on at that time (62 national, 52 local), never
  FOX News for FOX, and the viewer's own channel for a network (75);
- **the viewer's own picks** — this game (200), its team (150), its competition (140), and a
  channel they said is wrong is left out.

Ranking follows the reference: the viewer's picks first, then their preferred groups and their
own region, then how sure the match is, the picture quality, and the score. Four-channel copies
(FHD/HD/SD) are grouped. A game the viewer has linked skips the guide search, as the reference
does, because the link decides the channel. The guide is read through the existing
`LiveTvSportsGuideScan` and `LiveTvSportsTerms`; a half-hour's finds are kept between searches
and reused while the guide and that half-hour's games are unchanged.

Tests: 26 cases in `LiveTvSportsMatcherTest`, covering each of the four steps, the exclusions
(a replay, a distant show, a separator row, FOX News for FOX, a blocked channel) and the
ranking. `scripts/kotlin-test.sh` is 661 tests, 0 failed.

## Not done

- No version bump, no tag beyond the existing convention, no published artifact,
  no announcement.
- The initial comparison did not include the later multiview, recording,
  reminders and parental-control work. Their current implementation and verification
  status is recorded in [Live TV parity](LIVE-TV-PARITY.md).

## Release readiness

Not released, and not drafted. `v0.1.22` is published and its assets were built
from a tree without these changes, while `streambridge.version.properties` still
declares `0.1.22`; a release built today would carry the same version label as
different code. The next version has to be chosen and bumped first, which the
scope of this pass excludes. The full reasoning is in
[`RELEASE-STATUS-0.1.23.md`](RELEASE-STATUS-0.1.23.md), and the open-issue triage
is in [`ISSUE-TRIAGE.md`](ISSUE-TRIAGE.md).


## Live TV: sports destination and playlist input (in progress)

- The Sports tab opens a dedicated hub with event details, followed leagues and
  teams, standings, and channel matches. The new route retains full feed team IDs
  and checks parental locks before starting a channel. This is not yet a full
  parity implementation: additional sports feeds and controls need implementation;
  this new destination also needs its own device testing.
- URL playlist inputs accept a missing scheme (defaulting to HTTP, as in the
  reference). Explicit HTTPS addresses remain HTTPS.
- For playlists without a custom User-Agent, HTTP 403/406 and non-playlist web
  responses can retry using the player User-Agent; an explicitly configured agent
  is never replaced by this retry. Successful fallback is used for playback too.
- These changes have model-level tests. The new Compose destination requires a
  full application build and on-device verification; the lightweight Kotlin
  harness does not compile Compose.

## External rating provider order

- Let the user reorder the external rating providers (IMDb, TMDB, Rotten Tomatoes,
  Metacritic, Trakt, Letterboxd, Audience Score, MAL) in Settings → MDBList
  ratings. The order is stored per profile (Android + iOS) and included in the
  settings sync payload. The details meta row, tablet hero and home hero now
  render their ratings in the chosen order, with the previous fixed order as the
  default.
- Add `MdbListRatingOrderTest` covering the pure order helpers.

## Player, subtitles and continue-watching fixes (not released)

- Derive imported subtitle font ids from the file's SHA-256 so a synced font choice
  resolves on every device; migrate legacy random ids to the content id and resolve a
  saved id to the font's current id.
- Load external ASS subtitles into libass as an external track instead of reloading the
  video, keeping the playback buffer; Automatic Subtitle Sync retimes the external track
  when one is present.
- Match the skip button to the TV client: swipe to dismiss, stable alpha (no blink) and
  fixed motion duration so the auto-hide progress keeps moving with system animations
  off.
- A completion only makes an in-progress resume stale when the completed episode is at
  or after the resume's position and was recorded more recently, so a rewatch of an
  earlier episode no longer hides the resume.
- Show a single loading circle in the play button while buffering; restore the
  transparent status bar after the Android splash exits; use the theme's label font
  family in the jelly navigation tab labels.
- Declare the certificate-rejection playlist test with a block body so JUnit4 runs it
  instead of reporting an initialization error.

## Torrent engine, iOS multiview audio and test fixtures (not released)

- Update the native torrent engine to 0.1.9 on Android and iOS. The new engine adds a
  download stream mode and per-stream peer statistics for the offline download work;
  existing playback calls are unchanged.
- Declare the Android/iOS multiview audio seam so the iOS build imports the audio
  session activation helper explicitly instead of failing to resolve it.
- Run the self-signed-certificate playlist test against an IPv4 loopback fixture bound
  to 127.0.0.1, so it reaches the TLS handshake instead of failing to connect on ::1.

## 1.1.0-beta.9 integration (not released)

- Subtitle format badges (SDH, ASS, PGS, VobSub) now show in the subtitle list on
  both Android engines and the iOS MPV bridge.
- New **Show End Time** playback setting: the remaining time label beside the seek
  bar can be shown or hidden.
- Saved titles and detail pages open from the offline cache when the network is
  unreachable, and downloaded streams carry a distinct source label.
- Smart Streams auto-play and ranking wired into the phone and tablet stream screens.
- iOS audio route changes (headphones, Bluetooth, speaker) are handled by the MPV
  bridge, and the bridge caches the audio track list per tracks generation.
- Skip button and the next-episode / movie-recommendation cards share one bottom-end
  stack, so the cards sit above the skip button instead of covering it.
- The episode navigator keeps the selected season across configuration changes and
  the home row-placement tests are restored.
- Offline torrent downloads: a magnet/torrent stream can be enqueued as a P2P
  download. The engine opens a download stream in the background, the UI shows
  the queued/waiting state and live peer/rate statistics, and finished files are
  merged into the downloads library with the usual subtitle/skip-index options.
  On Android the scheduler marks the transfer foreground; on iOS it runs through
  the in-app delegate with range resume (206/416-aware).
- Live TV: refreshing channels, EPG or Sports spins the section icon, ignores
  repeat taps and toasts the outcome; strings localized for `id`/`in`/`pl`.
- Download speed sampling now uses 500 ms samples with millisecond-precision
  byte deltas and resets the baseline when the byte count moves backwards.
- Remember the stream's `bingeGroup` on each download item (from
  `behaviorHints.bingeGroup`).
- AniList tracking: when a reference has no Anime ID mapping, the resolver
  searches by title (romaji/english/native/userPreferred + synonyms, ±1 year)
  and accepts non-anime Simkl cross-ids; caught-up airing anime with progress
  stay in Continue Watching as next-up seeds.
- Carried in the same import (earlier recorded as not ported, now present and
  wired in the tree): Trakt snapshot sync rewrite, Simkl rewatch consent/runs,
  tracking completion bar/player run reporting, ClearKey add-on DRM, subtitle
  RTL BiDi, Smart Downloads, and live peer statistics on download rows. The
  only recorded item still absent is server original-file downloads. See
  `docs/SOURCE-SYNC-MATRIX.md` for the per-commit list.
- Android/iOS app icons: add the supporters' gold app icon option (mipmap and
  Xcode `AppIconGold` set) with its own splash/launch assets, and match the
  platform splash logo and JSON animation to the chosen icon
  (`splash_<icon>.json`, per-icon `ic_splash_logo_*` drawables). The Android
  splash themes move from `values-v31` into `values` so the per-icon themes
  apply on every API level.
- Completed the beta.9 base and locale string resources that the import left
  out: the download filter strings, the `strings_mdblist.xml` rating-order keys
  for `fr`/`pt-rBR`, the 18 rating artwork PNGs, and the six download strings in
  the default locale. Fixed duplicated resource keys and merge-corrupted
  `values-vi`, `values-zh` and `strings_cloud_posters.xml` resource files, and
  restored StreamBridge branding in `values-pt`.

- Build/CI: the iOS release compile now forks the Kotlin/Native compiler into its
  own JVM with a 16384M heap, and the iOS memory profile is rewritten on every run
  instead of only when its marker is absent. In-process compiles share the Gradle
  daemon heap, so the release compile died with `Compilation failed: Java heap
  space` on the larger source tree.

## 1.1.0-beta.9 integration — follow-up fixes (not released)

- In-player toolbar customizer: the beta.9 merge kept the fork's 3-state
  `PlayerToolbarLayout` (bar / overflow / hidden plus alignment) and the
  toolbar and legacy-button editors but dropped every consumer. The controls,
  the toolbar/header buttons and the runtime panel state are wired back, and the
  legacy layout exposes a customize top button again.
- Restored four wiring sites the merge dropped: the five `UsenetPlayback` prepare /
  ready / tracks / decoder startup markers and the first-frame and next-release
  fallback hooks in the player, and the duplicated hero block in `HomeRepository`
  and duplicated skip-buttons row in `PlaybackInterfaceSettings`.
- iOS: the Swift app now builds for the Simulator again. The iOS 26/27 Simulator
  SDK no longer declares `MTLDrawable.addPresentedHandler`, so the capture-path
  call in `MetalLayer` is guarded with `#if !targetEnvironment(simulator)` (device
  builds compile unchanged; the Simulator cannot start PiP anyway). The
  simulator CI step now names the failing `simctl` command instead of only an
  exit code.
- The `HomeCatalogSettingsRepositoryTest` row-placement assertion was restored to
  its intended escaped quotes; the malformed literal had failed the host-test
  compile before any test ran.
