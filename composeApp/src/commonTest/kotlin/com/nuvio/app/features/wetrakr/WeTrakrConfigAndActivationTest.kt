package com.nuvio.app.features.wetrakr

import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.IntegrationCredentials
import com.nuvio.app.core.credentials.IntegrationId
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FakeWeTrakrAuthPersistence : WeTrakrAuthPersistence {
    val profiles = mutableMapOf<Int, String>()
    override fun read(profileId: Int): String? = profiles[profileId]
    override fun write(profileId: Int, value: String?) {
        if (value == null) profiles.remove(profileId) else profiles[profileId] = value
    }
    override fun clear() = profiles.clear()
}

/**
 * WeTrakr connects through the device-authorization grant: the app shows a code, the
 * user approves it on the provider's site, and the app polls until a token appears.
 *
 * `WeTrakrConfig.CLIENT_ID` used to be a `val`, evaluated once when the object was
 * first touched during startup. In a build with no compiled-in id that froze the
 * built-in default, so a client id typed in Settings was ignored, and because
 * `API_KEY_HEADER_VALUE` falls back to the client id, the stale value was also sent
 * as the `wetrakr-api-key` header. These tests pin the getter behaviour and the
 * activation-code handling.
 */
class WeTrakrConfigAndActivationTest {

    @AfterTest
    fun tearDown() {
        IntegrationCredentials.resetIntegration(IntegrationId.WETRAKR)
    }

    // ---- runtime client id resolution -------------------------------------

    @Test
    fun clientIdEnteredInSettingsTakesEffectWithoutARestart() {
        IntegrationCredentials.resetIntegration(IntegrationId.WETRAKR)
        val before = WeTrakrConfig.CLIENT_ID
        assertTrue(before.isNotBlank(), "a built-in client id means WeTrakr is always configured")

        IntegrationCredentials.save(CredentialKey.WETRAKR_CLIENT_ID, "typed-in-settings-client")
        assertEquals(
            "typed-in-settings-client",
            WeTrakrConfig.CLIENT_ID,
            "reading the id again after a save must return the saved value, not an init-time snapshot",
        )

        IntegrationCredentials.reset(CredentialKey.WETRAKR_CLIENT_ID)
        assertEquals(before, WeTrakrConfig.CLIENT_ID, "clearing the override restores the built-in id")
    }

    @Test
    fun apiKeyHeaderFollowsTheClientIdChange() {
        IntegrationCredentials.resetIntegration(IntegrationId.WETRAKR)
        IntegrationCredentials.save(CredentialKey.WETRAKR_CLIENT_ID, "header-follow-client")

        assertEquals(
            "header-follow-client",
            WeTrakrConfig.API_KEY_HEADER_VALUE,
            "with no API key the client id is the header, so a stale id would also be sent as wetrakr-api-key",
        )

        // An explicit API key still wins over the client id.
        IntegrationCredentials.save(CredentialKey.WETRAKR_API_KEY, "explicit-api-key")
        assertEquals("explicit-api-key", WeTrakrConfig.API_KEY_HEADER_VALUE)
        IntegrationCredentials.reset(CredentialKey.WETRAKR_API_KEY)
    }

    @Test
    fun builtInClientIdKeepsTheIntegrationConfigured() {
        IntegrationCredentials.resetIntegration(IntegrationId.WETRAKR)
        assertTrue(WeTrakrConfig.isConfigured, "a blank override must not disable the built-in registration")
    }

    // ---- device activation ------------------------------------------------

    @Test
    fun deviceCodeRequestCarriesTheCurrentClientIdAndShowsTheCode() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = weTrakrClient { request ->
            requests += request
            json(
                """{"device_code":"dev-code-1","user_code":"ABCD-1234","verification_url":"https://wetrakr.com/activate","interval":5,"expires_in":600}""",
            )
        }
        IntegrationCredentials.save(CredentialKey.WETRAKR_CLIENT_ID, "activation-client")

        val pending = client.requestDeviceCode()

        assertEquals("dev-code-1", pending.deviceCode)
        assertEquals("ABCD-1234", pending.userCode, "the user code is what the user types on the activation page")
        assertEquals("https://wetrakr.com/activate", pending.verificationUrl)
        assertEquals(5L, pending.intervalSeconds)
        assertTrue(pending.expiresAtEpochMs > 0, "the code has a deadline so the UI can expire it")

