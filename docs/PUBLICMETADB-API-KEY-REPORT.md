# PublicMetaDB API-key configuration — implementation report

Branch `arena/44a0924a-mybridge`, commits `607f88c`, `182d6f9`, `48a6f36`, `b9659d8`.
Status: implemented, built, and gated in CI. **Awaiting device-testing approval.**

## 1. Upstream source

| | |
|---|---|
| Repository | `luqmanfadlli/NuvioMobile-Enhanced` |
| Revision | `6c2ad7937171965608d05005080b96ca19345379` |

Not Nuvio Official (`NuvioMedia/NuvioMobile`), which has no PublicMetaDB code at
all, and not an independent redesign.

The feature was already ported from this revision in earlier work. Re-diffing
every upstream PublicMetaDB file against this tree shows **14 of 15 are
byte-identical**, including all eight files under `features/publicmetadb/`, both
platform implementations, the logo, and the three string tables
(`values`, `values-id`, `values-in`).

The fifteenth file differed by one line, and that line was the defect.

## 2. The defect

`composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/PublicMetaDbProviderCard.kt`

```kotlin
credentialsConfigured = auth.isAuthenticated   // this tree
credentialsConfigured = true                   // upstream 6c2ad793
```

`TrackingProviderCard` uses that value as `enabled = credentialsConfigured && !isLoading`
on the Connect button, and renders its `missingCredentialsMessage` (an error) on
the line below when it is false.

With `auth.isAuthenticated` — which is true only *after* a key is stored — a
profile with no key got a **disabled Connect button** plus an
"unavailable in this build" error. The API-key dialog was therefore unreachable,
and a fresh install could never configure PublicMetaDB at all. Storage,
validation and request authentication were all correct and all unreachable.

Restored upstream's value behind a named function, `publicMetaDbCredentialsConfigured()`,
so the gate is asserted by a unit test instead of being an unremarked literal.

## 3. StreamBridge files changed

| File | Change |
|---|---|
| `.../features/settings/PublicMetaDbProviderCard.kt` | `credentialsConfigured` restored to upstream behaviour; extraction into `publicMetaDbCredentialsConfigured()`; comment recording why |
| `.../commonTest/.../publicmetadb/PublicMetaDbApiKeyTest.kt` | new — 14 tests |
| `.github/apk-no-publicmetadb-key.py` | new — packaged-APK gate |
| `scripts/tests/apk-no-publicmetadb-key-test.py` | new — 13 checks for that gate |
| `.github/workflows/build.yml` | new step: run the gate on the packaged release APK |
| `scripts/tests/run-tests.sh` | run the gate's tests |

Nothing else changed: Trakt, Simkl, MDBList, AniList and WeTrakr are untouched,
and no settings screen was redesigned.

## 4. How the key flows (unchanged, and now verified)

```
Settings → PublicMetaDB card → Connect → PublicMetaDbApiKeyDialog
        → Tracker.connect(key)        trim; empty → MISSING_KEY, no request
        → api.verify(key)             GET /api/external/lists, Bearer <key>
                                     200 → VALID   401/403 → INVALID
                                     429 → RATE_LIMITED   403+challenge → BLOCKED
        → store.authorize(key)        persisted ONLY on VALID
        → PublicMetaDbAuthStore       AES/GCM, AndroidKeyStore,
                                      SharedPreferences nuvio_publicmetadb_auth,
                                      key profile.<id>, AAD bound to profile
        → PublicMetaDbApiClient       header("Authorization", "Bearer $apiKey")
```

Per-profile: yes, as upstream. Unencrypted storage: none.

## 5. Tests

`PublicMetaDbApiKeyTest` (14, `composeApp/src/commonTest`) asserts on **recorded
HTTP requests**, not UI state, because storage can be right while requests still
leave unauthenticated:

- save / update / retrieve / delete; per-profile isolation; blank rejected
- the raw key never appears in `PublicMetaDbAuthState` (hint is the last 4 chars)
- `Authorization: Bearer <key>` is on the wire; an updated key is used by the
  next request
