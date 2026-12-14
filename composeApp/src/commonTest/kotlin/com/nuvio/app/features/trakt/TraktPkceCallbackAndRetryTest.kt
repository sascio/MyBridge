package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Trakt signs in with PKCE: a client id alone is enough, and no client secret is
 * required or sent. These tests cover the three things a user actually hits — the
 * callback Trakt redirects back to, a callback that fails, and the device-token poll
 * that has to keep trying while the user is still typing the code.
 *
 * The existing `TraktOAuthContractTest` covers URL shape; this file covers callback
 * handling and retry, and re-asserts that no secret is needed.
 */
class TraktPkceCallbackAndRetryTest {

    // ---- callback handling ------------------------------------------------

    @Test
    fun aSuccessfulCallbackYieldsCodeAndState() {
        val params = parseTraktAuthCallback("nuvio://auth/trakt?code=abc123&state=xyz789")

        assertEquals("abc123", params.code)
        assertEquals("xyz789", params.state, "state must survive the callback so it can be verified")
        assertNull(params.error)
    }

    @Test
    fun aDeniedAuthorizationSurfacesTheProviderError() {
        val params = parseTraktAuthCallback(
            "nuvio://auth/trakt?error=access_denied&error_description=The+user+denied+the+request&state=xyz789",
        )

        assertNull(params.code, "there is no code to exchange when the user declines")
        assertEquals("access_denied", params.error)
        assertEquals(
            "The user denied the request",
            params.errorDescription,
            "a '+' encoded space must be decoded so the message is readable",
        )
    }

    @Test
    fun anUnknownAuthorizationCodeIsReportedAsAnError() {
        val params = parseTraktAuthCallback(
            "nuvio://auth/trakt?error=invalid_grant&error_description=Invalid+authorization+code&state=xyz789",
        )
        assertEquals("invalid_grant", params.error)
        assertNull(params.code)
    }

    @Test
    fun aCallbackWithoutAParameterBlockIsTreatedAsEmptyNotAsASuccess() {
        val params = parseTraktAuthCallback("nuvio://auth/trakt")
        assertNull(params.code, "a callback with no query is not a successful sign-in")
        assertNull(params.error)
    }

    @Test
    fun blankParametersAreIgnoredRatherThanTreatedAsValues() {
        // `?code=&state=` is what a truncated redirect looks like; it must not be
        // exchanged as if it were a real code.
        val params = parseTraktAuthCallback("nuvio://auth/trakt?code=&state=")
        assertNull(params.code)
        assertNull(params.state)
    }

    @Test
    fun percentEncodedValuesAreDecoded() {
        val params = parseTraktAuthCallback("nuvio://auth/trakt?code=a%2Fb%2Bc&state=s%20t")
        assertEquals("a/b+c", params.code)
        assertEquals("s t", params.state)
    }

    @Test
    fun theCallbackIsNotMistakenForAQuerylessDeepLink() {
        // The app also receives plain deep links; only one carrying a query can be
        // an OAuth result.
        val params = parseTraktAuthCallback("nuvio://open/media/42")
        assertNull(params.code)
        assertNull(params.error)
    }

    // ---- retry / poll behaviour -------------------------------------------

    @Test
    fun pollingKeepsGoingWhileTheUserHasNotActivatedYet() {
        // 400 is Trakt's "authorization_pending": the normal state right after the
        // code is shown, so it must not be treated as a failure.
        assertEquals(TraktDevicePollAction.PENDING, traktDevicePollAction(400))
        assertEquals(TraktDevicePollAction.PENDING, traktDevicePollAction(502), "a transient 5xx must keep polling")
        assertEquals(TraktDevicePollAction.PENDING, traktDevicePollAction(500))
    }

    @Test
    fun pollingBacksOffWhenToldToSlowDown() {
        assertEquals(TraktDevicePollAction.SLOW_DOWN, traktDevicePollAction(429))
    }

    @Test
    fun pollingStopsOnTerminalStates() {
        assertEquals(TraktDevicePollAction.DENIED, traktDevicePollAction(418), "the user rejected the code")
        assertEquals(TraktDevicePollAction.EXPIRED, traktDevicePollAction(410), "the device code expired")
        assertEquals(TraktDevicePollAction.FAILED, traktDevicePollAction(404))
        assertEquals(TraktDevicePollAction.FAILED, traktDevicePollAction(409))
    }

    @Test
    fun aSuccessfulPollAcceptsTheToken() {
        assertEquals(TraktDevicePollAction.ACCEPT, traktDevicePollAction(200))
        assertEquals(TraktDevicePollAction.ACCEPT, traktDevicePollAction(201))
    }

    // ---- no client secret required ----------------------------------------

    @Test
    fun aClientIdAloneIsAUsableCredential() {
        assertEquals(
            TraktCredentialMode.PUBLIC_CLIENT_PKCE,
            traktCredentialMode(clientId = "a-client-id", clientSecret = ""),
            "PKCE is the default and needs no secret",
        )
    }

    @Test
    fun anEmptyClientIdIsNotUsable() {
        assertEquals(
            TraktCredentialMode.UNCONFIGURED,
            traktCredentialMode(clientId = "   ", clientSecret = ""),
            "whitespace is not a configured client id",
        )
        assertEquals(
            TraktCredentialMode.UNCONFIGURED,
            traktCredentialMode(clientId = "", clientSecret = "a-secret-but-no-id"),
            "a secret without a client id is still unusable",
        )
    }

    @Test
    fun aLegacySecretIsStillHonouredForOldRegistrations() {
        assertEquals(
            TraktCredentialMode.LEGACY_CONFIDENTIAL_CLIENT,
            traktCredentialMode(clientId = "a-client-id", clientSecret = "a-legacy-secret"),
            "apps registered before the cut-off keep working, but this is never required",
        )
    }

}
