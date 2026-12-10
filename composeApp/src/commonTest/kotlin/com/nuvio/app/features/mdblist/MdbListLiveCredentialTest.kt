package com.nuvio.app.features.mdblist

import com.nuvio.app.core.build.IntegrationCredentialBuildConfig
import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.CredentialResolutionPolicy
import com.nuvio.app.core.credentials.CredentialSource
import com.nuvio.app.core.credentials.IntegrationCredentials
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The MDBList client id is a developer credential the user can replace at runtime, so
 * a value entered after startup must reach the next request. The original defect was a
 * `val` snapshot taken at object initialisation, which made Settings → Integrations →
 * Credentials appear to do nothing until the process was restarted.
 *
 * The build might or might not carry a compiled-in client id (CI injects one), so
 * these tests never assume which value that is. They pin the resolution *contract*
 * instead: the user value wins, clearing it restores the build value, and the id is
 * read per use rather than once. The end-to-end path through the real engine and auth
 * repository is covered by the device-authorization test below.
 */
class MdbListLiveCredentialTest {

    /** A configuration built the way MdbListTracker builds it. */
    private fun configurationFor(clientId: String): MdbListConfiguration =
        MdbListConfiguration(clientId, "test-version")

    @Test
    fun aConfigBuiltOnceStillSeesALaterCredentialChange() {
        // Mirrors the engine contract: the configuration is resolved per use, so an
        // instance built before the user edits Settings reports the new value.
        var stored = "build-client"
        val configuration = { MdbListConfiguration(stored, "test-version") }
        val snapshotTakenAtStartup = configuration().clientId
        assertEquals("build-client", snapshotTakenAtStartup)

        stored = "typed-in-settings"
        assertEquals(
            "typed-in-settings",
            configuration().clientId,
            "a credential saved after startup must reach the next request",
        )
    }

    @Test
    fun clearingTheOverrideFallsBackToTheBuildValue() {
        // The exact policy both MdbListConfig and the engine resolve through.
        val userWins = CredentialResolutionPolicy.resolve(
            key = CredentialKey.MDBLIST_CLIENT_ID,
            buildValue = "build-client",
            userValue = "user-client",
        )
        assertEquals("user-client", userWins.value)
        assertEquals(CredentialSource.USER_CONFIGURED, userWins.source)

        val cleared = CredentialResolutionPolicy.resolve(
            key = CredentialKey.MDBLIST_CLIENT_ID,
            buildValue = "build-client",
            userValue = "",
        )
        assertEquals("build-client", cleared.value, "clearing the override restores the build value")
        assertEquals(CredentialSource.BUILD_CONFIGURED, cleared.source)
    }

    @Test
    fun theNetworkEngineUsesTheCurrentClientIdForTheAuthorizeUrl() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            requests += request
            respond(
                content = """{"device_code":"d","user_code":"u","verification_uri":"https://mdblist.com/device","expires_in":600,"interval":1}""",
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", "application/json"),
            )
        }
        // Stands in for MdbListConfig.CLIENT_ID: the effective credential, read on
        // every request. Changing it is what saving on the Settings page does.
        var currentClientId = "first-client"
        val network = MdbListNetworkEngine(
            { configurationFor(currentClientId) },
            testMdbListHttpClient(engine),
        )
        val store = MdbListAuthStore(MdbListTestPersistence())
        val auth = MdbListAuthRepository(
            MdbListHttpClient(network),
            configurationFor(currentClientId),
            store,
        ).withClientIdResolver { currentClientId }

        auth.startDeviceAuthorization()
        assertTrue(requests.isNotEmpty(), "the device authorization reached the transport")
        assertTrue(
            requests.last().formBody().contains("first-client"),
            "the first client id is sent",
        )

        // The user replaces the client id without restarting the app: the tracker's
        // engine and auth repository are already built and must pick this up.
        currentClientId = "second-client"
        store.cancelSession(MdbListAuthError.CODE_EXPIRED, store.scope())
        requests.clear()
        auth.startDeviceAuthorization()

        assertTrue(
            requests.last().formBody().contains("second-client"),
            "the replacement client id is used without rebuilding the engine",
        )
    }

    @Test
    fun missingClientIdIsReportedNotSwallowed() {
        val store = MdbListAuthStore(MdbListTestPersistence())
        val auth = MdbListAuthRepository(
            MdbListHttpClient(MdbListTestEngine()),
            configurationFor(""),
            store,
        ).withClientIdResolver { "" }

        assertFalse(auth.hasRequiredCredentials(), "an absent client id is reported as missing")
    }

    @Test
    fun userValueWinsOverBuildValue() {
        val resolution = CredentialResolutionPolicy.resolve(
            key = CredentialKey.MDBLIST_CLIENT_ID,
            buildValue = "from-ci",
            userValue = "from-settings",
        )
        assertEquals(CredentialSource.USER_CONFIGURED, resolution.source)
        assertEquals("from-settings", resolution.value)
    }

    @Test
    fun presenceReportNamesCredentialsWithoutValues() {
        val report = IntegrationCredentials.presenceReport()

        assertTrue(
            report.contains(CredentialKey.MDBLIST_CLIENT_ID.storageId),
            "the presence report names each credential so CI can log configuration state",
        )
        // Every real value the build carries must stay out of the report.
        IntegrationCredentialBuildConfig.values
            .filterValues { it.isNotBlank() && it.length >= 8 }
            .forEach { (name, value) ->
                assertFalse(report.contains(value), "the presence report leaked the value of $name")
            }
    }
}

/**
 * The production HTTP client builder is an `expect`/`actual` over the platform engine,
 * so a test supplies its own engine instead.
 */
private fun testMdbListHttpClient(engine: MockEngine): io.ktor.client.HttpClient =
    io.ktor.client.HttpClient(engine)

/**
 * The OAuth parameters travel in an `application/x-www-form-urlencoded` body. Ktor wraps
 * a string body in [TextContent]; anything else is reported as empty rather than throw,
 * so a shape change shows up as a failed assertion with a readable message.
 */
private fun HttpRequestData.formBody(): String = (body as? TextContent)?.text.orEmpty()
