# Unreleased changelog — StreamBridge `0.1.22` (122)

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

## CI build stamp, and the debug-vs-production signing trap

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

To reproduce: install the artifact, then check the About footer shows the
expected build stamp. If the footer shows no stamp, the installed binary is not
the artifact.

## Not done

- No version bump, no tag, no release, no published artifact.
- No CI secrets modified; nothing needs regenerating to install a CI build.
