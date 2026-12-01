<p align="center">
  <img src="branding/streambridge-mark-transparent.png" alt="StreamBridge" width="168">
</p>

<h1 align="center">StreamBridge</h1>

<p align="center"><strong>Your Media, Your Way</strong></p>

<p align="center">
  Android · iOS (sideload) · GPL-3.0 · version <strong>0.1.22</strong> (122)
</p>

StreamBridge is an independent media client. You connect your own catalogs, addons and
plugin sources; StreamBridge brings them together in one place with a player, a library,
watch progress, downloads and optional tracking.

It ships empty. There are no built-in catalogs, no bundled providers and no recommended
streams: what you see is what you configured. StreamBridge does not host, provide or
endorse any content. Use it only with material you are legally entitled to access.

## 0.1.22 preparation

- Android Full requires explicit repository authorization for CloudStream execution;
  a matching hash is not a malware guarantee, and missing hashes are unverified.
  Play Store and iOS do not execute CloudStream DEX. See the
  [upstream review](docs/UPSTREAM-1.0.0-AUDIT.md) for the limits of the 1.0.0 comparison.
- Version 0.1.22 is under preparation. Published updater metadata remains at the
  last release until production artifacts are built and verified.

## Highlights in 0.1.22

- **Integrations have an in-app settings page.** Settings → Integrations → *Integration
  credentials* shows each tracking provider with its credential state, whether the device has
  a saved key and whether it is signed in. Developer credentials (client ids, the MDBList API
  key, redirect URIs) can be entered on the device and stored in the platform keystore instead
  of being compiled in. Per-provider **Test connection** is a read-only probe that never
  pretends a saved key means a connected account. Setup steps for every provider are in
  [`docs/INTEGRATION_CREDENTIAL_SETUP.md`](docs/INTEGRATION_CREDENTIAL_SETUP.md).
- **Trakt sign-in uses PKCE.** Trakt now signs in through `auth.trakt.tv` with a fresh
  code verifier per sign-in, `S256` challenge, state validation and no client secret in the
  app, which is the flow Trakt requires for apps registered from October 2026. Device-code
  sign-in and existing refresh tokens keep working.
- **Builds no longer need secrets baked in.** The generated client configuration prefers a
  device credential over the compiled default, so a build with no tracking secrets can still be
  connected from the app, and the CI credential check asserts that no empty
  `local.properties` leaves a populated credential behind.

## Previous release: 0.1.21

- **CloudStream authorization is a visible action.** The extension details screen and every
  repository card show the authorization state and an **Authorize repository** button, and the
  confirmation names the repository. Authorizing covers every extension that repository
  provides, CNC Verse and other providers included. A refused install or enable shows a banner
  that carries the authorization action rather than an error with no way forward. Authorization
  stays explicit and per repository: adding a repository never authorizes it and no build
  auto-trusts every repository.
- **Android build provisioning fixed.** The build now validates and repairs the runner's SDK
  (platform, build-tools, CMake and NDK) before Gradle runs and pins the validated NDK, instead
  of failing at configuration time when the runner's NDK directory is incomplete or its SDK
  download cache is corrupt.

The planned unsigned iOS asset name is `StreamBridge-0.1.22-iOS-unsigned.ipa`;
the download becomes available only after a verified release is published.

## Highlights in 0.1.18

- **Core synchronization** — integrated the applicable Enhanced `0.6.11-beta` → `0.6.12-beta`
  source range; per-path dispositions and StreamBridge-specific resolutions are recorded in
  [`docs/SYNC-MANIFEST-0.6.12-beta.md`](docs/SYNC-MANIFEST-0.6.12-beta.md).
- **Subtitles** — preferences can be isolated per device and included in settings export/import;
  profile removal clears the associated subtitle settings. Existing subtitle appearance and
  playback behavior are retained.
- **Player** — chapter navigation and chapter-title controls cover both engines and iOS; Android
  ExoPlayer adds Blu-ray ISO/BDMV/M2TS playback. HLS SPS/PPS initialization, DASH MIME routing,
  Live TV buffering/black-screen handling, and MPV position/error reporting are improved.
- **Live TV and streams** — the HLS quality chooser is available again for Live TV, and saved
  tokenized links can be reused and refreshed when they expire.
