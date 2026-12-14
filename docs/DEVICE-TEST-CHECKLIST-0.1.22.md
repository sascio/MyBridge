# Device testing checklist — StreamBridge `0.1.22` (122) from PR #382

Build: commit `327588c` on `arena/44a0924a-mybridge`, workflow run
[48114995984](https://github.com/sascio/MyBridge/actions/runs/48114995984)
(`workflow_dispatch`, `upload_artifacts=true`).

> **Read this before you trust a green tick.** CI compiled the APKs and proved the
> five client IDs reached the generated Kotlin. It did **not** authenticate against
> any provider. Every item below is unverified until you run it on the phone.

---

## 1. Install the right file

Your phone is almost certainly `arm64-v8a`. Both of these are installable:

| Install this | File (inside the artifact ZIP) | Why |
| --- | --- | --- |
| **Recommended** | `androidApp-full-arm64-v8a-release.apk` | Smaller, optimised, per-ABI |
| Fallback | `androidApp-full-arm64-v8a-debug.apk` | Bigger, unoptimised, but easier to attach a debugger to |

Install with:

```bash
adb install -r androidApp-full-arm64-v8a-release.apk
```

Do **not** install over a production-signed build — the signature differs, so
Android will refuse it. Uninstall the store build first if you have one.

### Verified facts (read from the APK files, not from Gradle config)

| Field | Value | How it was established |
| --- | --- | --- |
| Package id | `com.streambridge.app` | `aapt2 dump badging` on each APK |
| Version name | `0.1.22` | matches `streambridge.version.properties` |
| Version code | `122` | matches `streambridge.version.properties` |
| Signing | signature **verifies** (`apksigner` exit 0, v2 scheme) | all eight APKs |
| Signing key | **not production**; identity is not CI-verified | workflow injects no release keystore, so Gradle falls back to the debug signing config |

### SHA-256 per APK (this run only)

```text
fb8cbdfa34b40812b08137cc98e975a299365bcd31121e1310641c456bbc351e  androidApp-full-arm64-v8a-release.apk   (77,299,392 bytes, arm64-v8a)
8ae6a8faf53a23ada1f233b86418b87d338e65f378e5ab795ea37381ce902807  androidApp-full-arm64-v8a-debug.apk   (114,251,498 bytes, arm64-v8a)
6334815fdf8782ba78823262a8061ed1073dfda12378edeb7708df0d0619400c  androidApp-full-armeabi-v7a-release.apk   (74,153,678 bytes, armeabi-v7a)
a441a40a91a98888c9cc905189d8cafdd9ba24b942c85ee28498643de4ac5bdd  androidApp-full-armeabi-v7a-debug.apk   (110,685,864 bytes, armeabi-v7a)
11103bdb0e8341f51eefdb46a1237a4fb31f71c27a53837db56e74c9c367ee67  androidApp-full-x86-release.apk   (80,392,470 bytes, x86)
ea8b0ecc8b5b4bb0b7f89c70b3adbcd626d2ff093d4a75f54809ab77fc862431  androidApp-full-x86-debug.apk   (118,855,296 bytes, x86)
0d0dc0d12dad2535c939dd1d548b782547572af283f85849871958df51ec5911  androidApp-full-x86_64-release.apk   (80,533,753 bytes, x86_64)
9da06dbd548cbd8a07e4775d8cfb1c2fc012ada8b4268a4cb7a7d64a554cf481  androidApp-full-x86_64-debug.apk   (118,737,247 bytes, x86_64)
```

**Where to get the authoritative checksums.** The eight values are published as
check-run notices on run [48114995984](https://github.com/sascio/MyBridge/actions/runs/48114995984)
and in its job summary. Annotations are capped at ten per step, which is why the
report emits one line per APK and nothing else. To read them:

```bash
gh api repos/sascio/MyBridge/check-runs/<check-run-id>/annotations --jq '.[].message'
```

Then verify on your machine:

```bash
sha256sum androidApp-full-arm64-v8a-release.apk
```

If the value differs, the download is corrupt — re-download, do not install.

> **Honest limitations.**
> 1. The checksums were produced and published by the build; this sandbox cannot
>    reach the artifact blobs, so they were not re-hashed from a downloaded ZIP.
>    Running `sha256sum` after download is what closes that gap.
> 2. The signing *key* could not be named: the certificate walk did not resolve a
>    fingerprint on these APKs. That the signature **verifies** was measured; that
>    it is the debug key is inferred from the workflow not supplying a release
>    keystore. Gradle's config says it falls back to debug signing, so the
>    inference is sound, but it is an inference.
> 3. `signing=signed` in the run notices means "valid signature, key unnamed" —
>    not "unsigned".

---

## 2. What "connected" looks like, in general

Every provider uses the same card widget
(`TrackingProviderCard`), so the state is always one of:

| Card state | What you see | Meaning |
| --- | --- | --- |
| **Disconnected** | `Connect <Provider>` button, short description | no account linked on this profile |
| **Awaiting approval** | a code / "Open sign-in page" / "Finish sign-in" | OAuth or device flow started, not completed |
| **Connected** | `Connected as <name>` + `Sync now` + `Disconnect` | token stored against this profile |
| **Missing credentials** | "…is unavailable in this build" | client id absent — **must not happen in this build** |

**The single most important check**, for Trakt, Simkl, MDBList, AniList and WeTrakr:
press **Connect** and confirm you get an approval step, *not* the
"unavailable in this build" message. That message is the exact symptom the
credential pipeline work exists to prevent, and it is the one failure CI cannot
rule out for you.

### Accounts are per profile

Connections are stored per profile. If a card says "Disconnected" while another
profile is connected, that is correct behaviour, not a bug. Test on one profile
and stay on it.

---

## 3. Provider by provider

### 3.1 Trakt — OAuth/PKCE, account, sync

Build-time id: `TRAKT_CLIENT_ID` (**present**, verified). No client secret is
compiled in; a PKCE-only install must connect normally.

| Step | Expected |
| --- | --- |
| Settings → Tracking → Trakt | Card shows **Connect Trakt** and a sign-in description |
| Tap Connect | A chooser or approval step appears: browser approval, or the **device code** method ("Enter a code at trakt.tv/activate", with a copy button) |
| Complete approval | App returns to itself and the card becomes **Connected as `<your username>`** |
| Tap **Sync now** | Brief syncing state, then `Last synced <date time>` |
| Open a film/series and mark progress | Progress appears on trakt.tv within a minute |

**Success:** `Connected as <username>` **and** `Last synced …` after a sync.
**Incomplete:** card stuck on awaiting approval, or a code that trakt.tv rejects.
**Failure:** "Trakt is not configured in this build" → stop and report; the
client id did not reach the app despite CI saying it did.

Distinguish the two failure smells: *"not configured"* is a build problem;
*"authorization failed / expired"* is a registration or clock problem on Trakt's
side. They need different fixes, so note which one you see.

### 3.2 Simkl — OAuth, account, sync

Build-time id: `SIMKL_CLIENT_ID` (**present**, verified).

| Step | Expected |
| --- | --- |
| Settings → Tracking → Simkl | **Connect Simkl** |
| Tap Connect | `Open Simkl Login` / approval step opens in browser |
| Approve | Returns to app; **Connected as `<user>`** (falls back to the literal label *Simkl user* if the profile name is unavailable — that is not a failure) |
| **Sync now** | `Last synced …` |

**Success:** connected plus a completed sync.
**Failure signals:** "Missing SIMKL_CLIENT_ID" → build problem. "Simkl code
expired. Start again." → approval took too long, retry. "Simkl did not accept the
sign-in callback." → redirect URI mismatch on the Simkl app registration.

### 3.3 MDBList — connection and ratings

Build-time id: `MDBLIST_CLIENT_ID` (**present**, verified).

| Step | Expected |
| --- | --- |
| Settings → Tracking → MDBList | **Connect MDBList** |
| Tap Connect | `Approve the connection in your MDBList account` + `Open sign-in page` |
| Approve | **Connected as `<name>`** |
| **Sync now** | `Last synced …` |
| Ratings | Open a title's ratings row: MDBList ratings load (source shows MDBList/IMDb-style scores) |

**Success:** connected, sync completes, and ratings actually render rather than
showing a "credentials required" prompt.
**Specific failure to watch:** "Connect MDBList in Tracking or enter an API key
to fetch ratings" appears when ratings are requested without credentials. Seeing
it *after* a successful connection means the ratings path is not reusing the
connection — worth reporting.

There is also a per-profile API-key override in the ratings settings ("An API key
overrides your connected account"). Leave it empty for this test so the connected
account is exercised.

### 3.4 AniList — implicit grant with the supplied build-time id

Build-time id: `ANILIST_CLIENT_ID` (**present as a build override**, verified — the
app is *not* using its built-in default `53329`).

AniList is **implicit grant**, not code+secret: the token comes back in the URL
fragment. There is no client secret anywhere in this flow, by design.

| Step | Expected |
| --- | --- |
| Settings → Tracking → AniList | **Connect AniList** |
| Tap Connect | Browser opens `anilist.co` authorize page showing **your AniList app's name**, not "Nuvio" |
| Approve | App regains focus; **Connected as `<username>`** |
| **Sync now** | `Last synced …`, list/progress counts populate |

**Success:** the authorize page shows **your** app name — that is direct proof the
supplied client id (not the default) is in the APK — followed by connected + sync.
**Failure signals:** "AniList connection is unavailable in this build" → the id
did not reach the app. The page showing "Nuvio" instead of your app → wrong id,
report which name you saw.
**Incomplete:** browser approves but the app never becomes connected → the
`nuvio://auth/anilist` redirect did not come back; note the browser you used.

### 3.5 WeTrakr — device activation with the supplied build-time id

Build-time id: `WETRAKR_CLIENT_ID` (**present as a build override**, verified — not
the built-in default).

| Step | Expected |
| --- | --- |
| Settings → Tracking → WeTrakr | **Connect WeTrakr** |
| Tap Connect | A code sheet appears with a short activation code and a link to the WeTrakr activation page |
| Enter the code on that page and approve | App polls; card flips to **Connected as `<username>`** on its own |
| **Sync now** | `Last synced …` |

**Success:** the code is accepted at WeTrakr and the card becomes connected
without you touching the app again.
**Failure signals:** "The activation code expired. Try again to get a new code."
→ you were slower than the code lifetime; retry. "Connection was declined." →
the approval was refused at WeTrakr. "WeTrakr connection is unavailable in this
build" → id did not reach the app.

Note the code is issued for **your** client id, so an id mismatch typically shows
up as the activation page rejecting the code, not as an app error.

### 3.6 PublicMetaDB — per-profile API key

**No build-time credential.** This provider authenticates with a per-profile API
key stored encrypted on device; CI cannot and does not inject anything for it.

| Step | Expected |
| --- | --- |
| Settings → Tracking → PublicMetaDB | **Connect PublicMetaDB** |
| Tap it | `Enter your PublicMetaDB API key` prompt |
| Paste key, confirm | **Connected with key ending `<last chars>`** |
| **Sync now** | `Last synced …` |
| Metadata | Open a title: PublicMetaDB-backed metadata/ratings render |

**Success:** the card shows only the **last few characters** of the key — if it
ever shows the whole key, that is a privacy bug, report it. Then a completed sync
and metadata that loads.
**Failure:** "PublicMetaDB connection is unavailable in this build" would be a
regression (nothing should gate it at build time). An invalid-key error means the
key itself was rejected by PublicMetaDB, not a client problem.

---

## 4. Result table to fill in

| Provider | Approve step appeared | Connected as … | Sync now → Last synced | Data appears on provider site | Notes |
| --- | --- | --- | --- | --- | --- |
| Trakt | ☐ | | ☐ | ☐ | |
| Simkl | ☐ | | ☐ | ☐ | |
| MDBList | ☐ | | ☐ | ☐ ratings load | |
| AniList | ☐ app name shown: | | ☐ | ☐ | |
| WeTrakr | ☐ code accepted | | ☐ | ☐ | |
| PublicMetaDB | ☐ key accepted | | ☐ | ☐ metadata loads | |

---

## 5. If something fails, send this

Never paste a client id, secret, API key or access token. Useful and safe:

- the exact card text (screenshot of the card is ideal);
- the provider, the step, and whether the error was "unavailable in this build"
  versus an authorization error;
- Android version and device model;
- for AniList, **which app name** the authorize page showed.

That is enough to tell a build-wiring bug from a provider-side registration
problem without any credential leaving your phone.

---

## Scope of this document

- Nothing here claims OAuth, sync or ratings work — those are the tests.
- What *is* established: the APKs exist, carry `com.streambridge.app` 0.1.22 (122),
  are signed by the CI debug key, and all five client ids were confirmed present in
  the generated configuration for this exact commit.
- PR #382 is unmerged, no release was published, and `NUVIO_LOCAL_PROPERTIES_BASE64`
  was not modified.
