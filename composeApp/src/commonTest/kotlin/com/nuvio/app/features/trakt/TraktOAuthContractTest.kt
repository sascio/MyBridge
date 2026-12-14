package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Locks down Trakt's current documented OAuth contract
 * (developer.trakt.tv, updated 2026-10-01):
 * `auth.trakt.tv` for every OAuth route, PKCE `S256`, an optional deprecated
 * `client_secret`, and single-use refresh tokens.
 */
class TraktOAuthContractTest {

    @Test
    fun everyOAuthRouteIsOnTheAuthHost() {
        // The data API stays on api.trakt.tv; only /oauth/* moved.
        assertEquals("https://auth.trakt.tv/oauth/authorize", TraktOAuthContract.AUTHORIZE_URL)
        assertEquals("https://auth.trakt.tv/oauth/token", TraktOAuthContract.TOKEN_URL)
        assertEquals("https://auth.trakt.tv/oauth/revoke", TraktOAuthContract.REVOKE_URL)
        assertEquals("https://auth.trakt.tv/oauth/device/code", TraktOAuthContract.DEVICE_CODE_URL)
        assertEquals("https://auth.trakt.tv/oauth/device/token", TraktOAuthContract.DEVICE_TOKEN_URL)
        assertEquals("https://api.trakt.tv", TraktOAuthContract.DATA_API_BASE_URL)
        assertFalse(TraktOAuthContract.AUTHORIZE_URL.contains("api.trakt.tv"))
    }

    @Test
    fun credentialModeTreatsAclientIdAloneAsUsable() {
        assertEquals(
            TraktCredentialMode.PUBLIC_CLIENT_PKCE,
            traktCredentialMode(clientId = "abc", clientSecret = ""),
        )
        assertEquals(
            TraktCredentialMode.LEGACY_CONFIDENTIAL_CLIENT,
            traktCredentialMode(clientId = "abc", clientSecret = "shh"),
        )
        assertEquals(
            TraktCredentialMode.UNCONFIGURED,
            traktCredentialMode(clientId = "  ", clientSecret = "shh"),
        )
    }

