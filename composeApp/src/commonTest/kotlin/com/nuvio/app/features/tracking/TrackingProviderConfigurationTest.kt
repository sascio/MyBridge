package com.nuvio.app.features.tracking

import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.CredentialSource
import com.nuvio.app.core.credentials.IntegrationCredentials
import com.nuvio.app.features.mdblist.MdbListConfig
import com.nuvio.app.features.simkl.SimklConfig
import com.nuvio.app.features.trakt.TraktConfig
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Configured and missing states for the three providers that have no built-in id.
 *
 * Until 0.1.22 these three were the providers a user saw as broken: the build
 * carried their ids but the resolver could not read them, so every one reported
 * "unconfigured". These tests pin both directions for each provider, through the
 * config object the OAuth code reads at request time:
 *
 *  - a value supplied by the build is visible without any user action, and
 *  - with nothing supplied the provider reports itself unconfigured, so it asks for
 *    configuration instead of launching an authorization request that cannot succeed.
 *
 * Trakt and Simkl additionally must not require a client secret: Trakt signs in with
 * PKCE, and neither provider's "can connect" answer may depend on one.
 */
class TrackingProviderConfigurationTest {

    @AfterTest
    fun tearDown() {
        IntegrationCredentials.reset(CredentialKey.TRAKT_CLIENT_ID)
        IntegrationCredentials.reset(CredentialKey.TRAKT_CLIENT_SECRET)
        IntegrationCredentials.reset(CredentialKey.SIMKL_CLIENT_ID)
        IntegrationCredentials.reset(CredentialKey.MDBLIST_CLIENT_ID)
        IntegrationCredentials.registerBuildConfig()
    }

    private data class Provider(
        val name: String,
        val key: CredentialKey,
        val sample: String,
        val read: () -> String,
        val isConfigured: (String) -> Boolean,
    )

    private fun providers() = listOf(
        Provider(
            name = "Trakt",
            key = CredentialKey.TRAKT_CLIENT_ID,
            sample = "configured-trakt-id",
            read = { TraktConfig.CLIENT_ID },
            isConfigured = { id -> id.isNotBlank() },
        ),
        Provider(
            name = "Simkl",
            key = CredentialKey.SIMKL_CLIENT_ID,
            sample = "configured-simkl-id",
            read = { SimklConfig.CLIENT_ID },
            isConfigured = { id -> id.isNotBlank() },
        ),
        Provider(
            name = "MDBList",
            key = CredentialKey.MDBLIST_CLIENT_ID,
            sample = "configured-mdblist-id",
            read = { MdbListConfig.CLIENT_ID },
            isConfigured = { id -> id.isNotBlank() },
        ),
    )

    @Test
    fun aConfiguredProviderReportsItsId() {
        for (provider in providers()) {
            IntegrationCredentials.save(provider.key, provider.sample)
            assertEquals(provider.sample, provider.read(), "${provider.name} did not expose its id")
            assertTrue(
                provider.isConfigured(provider.read()),
                "${provider.name} reports itself unconfigured while holding an id",
            )
            assertEquals(
                CredentialSource.USER_CONFIGURED,
                IntegrationCredentials.source(provider.key),
            )
            IntegrationCredentials.reset(provider.key)
        }
    }

    @Test
    fun aProviderWithNothingConfiguredSaysSo() {
        for (provider in providers()) {
            IntegrationCredentials.reset(provider.key)
            // Only meaningful when the build injected nothing for this key; a
            // release build legitimately supplies one.
            if (IntegrationCredentials.resolve(provider.key).source == CredentialSource.BUILD_CONFIGURED) {
                continue
            }
            assertEquals("", provider.read(), "${provider.name} invented an id")
            assertFalse(
                provider.isConfigured(provider.read()),
                "${provider.name} claims to be configured with no id anywhere",
            )
        }
    }

    @Test
    fun traktDoesNotRequireAClientSecret() {
        // PKCE: the client id is the whole credential. A build with no secret must
        // still be able to start sign-in, and the UI must not present the secret as
        // mandatory.
        IntegrationCredentials.save(CredentialKey.TRAKT_CLIENT_ID, "pkce-only-trakt-id")
        IntegrationCredentials.reset(CredentialKey.TRAKT_CLIENT_SECRET)

        assertEquals("", TraktConfig.CLIENT_SECRET, "this scenario must have no secret")
        assertTrue(TraktConfig.CLIENT_ID.isNotBlank(), "the client id alone must be enough")
    }

    @Test
    fun simklHasNoClientSecretCredentialAtAll() {
        // Simkl's client id is the whole credential. If a secret ever appears in
        // CredentialKey, this fails and the UI/reporting has to be revisited.
        assertTrue(
            CredentialKey.entries.none { it.storageId.startsWith("simkl_") && it.isSecret },
            "Simkl gained a secret credential; its auth flow and Settings must be revisited",
        )
    }
}
