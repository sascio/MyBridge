# PublicMetaDB "unavailable in this build" — investigation

Branch `arena/44a0924a-mybridge`. Investigated at `1d81527` (the code the
reported-against APK was built from), fixed at `176ccf9`, and confirmed on a
physical device.

> The temporary CI build stamp described in §7 has since been removed at the
> end of the investigation; About shows only the normal version footer again.

## TL;DR

The source cannot produce that message. I traced every renderer, every gate and
every variant, and `PublicMetaDbProviderCard` passes `credentialsConfigured = true`
unconditionally. One branch in `TrackingProviderCard` renders the string, and it
needs the flag to be false.

So the binary on the device is not this source. And I could not previously prove
that, because **a CI APK and the published release both report `0.1.22 (122)`** —
they are indistinguishable in Settings, and the Full variant's in-app updater
auto-checks at startup.

While the investigation ran, every CI APK carried a temporary build stamp in
About; it has since been removed. Device testing confirmed the fix.

## 1. Which commit and APK

| | |
|---|---|
| Run the user installed | `48225201956` |
| Commit | `b9659d8ef6e8026f774d6b3d2b8a3862ad08aa61` |
| Contains the fix? | yes — `607f88c` is an ancestor |
| `arm64-v8a` release APK | sha256 `9b974ff64961c29d49aedeb98e6c5259bf134f77a2d917d1a638f8750da7bf41`, 77,298,772 bytes |
| Identity | `package=com.streambridge.app version_name=0.1.22 version_code=122` |
| Signing | debug keystore — CI injects no release keystore secrets |

The run is correct and the commit contains the change. **This environment cannot
download that APK** (Artifacts and release assets are served from
`*.blob.core.windows.net` / `release-assets.githubusercontent.com`, both
unreachable here), so I could not read the `credentialsConfigured` value out of
its DEX myself. The build's own APK step and checksum step passed.

## 2. The rendered card

Exactly one card exists for this provider and it is reached by one path:

```
SettingsPage  ->  TrackingSettingsPage.kt:152   TrackingProviderCards(...)
              ->  TrackingProviderCards.kt:242  PublicMetaDbProviderCard(Modifier.fillMaxWidth())
              ->  PublicMetaDbProviderCard.kt:43 TrackingProviderCard(
                      credentialsConfigured = publicMetaDbCredentialsConfigured(),   // :57
```

Checked and ruled out:

- **No duplicate card or route.** One `PublicMetaDbProviderCard.kt`, one
  `TrackingProviderCards.kt`, one call site of each.
- **No variant override.** `composeApp/src/androidFull` and `androidPlaystore` do
  not override anything PublicMetaDB; the only platform file is
  `androidMain/.../PublicMetaDbPlatform.android.kt`.
- **No feature flag.** `AppFeaturePolicy` (both variants) has no PublicMetaDB
  member.
- **No wrapper gate.** The card is an unconditional item in the Column; nothing
  filters it by connection state. The page itself is not gated either.
- **Only one string producer** of "unavailable in this build" for PublicMetaDB:
  `settings_publicmetadb_missing_credentials`, referenced exactly once, at
  `PublicMetaDbProviderCard.kt:70`.

## 3. The click path and where the message comes from

`TrackingProviderCards.kt`:

```kotlin
TrackingConnectionCardMode.DISCONNECTED -> {
    TrackingBrandPrimaryButton(
        label = connectLabel,
        loading = isLoading,
        enabled = credentialsConfigured && !isLoading,      // :575
        onClick = { actionScope.launch { openUrl(onConnectRequested()) } },
    )
    ...
    if (!credentialsConfigured) {                            // :592
        TrackingBrandMessage(text = missingCredentialsMessage, isError = true)
    }
}
```

So the message and the disabled button are the **same condition**. One flag
explains both symptoms. With the current source the flag is
`publicMetaDbCredentialsConfigured()` → `true`, constant, unconditionally:

```kotlin
internal fun publicMetaDbCredentialsConfigured(): Boolean = true
```

There is no code path in this tree that can render that string for PublicMetaDB.

## 4. Other gates checked

- `credentialsConfigured` — one occurrence per card; PublicMetaDB's is the constant.
- `isAuthenticated` — used for `mode` (connected/disconnected) and for enabling
  the PublicMetaDB *library source* options (`TrackingSettingsPage:620`), never for
  the credential gate.
- Build availability — checked (§2), none.
- Provider registration — the card list is unconditional.
- **The in-app updater** — `androidFull` sets `inAppUpdaterEnabled = true` and
  `ensureAutoCheckStarted()` runs at startup for non-debug builds. A debug-signed
  CI APK and a release-signed published APK cannot replace each other by in-app
  update (signature mismatch), but they *are* indistinguishable by version, which
  is the practical problem addressed in §7.

## 5. Compared with Nuvio Enhanced `6c2ad793`

14 of 15 upstream PublicMetaDB files are byte-identical (all eight under
`features/publicmetadb/`, both platform files, the logo, three string tables).
The one difference is `PublicMetaDbProviderCard.kt`, where upstream passes
`true` and this tree now passes a function that returns `true`. Behaviourally
identical; the function exists only to give the unit test a seam.

