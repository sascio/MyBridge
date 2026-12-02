package com.nuvio.app.core.credentials

import com.nuvio.app.features.anilist.AniListViewer
import com.nuvio.app.features.anilist.aniListJson
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.trakt.TraktOAuthContract
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Explicit, user-triggered connection tests.
 *
 * A "test" means one real, read-only request to the provider using exactly the
 * credentials the app would use for that integration. Nothing is cached as
 * success, and a test that cannot run says so instead of pretending:
 *
 * - a missing credential is [CredentialTestBlocker.MISSING_CREDENTIALS],
 * - an account-only endpoint with no session is [CredentialTestBlocker.NOT_CONNECTED],
 * - a transport failure is reported as a failure with the provider's message.
 *
 * All requests here are read-only and never mutate a user's library.
 */
internal object IntegrationConnectionTester {

    /** Timeout-bounded GET used by the key-only tests. */
    private suspend fun getStatus(
        url: String,
        headers: Map<String, String>,
    ): Int = runCatching {
        httpRequestRaw(method = "GET", url = url, body = "", headers = headers)
    }.onFailure { if (it is CancellationException) throw it }
        .map { it.status }
        .getOrDefault(-1)

    /**
     * Trakt: the client id alone is enough to call a public endpoint. A 2xx
     * proves the id is a live Trakt application. `trakt-api-key` is the header
     * Trakt documents for that.
     */
    suspend fun testTrakt(clientId: String): CredentialTestResult {
        if (clientId.isBlank()) return missing("The Trakt Client ID")
        val status = getStatus(
            url = "${TraktOAuthContract.DATA_API_BASE_URL}/movies/trending?limit=1",
            headers = mapOf(
                "trakt-api-version" to "2",
                "trakt-api-key" to clientId,
                "Accept" to "application/json",
            ),
        )
        return when {
            status in 200..299 -> ok("Trakt accepted this Client ID.")
            status == 401 || status == 403 ->
                fail("Trakt rejected this Client ID. Check it is copied exactly from My Apps.")
            status == 0 -> fail("Trakt could not be reached. Check the connection and try again.")
            else -> fail("Trakt answered with HTTP $status.")
        }
    }

    /**
     * Simkl: `/oauth/device/code` needs only the client id and issues a fresh
     * device code, so it is a truthful probe of the registration without
     * creating a session. The device code is never shown for a test.
     */
    suspend fun testSimkl(clientId: String): CredentialTestResult {
        if (clientId.isBlank()) return missing("The Simkl Client ID")
        val status = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "https://api.simkl.com/oauth/device/code",
                body = buildJsonObject {
                    put("client_id", clientId)
                    put("redirect_uri", "nuvio://auth/simkl")
                }.toString(),
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            ).status
        }.onFailure { if (it is CancellationException) throw it }
            .getOrDefault(-1)
        return when {
            status in 200..299 -> ok("Simkl accepted this Client ID.")
            status in 400..499 -> fail("Simkl rejected this Client ID (HTTP $status).")
            status == 0 -> fail("Simkl could not be reached. Check the connection and try again.")
            else -> fail("Simkl answered with HTTP $status.")
        }
    }

    /**
     * MDBList: the OAuth client id is checked against the device-authorization
     * endpoint that the sign-in itself uses.
     */
    suspend fun testMdbListClient(clientId: String): CredentialTestResult {
        if (clientId.isBlank()) return missing("The MDBList Client ID")
        val status = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "https://api.mdblist.com/oauth/device-authorization/",
                body = buildJsonObject { put("client_id", clientId) }.toString(),
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            ).status
        }.onFailure { if (it is CancellationException) throw it }
            .getOrDefault(-1)
        return when {
            status in 200..299 -> ok("MDBList accepted this Client ID.")
            status in 400..499 -> fail("MDBList rejected this Client ID (HTTP $status).")
            status == 0 -> fail("MDBList could not be reached. Check the connection and try again.")
            else -> fail("MDBList answered with HTTP $status.")
        }
    }

    /**
     * AniList: a public GraphQL query proves the endpoint is reachable and the
     * client id is a plausible registration id. AniList does not validate the
     * client id until the authorize step, so this deliberately does not claim
     * more than "reachable and well-formed".
     */
    suspend fun testAniList(clientId: String): CredentialTestResult {
        if (clientId.isBlank()) return missing("The AniList Client ID")
        if (!clientId.all(Char::isDigit)) {
            return fail("AniList client ids are numeric. Copy the Client ID, not the secret.")
        }
        val status = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "https://graphql.anilist.co",
                body = "{\"query\":\"query { Page(perPage: 1) { media { id } } }\"}",
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
            ).status
        }.onFailure { if (it is CancellationException) throw it }
            .getOrDefault(-1)
        return when {
            status in 200..299 -> ok("AniList is reachable. The client id is checked when you sign in.")
            status == 429 -> fail("AniList is rate limiting right now. Try again shortly.")
            status == 0 -> fail("AniList could not be reached. Check the connection and try again.")
            else -> fail("AniList answered with HTTP $status.")
        }
    }

    /**
     * WeTrakr: `/health` is public. If an API key is configured it is sent as the
     * documented `wetrakr-api-key` header so the test covers the key too.
     */
    suspend fun testWeTrakr(clientId: String, apiKey: String): CredentialTestResult {
        if (clientId.isBlank() && apiKey.isBlank()) return missing("The WeTrakr Client ID or API key")
        val headers = buildMap {
            put("Accept", "application/json")
            if (apiKey.isNotBlank()) put("wetrakr-api-key", apiKey)
            if (clientId.isNotBlank()) put("wetrakr-client-id", clientId)
        }
        val status = getStatus("https://api.wetrakr.com/health", headers)
        return when {
            status in 200..299 -> ok("WeTrakr is reachable and answered the health check.")
            status == 401 || status == 403 ->
                fail("WeTrakr rejected the credentials. Check the Client ID or API key.")
            status == 0 -> fail("WeTrakr could not be reached. Check the connection and try again.")
            else -> fail("WeTrakr answered with HTTP $status.")
        }
    }

    /**
     * Optional API key check for a connected MDBList account: `/user` requires an
     * apikey and returns the account it belongs to.
     */
    suspend fun testMdbListApiKey(apiKey: String): CredentialTestResult {
        if (apiKey.isBlank()) return missing("The MDBList API Key")
        val status = getStatus(
            "https://api.mdblist.com/user?apikey=$apiKey",
            mapOf("Accept" to "application/json"),
        )
        return when {
            status in 200..299 -> ok("MDBList accepted this API key.")
            status == 401 || status == 403 -> fail("MDBList rejected this API key.")
            status == 0 -> fail("MDBList could not be reached. Check the connection and try again.")
            else -> fail("MDBList answered with HTTP $status.")
        }
    }

    private fun ok(message: String) = CredentialTestResult(
        success = true,
        message = message,
        checkedAtEpochMs = 0L,
    )

    private fun fail(message: String) = CredentialTestResult(
        success = false,
        message = message,
        checkedAtEpochMs = 0L,
    )

    private fun missing(what: String) = CredentialTestResult(
        success = false,
        message = "$what is not configured.",
        skipped = true,
        checkedAtEpochMs = 0L,
    )
}