    @Test
    fun authorizationUrlCarriesThePkceChallengeAndState() {
        val url = buildTraktAuthorizationUrl(
            clientId = "client-id",
            redirectUri = "http://localhost",
            state = "state-value-1234567890abcdef",
            codeChallenge = "challenge-value",
        )
        assertTrue(url.startsWith("https://auth.trakt.tv/oauth/authorize?"))
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("client_id=client-id"))
        assertTrue(url.contains("redirect_uri=http%3A%2F%2Flocalhost"))
        assertTrue(url.contains("state=state-value-1234567890abcdef"))
        assertTrue(url.contains("code_challenge=challenge-value"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertFalse(url.contains("client_secret"))
    }

    @Test
    fun authorizationUrlRefusesAMissingChallengeOrState() {
        assertTrue(
            runCatching {
                buildTraktAuthorizationUrl("id", "http://localhost", "state-value-1234567890abcdef", "")
            }.isFailure,
        )
        assertTrue(
            runCatching {
                buildTraktAuthorizationUrl("id", "http://localhost", "", "challenge")
            }.isFailure,
        )
        assertTrue(
            runCatching { buildTraktAuthorizationUrl("", "http://localhost", "s".repeat(20), "c") }.isFailure,
        )
    }

    @Test
    fun codeExchangeSendsTheVerifierAndOmitsAnAbsentSecret() {
        val json = TraktAuthorizationCodeBody(
            code = "code",
            clientId = "id",
            clientSecret = null,
            redirectUri = "http://localhost",
            codeVerifier = "verifier",
        ).toJson()
        assertTrue(json.contains("\"code_verifier\":\"verifier\""))
        assertTrue(json.contains("\"grant_type\":\"authorization_code\""))
        assertFalse(json.contains("client_secret"), "a PKCE-only app must not send a secret key")
    }

    @Test
    fun codeExchangeStillSendsALegacySecretWhenConfigured() {
        val json = TraktAuthorizationCodeBody(
            code = "code",
            clientId = "id",
            clientSecret = "legacy",
            redirectUri = "http://localhost",
            codeVerifier = "verifier",
        ).toJson()
        assertTrue(json.contains("\"client_secret\":\"legacy\""))
        assertTrue(json.contains("\"code_verifier\":\"verifier\""))
    }

    @Test
    fun refreshSendsTheRedirectUriTraktChecks() {
        val json = TraktRefreshTokenBody(
            refreshToken = "refresh",
            clientId = "id",
            clientSecret = "",
            redirectUri = "http://localhost",
        ).toJson()
        assertTrue(json.contains("\"grant_type\":\"refresh_token\""))
        assertTrue(json.contains("\"redirect_uri\":\"http://localhost\""))
        assertFalse(json.contains("\"client_secret\""))
    }

    @Test
    fun deviceBodiesNeedOnlyTheClientId() {
        val code = TraktDeviceCodeBody(clientId = "id").toJson()
        assertEquals("{\"client_id\":\"id\"}", code)
        val token = TraktDeviceTokenBody(deviceCode = "dev", clientId = "id", clientSecret = null).toJson()
        assertTrue(token.contains("\"code\":\"dev\""))
        assertTrue(token.contains("\"client_id\":\"id\""))
        assertFalse(token.contains("client_secret"))
    }

    @Test
    fun callbackParsingReadsCodeStateAndErrors() {
        val success = parseTraktAuthCallback("nuvio://auth/trakt?code=abc%2F123&state=state-xyz")
        assertEquals("abc/123", success.code)
        assertEquals("state-xyz", success.state)
        assertEquals(null, success.error)

        val denied = parseTraktAuthCallback(
            "nuvio://auth/trakt?error=access_denied&error_description=User%20denied%20the%20request",
        )
        assertEquals("access_denied", denied.error)
        assertEquals("User denied the request", denied.errorDescription)

        val empty = parseTraktAuthCallback("nuvio://auth/trakt")
        assertEquals(null, empty.code)
        assertEquals(null, empty.state)
    }

    @Test
    fun devicePollStatusesMapToDistinctOutcomes() {
        assertEquals(TraktDevicePollAction.ACCEPT, traktDevicePollAction(200))
        assertEquals(TraktDevicePollAction.PENDING, traktDevicePollAction(400))
        assertEquals(TraktDevicePollAction.SLOW_DOWN, traktDevicePollAction(429))
        assertEquals(TraktDevicePollAction.DENIED, traktDevicePollAction(418))
        assertEquals(TraktDevicePollAction.EXPIRED, traktDevicePollAction(410))
        assertEquals(TraktDevicePollAction.FAILED, traktDevicePollAction(404))
        assertEquals(TraktDevicePollAction.FAILED, traktDevicePollAction(409))
        // A server hiccup must not kill the flow.
        assertEquals(TraktDevicePollAction.PENDING, traktDevicePollAction(503))
    }

    @Test
    fun developmentAppsOnlyAcceptLoopbackRedirects() {
        assertTrue(TraktOAuthContract.isDevelopmentAppRedirectUri("http://localhost"))
        assertTrue(TraktOAuthContract.isDevelopmentAppRedirectUri("http://127.0.0.1:8080/cb"))
        assertFalse(TraktOAuthContract.isDevelopmentAppRedirectUri("nuvio://auth/trakt"))
        assertTrue(TraktOAuthContract.requiresProductionApp("nuvio://auth/trakt"))
        assertTrue(TraktOAuthContract.requiresProductionApp("https://streambridge.example/auth"))
    }

    @Test
    fun jsonEscapingKeepsBodiesValid() {
        val json = traktOAuthJsonBody(listOf("a" to "quote\"slash\\new\nline", "b" to null))
        assertEquals("{\"a\":\"quote\\\"slash\\\\new\\nline\"}", json)
    }
}