- **Simkl** — AUTH V2 PKCE/device authorization, protected refresh-token handling, and refresh
  behavior are integrated without replacing StreamBridge's profile-aware settings and sync flow.
- **Collections and Discord** — folders respect catalog type, and IMDb links in Discord Rich
  Presence are corrected.
- **Translations and tuning** — Dutch, French, Vietnamese and other upstream text updates are
  included; the Anime4K line sharpener is stronger. StreamBridge branding and community strings
  remain localized as StreamBridge.
- **StreamBridge identity** — About Us links to the official website; the website footer provides
  accessible Telegram and Discord links. App IDs, updater/distribution metadata, production
  signing, unsigned iOS distribution, GPL-3.0, motto, and footer credit remain StreamBridge-owned.

## Features

**Home and discovery**
- Catalogs from your addons, Continue Watching, and configurable hero layouts
- Search, title details, trailers, and episode shuffle for series
- Collections and folders for organising what you keep

**Playback**
- Media3/ExoPlayer playback on Android, with an MPV path for formats ExoPlayer handles poorly
- HLS quality selection when a stream exposes master variants
- Gestures: tap-to-seek, pinch zoom, double-tap seek, brightness/volume swipes
- Picture-in-picture, background playback, and an optional external player
- Subtitle styling, per-episode restore, sync-by-ear alignment, and optional libass rendering

**Watch Party**
- Create a party from a title or join with a six-character code or a StreamBridge invite link
- Host-controlled or shared playback control, member list, and in-party chat
- Stream sharing between members when the host enables it

**Library and tracking**
- Library, calendar, lists and downloads
- Ratings and watch progress synced with Trakt, Simkl and MDBList
- Optional Trakt device-code sign-in and Simkl PIN/device sign-in
- AniList ratings alongside TMDB/IMDb sources

**Live TV**
- Channels, EPG and Live TV settings for the sources you configure

**Profiles and customisation**
- Multiple profiles with avatars, optional custom avatar URLs and GIF search
- Themes, navigation styles, poster cards and Liquid Glass toggles
- Profile insights computed off the main thread

**Downloads and cloud**
- Download manager with Wi-Fi-only and storage-location settings
- Cloud library playback for configured servers

**Plugins and extensions**
- Plugin and addon management, kept as separate settings sections
- Plugin runtime with asynchronous timers for compatible plugins
- CloudStream extension support in the sideload (full) distribution, including the
  embedded execution runtime

**Updates and privacy**
- In-app updates from the published GitHub Releases of `sascio/MyBridge` only
- A Privacy & Policy page describing what is stored locally and which services can be contacted

## Install

### Android

Production builds are the published GitHub Releases of this repository. Each release attaches one
APK per ABI plus a checksum file:

| File | Device |
|---|---|
| `androidApp-full-arm64-v8a-release.apk` | Most modern phones and tablets |
| `androidApp-full-armeabi-v7a-release.apk` | Older 32-bit devices |
| `androidApp-full-x86_64-release.apk` | x86_64 emulators / ChromeOS |
| `androidApp-full-x86-release.apk` | x86 emulators |
| `checksums.sha256` | SHA-256 of the four APKs |

Install the APK that matches your device. In-place updates require the same signing certificate,
so install future releases over the existing app rather than uninstalling it.

APKs built by branch CI are debug-signed compile artifacts, not production builds. See
[docs/SIGNING.md](docs/SIGNING.md) for the signing and verification model.

### iOS

