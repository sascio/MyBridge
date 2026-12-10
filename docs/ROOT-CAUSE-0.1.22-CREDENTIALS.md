# Root cause: 0.1.22 providers reported "unconfigured" with credentials compiled in

Commit `2d99e42` · run [48146883365](https://github.com/sascio/MyBridge/actions/runs/48146883365) · 3/3 jobs green
PR #382 open, unmerged · no release published · no secret or Base64 change

---

## The defect, in one sentence

`generateRuntimeConfigs` wrote the credential map keyed by build names
(`"TRAKT_CLIENT_ID"`), while `IntegrationCredentials.registerBuildConfig()` read it
with `values[key.storageId]` (`"trakt_client_id"`). Every lookup missed.

The ids were compiled into the APK the whole time. Nothing could read them.

## Why each provider failed

| Provider | Message | Path |
| --- | --- | --- |
| Trakt | "TRAKT_CLIENT_ID / TRAKT_CLIENT_SECRET were empty" | `TraktConfig.CLIENT_ID` → `IntegrationCredentials.value(...)` → MISSING → `hasRequiredCredentials()` false |
| Simkl | "Missing SIMKL_CLIENT_ID" | `SimklConfig.CLIENT_ID` → same |
| MDBList | "available in this build" false | `MdbListAuthRepository.clientId()` → `MdbListConfig.CLIENT_ID` → same |
| PublicMetaDB | "unavailable in this build" | **not this bug** — `credentialsConfigured = auth.isAuthenticated`; no build-time credential by design |

The three `*Config` objects are generated too, and all three resolve through the
same unreadable map, so the three failures had one cause.

## Expected vs actual

| | Expected | 0.1.22 actual | Now |
| --- | --- | --- | --- |
| Map key form | `trakt_client_id` | `TRAKT_CLIENT_ID` | `trakt_client_id` |
| Values present | yes | yes | yes |
| Readable by resolver | yes | **no** | yes |

## Where the values were lost

They were not lost. Generation, Gradle wiring, variant selection and packaging all
worked. The loss was at the **read**: a name mismatch between two files, invisible
to compilation and to any check that looked at one file only.

Release and debug were never different: `generateRuntimeConfigs` is a single
variant-agnostic task and both variants include the same source dir.

## Why the previous verification gate passed

Three separate reasons, all now fixed:

1. **It read a build input.** `verify-tracking-propagation.sh` greps the generated
   Kotlin for `"TRAKT_CLIENT_ID" to "…"` and printed `present=true`. True — and
   irrelevant, because the resolver never looks up that name.
2. **A unit test lowercased the keys itself.** `IntegrationCredentialsBuildMappingTest`
   computed `generatedKeys.map { it.lowercase() }`, described it as "the documented
   lowercase() mapping", and asserted against that. No production code performed
   that mapping. The test passed on a map nothing could read.
3. **My first APK inspector measured the enum, not the map.** It treated any
   occurrence of `"TRAKT_CLIENT_ID"` in the DEX string table as a map key. But
   `CredentialKey`'s *enum constants* are named exactly that, and Kotlin stores enum
   names for `name()`/`valueOf()` — so the upper-case strings exist in **every**
   build, correct or broken. The instrument confirmed its own assumption.

## The fix

**`composeApp/build.gradle.kts`** — the map is emitted with storage ids, and
generation fails if the key set drifts from the ids the resolver reads.

**`IntegrationCredentialsBuildMappingTest`** — the artificial lowercasing is gone.

**`GeneratedBuildConfigResolutionTest`** (new) — round-trips the generated map
through `registerBuildConfig()`, the entry point `MainActivity` calls, with no
transformation applied by the test.

**`TrackingProviderConfigurationTest`** (new) — configured/missing for Trakt, Simkl
and MDBList, plus guards that Trakt needs no secret (PKCE) and Simkl has none.

**Trakt strings** — both missing-credentials messages no longer present a client
secret as mandatory; all 31 locales corrected.

**`.github/apk-credential-inspect.py`** — reads the actual map from the packaged
APK's bytecode, and is now a hard gate (`--require-resolvable` plus required ids).

## Reading the map from a minified APK

Four things made this harder than expected, each found only by running against the
real artifact:

1. **R8 renames the class** — a descriptor lookup finds nothing; discovery is by
   content.
2. **R8 merges classes** — one `<clinit>` held both the map and `CredentialKey`'s
   constants, so a whole-method view saw "both key forms" in a correct build.
3. **The enum's arguments look like map entries** — `"trakt_client_id"` appears as a
   constructor argument too.
4. **R8 reorders literals** — keys sit at positions 0,1,5,6,9,10…, so strict
   key/value alternation recovered only 7 of 9.

The extractor now takes the run of key literals that each have a non-key value
beside them and never repeat a key (a repeat marks entry into the enum's argument
block). Verified against the real APK, and each obstacle is now a test fixture.

## Evidence from the packaged APK

`classes4.dex`, arm64-v8a release, run 48146883365:

```
class_present=True map_keyed_by=storage_id map_class=Lrp3; map_literals=18
upper_keys=none
storage_id_keys=trakt_client_id,trakt_client_secret,trakt_redirect_uri,
                simkl_client_id,mdblist_client_id,mdblist_api_key,
                anilist_client_id,wetrakr_client_id,wetrakr_api_key
```

`map_literals=18` is exactly nine keys and nine values. `upper_keys=none` means no
build-name form remains. Compare the same class on `327588c`
(`map_keyed_by=build_name`, `upper_keys=*`, `storage_id_keys=none`).

Presence only throughout: no value appears in any log, annotation or report. The
gate reports value *shapes* (`digits(len=5)`), never contents.

## Regression coverage

| Suite | Count |
| --- | --- |
| `tracking-credential-injection-test.py` | 30 |
| `apk-identity-report-test.py` | 14 |
| `apk-credential-inspect-test.py` | 10 |
| `tracking-credential-injection` + full `run-tests.sh` | green |

The gate fails on the 0.1.22 shape (verified by fixture) and passes the fixed one.

## Constraints honoured

- `NUVIO_LOCAL_PROPERTIES_BASE64` untouched; no secret changed.
- No client secret added — `trakt_client_secret` remains an optional legacy key.
- AniList `53329` and WeTrakr `193cadea…` defaults and overrides preserved.
- PublicMetaDB: no build-time key added; per-profile encrypted key flow unchanged.
- Provider UI untouched; no generic credentials screen.
- PR #382 not merged; no release published.

## Still unproven

OAuth, sync and ratings have **not** been exercised. CI proves the credentials are
present and readable in the packaged APK; it cannot authenticate against a provider.
Device testing is the next step and the only thing that can close this out.
