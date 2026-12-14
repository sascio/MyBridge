# Release status — why no draft was created

Internal record, written 2026-12-11 after the Live TV and stream-end work merged
to `main` at `af2cae0`.

## Short version

**No GitHub draft release was created, and none should be yet.** Two independent
gates block it, and neither may be worked around.

## Gate 1 — the version is not bumped, by design

`streambridge.version.properties` still declares `0.1.22` (122), and `v0.1.22`
is a **published** release with seven assets already attached:

```
androidApp-full-arm64-v8a-release.apk
androidApp-full-armeabi-v7a-release.apk
androidApp-full-x86-release.apk
androidApp-full-x86_64-release.apk
StreamBridge-0.1.22-iOS-unsigned.ipa
checksums.sha256
checksums-ios.sha256
```

The released APKs were built from a tree that does not contain this pass's
changes. `scripts/verify-release-target.sh` pins the expected tag to the version
file, so any release built today would be labelled `v0.1.22` while containing
different code than the published `v0.1.22`. That is a false release: two
artifacts claiming one version, one of them unverifiable against the published
checksums.

Bumping to `0.1.23` is the correct fix, and it is deliberately **not** done here:
the standing instruction for this work is no version bump, no tag, and no
release. Doing it unilaterally would also silently invalidate the pinned
`v0.1.22` release notes and the store metadata.

## Gate 2 — the draft cannot be produced without material that is not available

`.github/workflows/release-draft.yml` creates a draft only when all five of
`android`, `ios`, `preflight-verification`, `verify-ios` and `ios-tests` succeed.
Its `draft` job downloads an artifact named
`StreamBridge-production-full-release-apk`, which exists only if
`NUVIO_RELEASE_STORE_BASE64`, `NUVIO_RELEASE_STORE_PASSWORD`,
`NUVIO_RELEASE_KEY_ALIAS` and `NUVIO_RELEASE_KEY_PASSWORD` are configured.

Whether those secrets are set cannot be read from here — the secrets API returns
403 for this token — but the repository's own documented state is that CI APKs
are **debug-signed** and that no production keystore is injected. A production
APK therefore cannot be built in this environment, and a release must not
contain a debug-signed APK.

The draft is also triggered by, or expects, tag `v0.1.22`, which already exists
and is already published. Re-creating it is not a draft.

## What would make a draft possible

1. Decide the next version and bump `streambridge.version.properties`,
   `iosApp/Configuration/Version.xcconfig`, `README.md` and add
   `docs/RELEASE-NOTES-<version>.md`.
2. Confirm the production keystore secrets are configured, then run
   `release-draft.yml` with the new tag so it builds signed APKs, the unsigned
   IPA, and the verification jobs.
3. Review the draft's notes, which must be assembled from
   [`CHANGELOG-UNRELEASED.md`](CHANGELOG-UNRELEASED.md), and perform the
   per-provider device checklist before publishing.

## What was verified instead

- Android: full unit test suite, both `assembleFull` variants, lint, APK
  identity/checksum, credential and PublicMetaDB-key checks — all green on
  `145dad8`.
- iOS: Kotlin/Native compile plus simulator tests — green on the same commit.
- iOS IPA: the unsigned IPA is produced by its own workflow; this pass did not
  run it again because no iOS release-path code changed (the Live TV and player
  changes are shared code covered by the simulator tests).

Nothing in this pass published, tagged, or announced anything.
