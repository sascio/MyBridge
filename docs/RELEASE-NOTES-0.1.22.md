## StreamBridge 0.1.22

StreamBridge version 0.1.22 (version code 122). Android package and iOS bundle:
`com.streambridge.app`.

## 🌐 StreamBridge website and community

[🌐 Visit StreamBridge](https://streambridgeapp.pages.dev) ·
[Telegram](https://t.me/StreamBridge_App) · [Discord](https://discord.gg/T9apykrjW)

StreamBridge 0.1.22 is a large release. It moves the app onto the newer
multiplatform codebase, then brings every StreamBridge feature forward onto it
and adds four new ones: **Plex and Silo servers, on-device audio sync, Usenet,
and four-step night mode.**

## Changes

### New: Plex and Silo servers

- Full Plex and Silo support: sign-in, server and library discovery, library
  browsing, watch state, and playback sessions.
- Plex and Silo each get their own brand mark and add-server prompt, so a new
  server is added through the right flow.
- Playback-session and token renewal keep long sessions and profile preloads
  signed in instead of expiring mid-play.
- Remote-playback failures are surfaced to you instead of stalling silently.

### New: Audio Sync (on-device subtitle alignment)

- Audio sync analyses the dialogue in your audio and lines the subtitles up to
  it: dialogue-spot planning, FFT matching, a speech timeline, and a PCM
  timestamp tracker.
- **Silero VAD v5 ships inside the app** and selects the speech windows, so
  silence and music are not treated as dialogue.
- On **Android**, the `sherpa-onnx` speech runtime (pinned by URL and SHA-256)
  and an FFmpeg decoder shim align subtitles to the dialogue when Auto Sync
  cannot find a reliable match. The speech model is an optional download and the
  setting shows its size.
- On **iOS**, audio sync runs but uses the existing mpv-based path only.
  On-device speech recognition is **not available on iOS**: no Apple build of the
  speech runtime exists, so the setting reports the model as unsupported instead
  of pretending to download it. Nothing in the iOS app claims otherwise.

### New: Usenet

- Usenet streaming support: sources, engine settings, ranking profiles and
  statistics.
- The Usenet engine is downloaded per device architecture and **verified by
  SHA-256** before it is packaged into the app.
- A built-in Usenet add-on is available and can be ordered with your other
  add-ons.

### New: night mode with four levels

- Night mode is now **Off, Light, Medium and Strong** instead of on/off, on both
  Android and iOS.
- The player button steps through the four levels.
- Anyone upgrading keeps their previous choice: the old on/off setting is
  migrated to the matching level rather than reset.

### Platform move and visual refresh

- The app now runs on the newer multiplatform UI. All StreamBridge features,
  including profiles, CloudStream, downloads, watch party and the updater, were
  carried over rather than dropped, and every bundled language is included.
- Refreshed Jelly UI styling and episode ratings from the newer sources.

### Downloads and playback

- Updated download presentation, including the download rows on detail screens.
- Playback, preload and session handling were updated alongside the new
  providers.

### Integration credentials

- A new in-app **integration credentials** page collects Trakt, Simkl, MDBList,
  AniList and WeTrakr keys, so a build with no compiled-in secret still works.
- Trakt now signs in with **PKCE**; a client secret is optional and is only
  needed for applications registered before 2026-10-01.
- [`docs/INTEGRATION_CREDENTIAL_SETUP.md`](INTEGRATION_CREDENTIAL_SETUP.md)
  documents registration steps, redirect URIs, where each value is configured,
  testing, troubleshooting, and a post-install checklist for every provider.

### Security and integrity

- CloudStream extensions expose the providers an installed package actually
  registers, with repository authorization, published SHA-256 verification,
  archive validation, and private package storage all still mandatory.
- CloudStream DEX execution stays restricted to the Android Full distribution;
  Play Store and iOS builds never execute downloaded DEX.
- Add-on edits are held back for signed-out and guest accounts.
- Simkl and MDBList keep their existing authentication paths; no working
  integration was replaced or downgraded.

## Downloads

- `androidApp-full-arm64-v8a-release.apk`
- `androidApp-full-armeabi-v7a-release.apk`
- `androidApp-full-x86-release.apk`
- `androidApp-full-x86_64-release.apk`
- `StreamBridge-0.1.22-iOS-unsigned.ipa`
- `checksums.sha256`
- `checksums-ios.sha256`

The iOS IPA is intentionally unsigned so AltStore and SideStore can re-sign it
with your own Apple ID.

**Your Media, Your Way.** Made with ❤️ by Saif.