**Runtime parity holds as far as source can establish it.** The remaining
difference is not in the code.

## 6. Regression test

`composeApp/src/commonTest/.../settings/PublicMetaDbConnectGateTest.kt`

The previous coverage was too weak to catch the thing that matters: it asserted
the *return value* of `publicMetaDbCredentialsConfigured()`, which stays green
even if the card stops calling it, or if a second `credentialsConfigured =`
argument appears. The new test pins the **wiring**:

- extracts every `credentialsConfigured = <expr>` argument from the card's source
  and fails if any is derived from `isAuthenticated` (verified: the matcher does
  reject the old `credentialsConfigured = auth.isAuthenticated` line);
- asserts the flag is `true` for a fresh profile — the state a fresh install is in;
- names the exact string that the false branch renders, so the branch is findable
  from the test.

Honest limit: this is a wiring guard, not device proof. It cannot tell you which
binary is installed. Only §7 can.

## 7. Distinguishable build identifier (retired)

**This section records what was built during the investigation. The stamp no
longer exists:** `AppVersionConfig.CI_BUILD`, the `STREAMBRIDGE_CI_BUILD`
export, the About footer line and the APK read-back step were all removed
once device testing settled the question.

`AppVersionConfig.CI_BUILD`, from `STREAMBRIDGE_CI_BUILD`, which only
`.github/workflows/build.yml` sets (`<short sha>-run<run id>`). About shows a
second footer line `CI build <stamp>` when it is non-empty; local and release
builds generate an empty string, so their UI is unchanged.
**versionName/versionCode are deliberately untouched** — no version bump, no
release, and a test build must not look like a release.

The stamp is read back **out of the packaged APK's DEX** by a new CI step, and
reported as a check annotation, so it does not depend on trusting the build log:

```
androidApp-full-arm64-v8a-release.apk:   ci_build=176ccf9-run48277724181
androidApp-full-armeabi-v7a-release.apk: ci_build=176ccf9-run48277724181
androidApp-full-x86-release.apk:         ci_build=176ccf9-run48277724181
androidApp-full-x86_64-release.apk:      ci_build=176ccf9-run48277724181
   (+ the four debug APKs, same stamp)
```

## 8. The fresh APK

| | |
|---|---|
| Run | [48277724181](https://github.com/sascio/MyBridge/actions/runs/48277724181) — **success** |
| Commit | `176ccf9` |
| Artifact | `Stream-Bridge-CI-full-release-APK-not-production` — id `16268994993` |
| Expected About footer | `CI build 176ccf9-run48277724181` |

`androidApp-full-arm64-v8a-release.apk`
- package `com.streambridge.app`, versionName `0.1.22`, versionCode `122`
- ABI `arm64-v8a`, signed (debug keystore), signature verified
- 77,298,872 bytes
- sha256 `6eb3f2ae3da8037749441eaeecb6f409c6f5a608b058e1c8fffa2a775ef9de77`

Other ABIs in the same artifact: `armeabi-v7a` `17f2c0a0f055c41acaf28aed515e3e0d6c5213fdd74ba369aec4b6b48b35435b`,
`x86` `7add849a53388db35c5ff3d7a5a7731356b3f4c532949ca31b6a90ca06e9472e`,
`x86_64` `2854d4b322671c7659b609685feef43fde32a862ce0ca28908b2f0a93a8bb1da`.

**Checksums above were produced by the workflow from the APK files, not by me
locally** — I cannot download artifacts from this environment. If that matters,
compare against the run's annotation.

## 9. Installing it, and what would prove the diagnosis

The CI APK is **debug-signed**. The published `v0.1.22` is production-signed.
Android refuses to replace one with the other, so:

- If the install **failed** with a signature error, the old production app is
  still there — which is the most likely explanation for the message persisting.
- If the "update" **appeared** to install, it may have been the in-app updater
  re-installing the official release, not your artifact.

**Uninstall `com.streambridge.app` first, then install the artifact.** That
starts from a genuinely fresh profile — the exact condition in the task.

Then check About → the footer must read `CI build 176ccf9-run48277724181`.

- **Footer shows the stamp, and Connect is tappable** → the fix is on device;
  the earlier report was a stale binary.
- **Footer shows the stamp, and it still says "unavailable in this build"** →
  the diagnosis in §1–§5 is wrong despite the exhaustive source trace, and I need
  to look again with a device logcat. I would rather be told that than guess.

## 10. Scope

Unrelated providers and credential storage untouched. PR #382 not merged. No
release published. No secrets changed; nothing Base64 to regenerate.

## 11. Corrections to my own claims

- I previously said the PublicMetaDB card was "still tappable from the
  disconnected state". That was inferred from a comment and was wrong: the same
  flag disables the button and shows the message.
- I then blamed `providers.environmentVariable` for a stalled release build and
  reverted it. That was also wrong: two runs of the **same commit** `efa449a` —
  one finished in 18 minutes, one never left `assemble` for over two hours. That
  was a stalled runner, not the change. The revert stands only because the
  `System.getenv` version is the one now proven to build and ship a stamped APK.
