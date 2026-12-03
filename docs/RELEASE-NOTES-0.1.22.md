## StreamBridge 0.1.22

StreamBridge version 0.1.22 (version code 122). Android package and iOS bundle:
`com.streambridge.app`.

## 🌐 StreamBridge website and community

[🌐 Visit StreamBridge](https://streambridgeapp.pages.dev) ·
[Telegram](https://t.me/StreamBridge_App) · [Discord](https://discord.gg/T9apykrjW)

StreamBridge 0.1.22 adds an in-app integration credentials page, signs in to Trakt with PKCE,
and keeps working builds possible without any compiled-in tracking secrets.

## Changes

- **Integration credentials page.** Settings → Integrations → *Integration credentials* lists
  Trakt, Simkl, MDBList, AniList and WeTrakr with their credential state, whether the device
  holds a saved credential and whether the account is signed in. Values are masked, can be
  saved, removed and reset per provider, and never leave the device.
- **Device credentials beat compiled defaults.** Developer credentials entered in the app are
  stored in the Android Keystore and the iOS Keychain and take precedence over the values a
  build was compiled with. A build with no tracking secrets can still be connected after
  install.
- **Trakt PKCE sign-in.** Trakt authorization now uses `auth.trakt.tv` with a fresh code
  verifier per sign-in, an `S256` challenge, validated OAuth state, and no client secret in the
  app — the flow Trakt requires for applications registered from October 2026. Device-code
  sign-in and existing refresh tokens keep working, and a rotated refresh token is persisted
  immediately because refresh tokens are single use.
- **Read-only connection tests.** Each provider has a *Test connection* action that performs a
  single read-only request and reports reachability, authorization and account status. A saved
  key is reported as "not connected" rather than as a working account.
- **No fictitious secrets.** The CI credential check now asserts that an absent
  `local.properties` leaves every generated credential empty, so a public build never ships an
  invented or borrowed key.
- **Setup documentation.** [`docs/INTEGRATION_CREDENTIAL_SETUP.md`](INTEGRATION_CREDENTIAL_SETUP.md)
  documents registration steps, credential names, redirect URIs, secret requirements, where
  each value is configured, testing, troubleshooting and a post-install checklist for every
  provider.
- CloudStream repository authorization, published SHA-256 verification, archive validation and
  the Android-only DEX execution restriction are unchanged.
- Simkl and MDBList keep their existing authentication paths; no working integration was
  replaced or downgraded.

## Downloads

- `androidApp-full-arm64-v8a-release.apk`
- `androidApp-full-armeabi-v7a-release.apk`
- `androidApp-full-x86-release.apk`
- `androidApp-full-x86_64-release.apk`
- `StreamBridge-0.1.22-iOS-unsigned.ipa`
- `checksums.sha256`
- `checksums-ios.sha256`

**Your Media, Your Way.** Made with ❤️ by Saif.