iOS builds are published as an **unsigned** IPA on the
[published releases](https://github.com/sascio/MyBridge/releases):

- `StreamBridge-0.1.22-iOS-unsigned.ipa` (version 0.1.22, build 122)

There is no App Store listing. Install it with **AltStore** or **SideStore**, which sign the IPA
with your own Apple ID on your device:

1. Install [AltStore](https://altstore.io) or [SideStore](https://sidestore.io) and complete its
   setup. Both work with a free Apple ID; AltStore needs AltServer on a computer on the same
   network, SideStore pairs once.
2. Add this repository as a source:
   `https://raw.githubusercontent.com/sascio/MyBridge/main/store.json`
3. Install StreamBridge from the source, or use "Install from file" with the downloaded IPA.

A free Apple ID signs for 7 days at a time; AltStore/SideStore refresh the app before it expires.
Free accounts are limited to 3 sideloaded apps and 10 new App IDs per week. A paid Apple Developer
account only changes those limits — the app is the same build.

`store.json` is regenerated from each published release by
`.github/workflows/update-store-source.yml`, so it always points at the real IPA of the newest
version, with its size and SHA-256. See [docs/RELEASE-IOS.md](docs/RELEASE-IOS.md).

## Build from source

Requirements: JDK 21, Android SDK with the platform/build-tools versions from
`gradle/libs.versions.toml`, and — for the libmpv/libass module — the Android NDK and CMake 3.22.1.

```bash
# Debug
./gradlew :androidApp:assembleFullDebug

# Release, one APK per ABI (debug-signed unless production secrets are configured)
./gradlew :androidApp:assembleFullRelease
```

Outputs land in `androidApp/build/outputs/apk/full/{debug,release}/`.

The Play Store flavor is built without the CloudStream execution runtime:

```bash
./gradlew :androidApp:assemblePlaystoreDebug -Pnuvio.android.distribution=playstore
```

iOS builds run on macOS:

```bash
./scripts/prepare-ios-dependencies.sh
./scripts/build-ios-ipa.sh
```

The IPA is written to `build/ios-ipa/` unsigned. See [docs/RELEASE-IOS.md](docs/RELEASE-IOS.md).

## Releases

- Android and iOS builds are produced independently from the same verified tag. The production
  release workflow creates a draft; it is not public until the release is explicitly published after
  checks pass. The unsigned iOS IPA can be attached after the Android assets without publishing a
  partial sideload source.
- The release workflow verifies the selected tag, app version and version code, and refuses to build
  assets when an existing tag points at a different commit. Existing release assets are checked by
  SHA-256 and are never clobbered.
- Production Android builds are signed with the StreamBridge upload key and fail closed if the
  signing secrets are absent. No debug-signed APK is ever attached to a release.
- Release notes and artifacts are listed on the
  [releases page](https://github.com/sascio/MyBridge/releases).

## Project layout

| Path | Contents |
|---|---|
| `composeApp/` | Kotlin Multiplatform app: shared UI and logic, Android and iOS source sets |
| `androidApp/` | Android application module, manifest, native libmpv/libass module |
| `iosApp/` | SwiftUI host, player bridge, Xcode project |
| `branding/` | Canonical StreamBridge marks |
| `docs/` | Signing, iOS release, CloudStream, upstream sync and parity documentation |
| `scripts/` | Asset optimisation, iOS packaging and sideload-source tooling |

## Privacy and network services

StreamBridge stores your profiles, library, watch progress and settings on your device. Some
optional features talk to services you enable:

- Your own addons and plugin sources, at the URLs you add.
- Your own media servers (Jellyfin/Emby-style), if you connect one.
- The account backend used for sign-in, profiles and sync. The default is the public
  `api.nuvio.tv` service operated by NuvioMedia; StreamBridge is not its operator, and a custom
  backend can be configured instead.
- Tracking providers you connect (Trakt, Simkl, MDBList), review services and supporter
  membership, only after you sign in.

Crash reporting is opt-in and can be disabled in Settings → Advanced. The in-app Privacy & Policy
page documents each category, and [NOTICE](NOTICE) lists the third-party components.

## Contributing

Issues and pull requests are welcome. Please keep changes buildable:
`:composeApp:check`, `:androidApp:assembleFullDebug` and `:androidApp:lintFullRelease` are the
minimum gates. Report security issues privately rather than in a public issue.

## Attribution and license

StreamBridge is licensed under **GPL-3.0** — see [LICENSE](LICENSE), [COPYING](COPYING) and
[NOTICE](NOTICE).

StreamBridge is an independent project maintained at `sascio/MyBridge`. It is not an official
Nuvio release and is not affiliated with or endorsed by NuvioMedia. Its core is derived from the
GPL-3.0 NuvioMobile and NuvioMobile-Enhanced projects; the exact pins, copyright holders and
license texts are recorded in [NOTICE](NOTICE) and the upstream parity notes in
[docs/upstream-parity-0.6.3.md](docs/upstream-parity-0.6.3.md). Portions of the optional
libmpv/libass subtitle renderer come from AIOStreams and remain under AGPL-3.0; see
`third_party/AIOStreams/`.

<p align="center"><sub>Made with ❤️ by Saif</sub></p>
