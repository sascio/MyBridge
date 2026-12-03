package com.nuvio.app.core.credentials

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IntegrationCredentialsTest {

    @Test
    fun userEnteredValueWinsOverTheBuildValue() {
        val resolved = CredentialResolutionPolicy.resolve(
            key = CredentialKey.TRAKT_CLIENT_ID,
            buildValue = "build-id",
            userValue = "device-id",
        )
        assertEquals("device-id", resolved.value)
        assertEquals(CredentialSource.USER_CONFIGURED, resolved.source)
    }

    @Test
    fun buildValueAppliesWhenTheDeviceHasNothing() {
        val resolved = CredentialResolutionPolicy.resolve(
            key = CredentialKey.TRAKT_CLIENT_ID,
            buildValue = "build-id",
            userValue = "   ",
        )
        assertEquals("build-id", resolved.value)
        assertEquals(CredentialSource.BUILD_CONFIGURED, resolved.source)
    }

    @Test
    fun nothingConfiguredIsReportedAsMissingNotEmpty() {
        val resolved = CredentialResolutionPolicy.resolve(
            key = CredentialKey.MDBLIST_CLIENT_ID,
            buildValue = null,
            userValue = null,
        )
        assertEquals(CredentialSource.MISSING, resolved.source)
        assertFalse(resolved.isPresent)
    }

    @Test
    fun everyCredentialBelongsToExactlyOneManagedIntegration() {
        CredentialKey.entries.forEach { key ->
            assertNotNull(IntegrationId.entries.firstOrNull { it == key.integration })
            assertTrue(key.sourceHint.isNotBlank(), "${key.storageId} needs a source hint")
        }
        // Five integrations, each with at least one credential.
        IntegrationId.entries.forEach { integration ->
            assertTrue(
                CredentialKey.forIntegration(integration).isNotEmpty(),
                "${integration.displayName} has no credential keys",
            )
        }
    }

    @Test
    fun traktSecretAndAniListSecretAreNeverRequired() {
        assertFalse(CredentialKey.TRAKT_CLIENT_SECRET.isRequiredForConnect)
        assertFalse(CredentialKey.ANILIST_CLIENT_SECRET.isRequiredForConnect)
        // A public client id is not a secret and must not be masked.
        assertFalse(CredentialKey.TRAKT_CLIENT_ID.isSecret)
        assertFalse(CredentialKey.ANILIST_CLIENT_ID.isSecret)
        // Real secrets are masked.
        assertTrue(CredentialKey.MDBLIST_API_KEY.isSecret)
        assertTrue(CredentialKey.TRAKT_CLIENT_SECRET.isSecret)
    }

    @Test
    fun storageIdsAreStableAndUnique() {
        val ids = CredentialKey.entries.map { it.storageId }
        assertEquals(ids.size, ids.toSet().size, "storage ids must be unique")
        // These values are already shipped; renaming one would orphan a saved value.
        assertEquals("trakt_client_id", CredentialKey.TRAKT_CLIENT_ID.storageId)
        assertEquals("simkl_client_id", CredentialKey.SIMKL_CLIENT_ID.storageId)
        assertEquals("mdblist_client_id", CredentialKey.MDBLIST_CLIENT_ID.storageId)
        assertEquals("anilist_client_id", CredentialKey.ANILIST_CLIENT_ID.storageId)
        assertEquals("wetrakr_client_id", CredentialKey.WETRAKR_CLIENT_ID.storageId)
    }

    @Test
    fun fromStorageIdRoundTrips() {
        CredentialKey.entries.forEach { key ->
            assertEquals(key, CredentialKey.fromStorageId(key.storageId))
        }
        assertEquals(null, CredentialKey.fromStorageId("not_a_credential"))
    }

    @Test
    fun traktIsPkceOnlyWithoutASecret() {
        val status = statusFor(
            IntegrationId.TRAKT,
            mapOf(
                CredentialKey.TRAKT_CLIENT_ID to CredentialResolution(
                    CredentialKey.TRAKT_CLIENT_ID, "id", CredentialSource.BUILD_CONFIGURED,
                ),
                CredentialKey.TRAKT_CLIENT_SECRET to CredentialResolution(
                    CredentialKey.TRAKT_CLIENT_SECRET, "", CredentialSource.MISSING,
                ),
            ),
        )
        assertTrue(status.credentialsConfigured, "a client id alone must configure Trakt")
        assertEquals(IntegrationState.CREDENTIALS_ONLY, status.state)
        assertTrue(status.credentialsFromBuild)
    }

    @Test
    fun presentKeyWithoutAnAccountIsNotConnected() {
        val status = statusFor(
            IntegrationId.MDBLIST,
            mapOf(
                CredentialKey.MDBLIST_CLIENT_ID to CredentialResolution(
                    CredentialKey.MDBLIST_CLIENT_ID, "id", CredentialSource.USER_CONFIGURED,
                ),
            ),
            connected = false,
        )
        assertEquals(IntegrationState.CREDENTIALS_ONLY, status.state)
        assertFalse(status.accountConnected)
    }

    @Test
    fun accountWithMissingCredentialsIsNotConnected() {
        val status = statusFor(
            IntegrationId.SIMKL,
            mapOf(
                CredentialKey.SIMKL_CLIENT_ID to CredentialResolution(
                    CredentialKey.SIMKL_CLIENT_ID, "", CredentialSource.MISSING,
                ),
            ),
            connected = true,
        )
        assertEquals(IntegrationState.MISSING_CREDENTIALS, status.state)
    }

    @Test
    fun connectedWithNoCredentialProblemIsConnected() {
        val status = statusFor(
            IntegrationId.ANILIST,
            mapOf(
                CredentialKey.ANILIST_CLIENT_ID to CredentialResolution(
                    CredentialKey.ANILIST_CLIENT_ID, "53329", CredentialSource.USER_CONFIGURED,
                ),
            ),
            connected = true,
            label = "saif",
        )
        assertEquals(IntegrationState.CONNECTED, status.state)
        assertEquals("saif", status.accountLabel)
    }

    @Test
    fun rejectedTokenIsAccountExpiredNotConnected() {
        val status = statusFor(
            IntegrationId.TRAKT,
            mapOf(
                CredentialKey.TRAKT_CLIENT_ID to CredentialResolution(
                    CredentialKey.TRAKT_CLIENT_ID, "id", CredentialSource.USER_CONFIGURED,
                ),
            ),
            connected = true,
            expired = true,
        )
        assertEquals(IntegrationState.ACCOUNT_EXPIRED, status.state)
    }

    @Test
    fun failedTestAfterConnectingSurfacesAsTestFailed() {
        val status = statusFor(
            IntegrationId.WETRAKR,
            mapOf(
                CredentialKey.WETRAKR_CLIENT_ID to CredentialResolution(
                    CredentialKey.WETRAKR_CLIENT_ID, "id", CredentialSource.USER_CONFIGURED,
                ),
            ),
            connected = true,
            test = CredentialTestResult(success = false, message = "HTTP 403"),
        )
        assertEquals(IntegrationState.TEST_FAILED, status.state)
    }

    @Test
    fun optionalCredentialsDoNotBlockTheConfiguredState() {
        val status = statusFor(
            IntegrationId.TRAKT,
            mapOf(
                CredentialKey.TRAKT_CLIENT_ID to CredentialResolution(
                    CredentialKey.TRAKT_CLIENT_ID, "id", CredentialSource.USER_CONFIGURED,
                ),
                CredentialKey.TRAKT_CLIENT_SECRET to CredentialResolution(
                    CredentialKey.TRAKT_CLIENT_SECRET, "", CredentialSource.MISSING,
                ),
                CredentialKey.TRAKT_REDIRECT_URI to CredentialResolution(
                    CredentialKey.TRAKT_REDIRECT_URI, "http://localhost", CredentialSource.USER_CONFIGURED,
                ),
            ),
        )
        assertTrue(status.credentialsConfigured)
        // One entry per credential Trakt accepts: client id, the optional legacy
        // secret, and the redirect URI.
        assertEquals(3, status.credentials.size)
        assertEquals(
            listOf("trakt_client_id", "trakt_client_secret", "trakt_redirect_uri"),
            status.credentials.map { it.key.storageId },
        )
    }

    private fun statusFor(
        integration: IntegrationId,
        resolutions: Map<CredentialKey, CredentialResolution>,
        connected: Boolean = false,
        expired: Boolean = false,
        label: String? = null,
        test: CredentialTestResult? = null,
    ): IntegrationStatus = IntegrationStatus(
        integration = integration,
        credentials = CredentialKey.forIntegration(integration).map { key ->
            resolutions[key] ?: CredentialResolution(key, "", CredentialSource.MISSING)
        },
        hasUserAccount = integration.hasUserAccount,
        accountConnected = connected,
        accountLabel = label,
        accountExpired = expired,
        test = test,
    )
}
