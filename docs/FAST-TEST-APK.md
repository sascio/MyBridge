# Fast Android phone-test lane

For a quick install on a modern ARM64 Android phone, use the existing **Build
Stream Bridge** workflow on an `arena/**` review branch with
`fast_arm64_test=true` and `upload_artifacts=true`. Do not select the emulator,
Telegram or reconciliation options for this run. An explicitly opted-in review
branch push containing `[fast test]` uses the same lane; ordinary pushes,
pull requests, main and production drafts retain their existing full validation.

The quick lane assembles only the full-distribution debug APK for arm64-v8a.
It builds the Rust JNI module and prepares the Usenet engine for that ABI only,
with no release minification or extra Play Store variant. It retains the same
runtime credential materialization, packaged credential checks, CloudStream
runtime verification, branding checks, APK identity/checksum and native library
presence checks. It is debug-signed and not for publishing. Never uninstall a
production-signed app merely to install a test build.

The fast lane intentionally does not replace host tests, release lint,
multi-ABI/Play Store build validation or instrumented playback tests. Run those
before merging/releasing; do not interpret an ARM64 artifact as evidence they
passed. Measure actual job duration after first run (cold cache and network
downloads can still add time).