        assertTrue(
            requests.single().bodyText().contains("activation-client"),
            "the device-code request must carry the client id currently configured, not a startup snapshot",
        )
    }

    @Test
    fun aMissingUserCodeIsRejectedInsteadOfShowingAnEmptySheet() = runTest {
        val client = weTrakrClient { json("""{"device_code":"dev-code-1","verification_url":"https://wetrakr.com/activate"}""") }

        val error = runCatching { client.requestDeviceCode() }.exceptionOrNull()

        assertTrue(error is WeTrakrAuthException, "a response without a user code cannot complete activation")
        assertEquals(WeTrakrAuthError.REQUEST_FAILED, (error as WeTrakrAuthException).error)
    }

    @Test
    fun aRateLimitedDeviceCodeRequestIsReported() = runTest {
        val client = weTrakrClient { json("{}", status = HttpStatusCode.TooManyRequests) }
        val error = runCatching { client.requestDeviceCode() }.exceptionOrNull()
        assertEquals(WeTrakrAuthError.RATE_LIMITED, (error as WeTrakrAuthException).error)
    }

    @Test
    fun pollingReturnsPendingThenApproved() = runTest {
        var call = 0
        val client = weTrakrClient {
            call++
            if (call == 1) {
                json("""{"error":"authorization_pending"}""", status = HttpStatusCode.BadRequest)
            } else {
                json("""{"access_token":"wt-access","refresh_token":"wt-refresh","expires_in":3600,"username":"someone"}""")
            }
        }

        assertEquals(WeTrakrDevicePoll.Pending, client.pollDeviceToken("dev-code-1"))

        val approved = client.pollDeviceToken("dev-code-1")
        assertTrue(approved is WeTrakrDevicePoll.Approved, "an approved poll yields tokens")
        assertEquals("wt-access", (approved as WeTrakrDevicePoll.Approved).tokens.accessToken)
        assertEquals("someone", approved.tokens.username)
    }

    @Test
    fun pollingMapsTerminalFailuresToUnderstandableErrors() = runTest {
        // 410 expired, 418 denied, 423 suspended: the statuses the endpoint uses.
        // 403 is NOT a denial here, which is why it must not be listed.
        val cases = listOf(
            HttpStatusCode.Gone to WeTrakrAuthError.CODE_EXPIRED,
            HttpStatusCode(418, "I'm a teapot") to WeTrakrAuthError.ACCESS_DENIED,
            HttpStatusCode.Locked to WeTrakrAuthError.APP_SUSPENDED,
        )
        for ((status, expected) in cases) {
            val client = weTrakrClient { json("{}", status = status) }
            val result = client.pollDeviceToken("dev-code-1")
            assertTrue(result is WeTrakrDevicePoll.Finished, "$status must be a terminal result")
            assertEquals(expected, (result as WeTrakrDevicePoll.Finished).error)
        }
    }

    @Test
    fun aServerErrorKeepsPollingInsteadOfFailingTheActivation() = runTest {
        val client = weTrakrClient { json("{}", status = HttpStatusCode.InternalServerError) }
        assertEquals(
            WeTrakrDevicePoll.Pending,
            client.pollDeviceToken("dev-code-1"),
            "a transient 5xx must not throw away a code the user is about to type",
        )
    }

    @Test
    fun slowDownIsReportedSoTheClientCanBackOff() = runTest {
        val client = weTrakrClient { json("""{"error":"slow_down"}""", status = HttpStatusCode.BadRequest) }
        assertEquals(WeTrakrDevicePoll.SlowDown, client.pollDeviceToken("dev-code-1"))
    }

    // ---- cancelled authorization ------------------------------------------

    @Test
    fun cancellingAnActivationClearsThePendingCode() {
        val store = WeTrakrAuthStore(FakeWeTrakrAuthPersistence())
        assertTrue(store.beginAuthorization(pendingAuthorization(), store.scope()))
        assertNotNull(store.pendingAuthorization())

        assertTrue(store.cancelAuthorization(store.scope()))
        assertNull(store.pendingAuthorization(), "a cancelled activation must not keep offering the old code")
        assertFalse(store.state.value.awaitingApproval)
    }

    @Test
    fun activationStateDoesNotExposeTheDeviceCode() {
        val store = WeTrakrAuthStore(FakeWeTrakrAuthPersistence())
        store.beginAuthorization(pendingAuthorization(), store.scope())

        // The device code is bearer-equivalent; the user code is meant to be shown.
        val rendered = store.state.value.toString() + store.pendingAuthorization().toString()
        assertFalse(
            rendered.contains("secret-device-code"),
            "the device code must never reach UI state or logs",
        )
        assertEquals("ABCD-1234", store.pendingAuthorization()?.userCode)
    }

    @Test
    fun anApprovedActivationStoresTokensForThatProfileOnly() {
        val persistence = FakeWeTrakrAuthPersistence()
        val store = WeTrakrAuthStore(persistence)
        assertTrue(store.beginAuthorization(pendingAuthorization(), store.scope()))

        assertTrue(
            store.authorize(
                WeTrakrTokens("wt-access", "wt-refresh", expiresAtEpochMs = null, username = "someone"),
                store.scope(),
            ),
        )
        assertEquals("wt-access", store.accessToken())

        store.selectProfile(2)
        assertNull(store.accessToken(), "a second profile must start unauthenticated")

        store.selectProfile(1)
        assertEquals("wt-access", store.accessToken(), "the first profile keeps its own token")
    }

    /**
     * The store treats a pending code as live only while `expiresAtEpochMs` is in the
     * future, measured against the real clock, so a fixed constant would already be
     * expired and every "is it still pending" assertion would read null.
     */
    private fun pendingAuthorization() = WeTrakrDeviceAuthorization(
        deviceCode = "secret-device-code",
        userCode = "ABCD-1234",
        verificationUrl = "https://wetrakr.com/activate",
        expiresAtEpochMs = kotlin.time.Clock.System.now().toEpochMilliseconds() + 600_000L,
    )
}

// ---- helpers ---------------------------------------------------------------

private fun weTrakrClient(
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
): WeTrakrApiClient = WeTrakrApiClient(
    WeTrakrAuthStore(FakeWeTrakrAuthPersistence()),
    io.ktor.client.HttpClient(MockEngine(handler)),
)

private fun MockRequestHandleScope.json(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
): HttpResponseData = respond(body, status, headersOf("Content-Type", "application/json"))

/** The device-authorization parameters travel in a JSON request body. */
private fun HttpRequestData.bodyText(): String = (body as? TextContent)?.text.orEmpty()
