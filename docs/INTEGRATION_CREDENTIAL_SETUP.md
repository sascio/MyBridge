# Integration credential setup

This document is the post-release reference for configuring the five tracking
integrations StreamBridge supports: **Simkl**, **MDBList**, **Trakt**,
**WeTrakr** and **AniList**.

Nothing here contains a real credential and no credential is committed to this
repository. StreamBridge ships with Simkl and MDBList already configured for the
current release; Trakt, WeTrakr and AniList credential fields are ready to be
filled in by you after installing 0.1.22.

> **Read this first — two different kinds of secret**
>
> 1. **Developer credentials** identify the *application* to the provider
>    (a client ID, sometimes a client secret, sometimes an API key). They are the
>    same for every user of a build. In StreamBridge they come from GitHub
>    Secrets at build time **or** are typed once in
>    **Settings → Integrations → Integration credentials**.
> 2. **User tokens** are issued after *you* sign your own account in. They are
>    per profile, encrypted at rest, and never leave the device.
>
> "API key present" is not "account connected". Settings shows the two states
> separately and only reports **Connected** after the provider's token exchange
> succeeded.

---

## Where credentials can be supplied

There are exactly two supported paths, and they resolve in this order:

| Priority | Source | How |
| --- | --- | --- |
| 1 | **On device** | Settings → Integrations → Integration credentials → *Add* / *Replace*. Encrypted with the Android Keystore (Android) or Keychain (iOS). |
| 2 | **At build time** | GitHub repository secret `NUVIO_LOCAL_PROPERTIES_BASE64`, a base64-encoded `local.properties` file decoded before Gradle runs. |

A value saved on the device is deliberately allowed to win over the compiled-in
value: a field that appeared to accept a new client ID but kept using the old
one would be a lie. *Reset saved* removes the device value and falls back to the
build value.

Values entered on the device:

- are encrypted with an AES/GCM key held in the platform keystore,
- are bound to the credential field they were saved for (a value copied to
  another field will not decrypt),
- are never written to logs, crash reports, URLs (except where the provider's
  own API requires it, see MDBList) or the diagnostics screen,
- survive updates, profile switches and sign-out,
- are removed by *Reset saved* and by uninstalling the app.

---

## 1. Simkl — configured, verify after updating

**Status in 0.1.22:** already configured from the release build; no action
required unless you want to replace the registration.

1. **Register:** <https://simkl.com/settings/developer/> → *Create a new app*.
2. **Credentials:** `Client ID` only. Simkl's sign-in uses PKCE
   (`S256`), so there is no client secret in the mobile flow.
3. **Redirect URI:** `nuvio://auth/simkl` (the value compiled into the app).
   Add it to the Simkl app as an allowed redirect URI.
4. **Configure:** build-time `SIMKL_CLIENT_ID`, or paste the ID in
   Settings → Integrations → Integration credentials → Simkl.
5. **Test:** on the credentials page press **Test connection**. Simkl's device
   endpoint either issues a fresh device code (success) or rejects the client.
6. **Connect your account:** Settings → Integrations → Tracking → Simkl →
   *Connect*. Simkl's PIN/device (`AUTH V1`) path is intentionally not offered,
   because V2 clients reject it.

Common failures:

| Message | Cause | Fix |
| --- | --- | --- |
| `Missing SIMKL_CLIENT_ID` | No client ID in this build and none saved | Paste the client ID |
| Device code rejected | Registration does not allow the redirect URI | Add `nuvio://auth/simkl` |
| Account shows *Sign-in expired* | Token revoked on Simkl's side | Reconnect |

---

## 2. MDBList — configured, verify after updating

**Status in 0.1.22:** the OAuth client ID is configured from the release build.
The optional API key is not required to sign in.

MDBList has **two independent values**, and they are not interchangeable:

| Value | What it is for | Required? |
| --- | --- | --- |
| **Client ID** | The public OAuth device-flow client id used to sign your MDBList account in | Yes, for connecting an account |
| **API key** | A personal key used for rating/metadata lookups | No |

1. **Register / find the client ID:** <https://mdblist.com/preferences/> →
   *API access*. The device-flow client id is the public value; there is
   **no** `MDBLIST_CLIENT_SECRET` for a device-flow client — do not add one.
2. **Find your API key:** the same *API access* section shows your personal API
   key.
3. **Configure:** build-time `MDBLIST_CLIENT_ID` and (optionally)
   `MDBLIST_API_KEY`, or paste either on the credentials page.
4. **How the key is sent:** MDBList's public API documents the key as an
   `apikey` **query parameter** (`https://api.mdblist.com/user?apikey=…`). That
   is the only place a credential appears in a URL, it is the provider's own
   documented mechanism, and those URLs are never logged by StreamBridge.
5. **Test:** the credentials page tests the API key first when one is present
   (`/user`), otherwise the OAuth client id.
6. **Connect:** Settings → Integrations → Tracking → MDBList.

Common failures:

| Message | Cause | Fix |
| --- | --- | --- |
| `MDBList connection is unavailable in this build.` | No client ID compiled in and none saved | Paste the client ID |
| `MDBList rejected this API key.` | Key revoked or mistyped | Re-copy from *API access* |
| Ratings missing but account connected | Account has no ratings, or providers disabled | Check Ratings settings |