- a missing or revoked key fails locally — **no request leaves the app**
- a 401 clears the stored key
- `verify()`: 200 → VALID, 401 → INVALID, empty → invalid with no request
- the Connect gate does not depend on already being authenticated

Together with the five existing `PublicMetaDbTokenTest` tests: 19.

## 6. No key embedded in the APK

`PublicMetaDB` is absent from the build-time credential map by design.
`composeApp/build.gradle.kts` generates `IntegrationCredentialBuildConfig` from
nine fixed `CredentialKey` storage ids and fails the build unless the emitted
keys equal them exactly — so there is no channel through which
`local.properties`, an environment variable, a `-P` property or an Actions
secret could reach this provider.

New CI step **"Verify the packaged APK carries no PublicMetaDB API key"** asserts
this on the built arm64-v8a APK: no `publicmetadb_api_key`-style name anywhere in
the string pool, and the persistence identity
(`nuvio_publicmetadb_auth`, `com.nuvio.media.publicmetadb.credentials.v1`) still
present, so a build that silently forgot saved keys also fails.

Result on the shipped APK: `no build-time PublicMetaDB credential channel in 1 apk(s)`.

### This gate was wrong first, and the real APK proved it

The first version failed the very build it was added to protect. Its synthetic
fixtures agreed with it; both were wrong. Two bugs, both only visible on a real
release APK:

1. **Per-dex persistence check.** It required the persistence ids in every dex.
   They live in whichever dex holds `PublicMetaDbPlatform.android.kt`, so a
   classes.dex-only requirement reported them missing in an image that has them.
   Now aggregated across the image.
2. **"Key-shaped string" scanning.** A release APK is R8-minified: 24–36
   character mixed literals are everywhere — mangled class names, hex digests —
   and are indistinguishable from an opaque token by shape. It reported eight
   candidates in a shipping APK, none of them a key. That gate would have failed
   every build forever. String shape cannot establish that no key was
   hardcoded, so it is no longer a verdict; `--list-shape-candidates` prints a
   masked count as an observation.

The honest statement is: **no build-time channel exists, and the persistence
identity is intact** — both provable from the binary. "This APK contains no
string that could be a key" is not provable that way, and is not claimed.

## 7. CI

| | |
|---|---|
| Run | [48225201956](https://github.com/sascio/MyBridge/actions/runs/48225201956) — **success** |
| Commit | `b9659d8` (final; earlier green run `48223760016` on `48a6f36`) |
| Android job | `Nuvio-core full Android APK` — success, all steps |
| Kotlin tests | `:composeApp:check` passed; also passed on Kotlin/Native in run [48213145118](https://github.com/sascio/MyBridge/actions/runs/48213145118) |
| Script tests | success |

Artifacts (all four ABI variants are packaged inside the release artifact):

| Artifact | ID |
|---|---|
| `Stream-Bridge-CI-full-release-APK-not-production` | `16248286177` |
| `Stream-Bridge-CI-full-debug-APK` | `16247472237` |
| `Stream-Bridge-apk-identity-report` | `16247282584` |
| `Stream-Bridge-unit-test-report` | `16247122899` |

**Caveat, stated plainly:** this environment cannot reach the artifact or
release-asset storage hosts, so I could not download the APKs to hash them or
inspect them locally. Their per-ABI checksums are produced by the workflow's own
"Report APK identity and checksums" step, which passed. Verify from the artifact
page if a second opinion is wanted.

## 8. Not done, by instruction

- PR #382 not merged
- No release published
- No GitHub Secrets changed

## 9. For device testing

1. Settings → Tracking → PublicMetaDB. Connect must be **tappable with no key
   entered** (this is the fix).
2. Enter a bad key → clear invalid-key error, nothing saved.
3. Enter a real key → connects, shows a masked hint.
4. Force-stop and reopen → still connected (encrypted persistence).
5. Switch profile → **not** connected there (isolation).
6. Watch library sync; then Disconnect → key gone.