---

## 3. Trakt — **needs a Client ID; no Client Secret**

**Status in 0.1.22:** the app implements Trakt's current OAuth contract. You must
provide a Client ID after installing. **Do not look for a Client Secret — new
Trakt applications do not issue one.**

### What changed at Trakt

Since **1 October 2026** (`trakt/trakt-api#974`):

- new applications are created at <https://developer.trakt.tv/> (*My Apps*)
  after linking a GitHub account,
- apps get a **Client ID and no Client Secret** ("This app signs users in with
  PKCE"),
- `client_secret` is optional and deprecated on every `/oauth` body,
- every OAuth route moved to **`https://auth.trakt.tv`**; the data API stays on
  `https://api.trakt.tv`,
- PKCE with `S256` is the supported sign-in; the authorize endpoint rejects a
  request without `code_challenge` for these apps,
- refresh tokens are **single-use** and rotate on every refresh.

StreamBridge 0.1.22 sends `code_challenge`/`code_challenge_method=S256` on the
authorize URL, `code_verifier` on the token exchange, sends `client_secret` only
if one was configured, and stores the rotated refresh token after every refresh.
A secret from an app registered before October 2026 still works — paste it in
the optional *Trakt Client Secret* field and it will be sent as before.

### Exact steps

1. **Register:** <https://developer.trakt.tv/> → sign in → link GitHub →
   *My Apps* → *Create app*.
2. **Credentials to obtain:** **Client ID** only.
   *(Client Secret: none is issued. Leave the StreamBridge field empty.)*
3. **Redirect URI:** Trakt development apps only accept loopback redirects.
   Register **`http://localhost`** and set the same value in StreamBridge
   (Settings → Integration credentials → *Trakt Redirect URI*).
   An `https://` Universal/App Link or a custom scheme such as
   `nuvio://auth/trakt` requires a **production** Trakt app.
4. **Add yourself as a member:** development apps only let the users listed on
   the app sign in.
5. **Configure StreamBridge:** paste the Client ID on the credentials page (or
   set `TRAKT_CLIENT_ID` as a build-time property). Press **Test connection**;
   it calls a public Trakt endpoint with `trakt-api-key`.
6. **Connect:** Settings → Integrations → Tracking → Trakt. Use the device-code
   path if the browser round-trip cannot return to the app.

### Known limitation (unchanged by this release)

The bundled redirect default is `nuvio://auth/trakt`. A Trakt **development**
app only accepts `http://localhost`, and that URL cannot deliver the callback
back to the app on a phone. Therefore:

- **device-code sign-in works with a development app** (it needs only the
  Client ID and opens `https://auth.trakt.tv/activate`),
- **browser sign-in needs either** a production Trakt app with an `https://`
  link you control, **or** the code typed back manually.

The app never claims a connection it did not get: the account only turns
*Connected* after the token exchange succeeds.

Common failures:

| Message | Cause | Fix |
| --- | --- | --- |
| `code_challenge is required for this client` | App is PKCE-only and the request had no challenge — should not happen in 0.1.22; report if seen | n/a |
| `Trakt rejected this Client ID.` | Wrong ID, or app not created yet | Re-copy from *My Apps* |
| Sign-in page says access denied | Your account is not a member of the app | Add your Trakt username under *Members* |
| Works for 7 days then stops | Refresh token was not rotated | Fixed in 0.1.22; reconnect if it happened on an older build |

---

## 4. WeTrakr — needs a Client ID (and optionally an API key)

**Status in 0.1.22:** the integration, storage and settings fields exist and work
with a device-authorization sign-in. WeTrakr is a small third-party service; its
public API documentation is not as complete as Trakt's, so verify the
registration flow in the provider's portal before relying on it.

1. **Register:** contact/register through <https://wetrakr.com>. A WeTrakr
   *client ID* is issued for an application registration.
2. **Credentials to obtain:**
   - **Client ID** — required for the device-authorization sign-in,
   - **API key** — optional; sent as the `wetrakr-api-key` header. If blank, the
     client ID is used for that header, which is what WeTrakr's device client
     expects.
3. **Redirect / activation:** the device flow shows a user code and the
   verification URL returned by the provider (`https://wetrakr.com/activate`).
   No redirect URI has to be registered.
4. **Configure:** `WETRAKR_CLIENT_ID` / `WETRAKR_API_KEY` at build time, or the
   two fields on the credentials page. Leaving both blank keeps the compiled-in
   client ID, which is what a stock build uses.
5. **Test:** the credentials page calls WeTrakr's public `/health` endpoint; when
   an API key is present it is included, so the test covers the key too.
6. **Connect:** Settings → Integrations → Tracking → WeTrakr.

Common failures:

| Message | Cause | Fix |
| --- | --- | --- |
| `WeTrakr rejected the credentials.` | Key/ID wrong, or account suspended | Re-check the registration |
| `Missing WETRAKR_CLIENT_ID` | Blank build value and nothing saved | Enter the client ID |
| Health check fails but sign-in works | Provider blocks the health route for your IP | Treat the test as advisory |

> **Honest status:** WeTrakr does not publish an OAuth specification comparable
> to Trakt's or AniList's. StreamBridge implements the flow its current client
> uses (device authorization + `wetrakr-api-key` header). If WeTrakr changes that
> contract, the sign-in will fail visibly rather than silently — there is no
> simulated success state anywhere in the integration.

---

## 5. AniList — needs a numeric Client ID

**Status in 0.1.22:** a compiled-in client ID is used by default; you can replace
it with your own registration without rebuilding.

1. **Register:** <https://anilist.co/settings/developer> → *Create New Client*.
2. **Credentials to obtain:** **Client ID** — a **numeric** id.
   AniList also shows a **Client Secret**; StreamBridge's native sign-in does not
   use it, and **a client secret must never be shipped inside a mobile binary**.
   Leave the StreamBridge *AniList Client Secret* field empty.
3. **Redirect URI:** `nuvio://auth/anilist`. Add that exact value to the AniList
   client.
4. **Flow:** AniList's mobile grant returns the token in the redirect fragment
   (`response_type=token`), so no token exchange or refresh is involved. Tokens
   are stored per profile in the platform keystore and cleared on disconnect.
5. **Configure:** `ANILIST_CLIENT_ID` at build time, or the field on the
   credentials page.
6. **Test:** the credentials page checks the graphql endpoint and that the id is
   numeric. AniList only validates the id during sign-in, and the test says so.
7. **Connect:** Settings → Integrations → Tracking → AniList.

Common failures:

| Message | Cause | Fix |
| --- | --- | --- |
| `AniList client ids are numeric.` | The secret (or the app name) was pasted | Copy the Client ID |
| `Missing ANILIST_CLIENT_ID` | Blank field and no compiled default | Enter the numeric id |
| Authorize page rejects the redirect | Client has a different redirect URI | Add `nuvio://auth/anilist` |
| `AniList is rate limiting right now.` | 429 from graphql | Wait and retry; the client also throttles |

---

## What you must enter after installing 0.1.22

| Integration | Field | Required | Where to get it |
| --- | --- | --- | --- |
| Simkl | Client ID | Already configured | <https://simkl.com/settings/developer/> |
| MDBList | Client ID | Already configured | <https://mdblist.com/preferences/> |
| MDBList | API key | Optional | same page |
| **Trakt** | **Client ID** | **Yes** | <https://developer.trakt.tv/> → My Apps |
| Trakt | Client Secret | **No — do not add one** | n/a |
| Trakt | Redirect URI | Only if you registered a different one | `http://localhost` for a development app |
| **WeTrakr** | **Client ID** | **Yes** (blank = compiled-in default) | <https://wetrakr.com> registration |
| WeTrakr | API key | Optional | registration |
| **AniList** | **Client ID** (numeric) | Optional (compiled default exists) | <https://anilist.co/settings/developer> |
| AniList | Client Secret | **No — never** | n/a |

### Checklist

1. Install 0.1.22.
2. Settings → Integrations → **Integration credentials**.
3. Trakt: paste the Client ID → **Test connection** → expect *Trakt accepted this
   Client ID.*
4. WeTrakr: paste the Client ID → **Test connection**.
5. AniList: paste the numeric Client ID → **Test connection**.
6. Settings → Integrations → **Tracking** → sign each account in.
7. Confirm each card reads **Connected** with your username, not just *Credentials
   saved*.

If a test fails, the message names the provider and the HTTP status. Nothing is
logged that contains a credential value, so a screenshot of the message is safe
to share.

---

## Build-time configuration (maintainers)

The release workflows read one secret, `NUVIO_LOCAL_PROPERTIES_BASE64`, which is
a base64-encoded `local.properties`:

```properties
# .properties keys the build understands (values are NOT shown — never commit them)
TRAKT_CLIENT_ID=
TRAKT_CLIENT_SECRET=
TRAKT_REDIRECT_URI=http://localhost
SIMKL_CLIENT_ID=
SIMKL_APP_NAME=nuvio
MDBLIST_CLIENT_ID=
MDBLIST_API_KEY=
ANILIST_CLIENT_ID=
WETRAKR_CLIENT_ID=
WETRAKR_API_KEY=
```

Pipeline, end to end:

```
GitHub secret NUVIO_LOCAL_PROPERTIES_BASE64
  → decoded to local.properties before Gradle (release-draft.yml, ios-release.yml)
  → GenerateRuntimeConfigsTask (composeApp/build.gradle.kts)
      → TraktConfig / SimklConfig / MdbListConfig (BUILD_* inputs)
      → IntegrationCredentialBuildConfig (one map used by Settings)
  → IntegrationCredentials resolves user value → build value → missing
  → provider client reads the resolved value
  → Settings → Integration credentials shows provenance and can test it
```

`SIMKL_APP_NAME` must stay `nuvio`: it is the registered application's API
identity, not user-facing branding.

Use **Actions → Check tracking secrets** (read-only, presence only) to confirm
the secret decodes and contains the expected keys before cutting a release. It
never prints a value.
