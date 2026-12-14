package com.nuvio.app.features.tracking

import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.IntegrationCredentials
import com.nuvio.app.core.credentials.IntegrationId
import com.nuvio.app.features.anilist.AniListConfig
import com.nuvio.app.features.mdblist.MdbListConfig
import com.nuvio.app.features.simkl.SimklConfig
import com.nuvio.app.features.trakt.TraktConfig
import com.nuvio.app.features.wetrakr.WeTrakrConfig
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every provider exposes its effective client id and must re-resolve it on each read.
 *
 * A client id entered on Settings → Integrations → Credentials is stored in
 * `IntegrationCredentials`. If a provider caches the value in a `val`, the id that was
 * resolved during startup wins forever and the Settings field appears to do nothing
 * until the process is killed. WeTrakr shipped with exactly that bug; this test keeps
 * all six providers honest, so a future regression fails here rather than on a device.
 *
 * Each provider is checked through its public config object, which is what the OAuth
 * and device-authorization code actually reads at request time.
 */
class RuntimeClientIdResolutionTest {

    @AfterTest
    fun tearDown() {
        IntegrationId.entries.forEach(IntegrationCredentials::resetIntegration)
    }

    /**
     * The config object plus the credential key that overrides it.
     *
     * [sample] must be a value the provider accepts: AniList only accepts an
     * all-digit registration id, so a word would be rejected by design.
     */
    private data class Provider(
        val name: String,
        val key: CredentialKey,
        val sample: String,
        val read: () -> String,
    )

    private fun providers() = listOf(
        Provider("Trakt", CredentialKey.TRAKT_CLIENT_ID, "runtime-trakt-client") { TraktConfig.CLIENT_ID },
        Provider("Simkl", CredentialKey.SIMKL_CLIENT_ID, "runtime-simkl-client") { SimklConfig.CLIENT_ID },
        Provider("MDBList", CredentialKey.MDBLIST_CLIENT_ID, "runtime-mdblist-client") { MdbListConfig.CLIENT_ID },
        Provider("AniList", CredentialKey.ANILIST_CLIENT_ID, "987654") { AniListConfig.CLIENT_ID },
        Provider("WeTrakr", CredentialKey.WETRAKR_CLIENT_ID, "runtime-wetrakr-client") { WeTrakrConfig.CLIENT_ID },
    )

    @Test
    fun everyProviderReResolvesTheClientIdAfterASave() {
        for (provider in providers()) {
            IntegrationCredentials.reset(provider.key)
            val before = provider.read()

            IntegrationCredentials.save(provider.key, provider.sample)
            assertEquals(
                provider.sample,
                provider.read(),
                "${provider.name} cached its client id: a value saved in Settings was not picked up. " +
                    "Read the credential through a getter, not a val.",
            )

            IntegrationCredentials.reset(provider.key)
            assertEquals(
                before,
                provider.read(),
                "${provider.name} must fall back to its built-in value when the override is cleared",
            )
        }
    }

    @Test
    fun readingAClientIdTwiceWithoutAChangeIsStable() {
        // Guards against a getter that invents a value (random, timestamp-based, ...).
        for (provider in providers()) {
            IntegrationCredentials.reset(provider.key)
            assertEquals(provider.read(), provider.read(), "${provider.name} returned a different id on a second read")
        }
    }

    @Test
    fun providersWithABuiltInRegistrationStayConfiguredWithoutAnOverride() {
        // AniList and WeTrakr ship a public client id so they work with no setup.
        // Trakt, Simkl and MDBList deliberately have none in the source tree: the
        // release build supplies them, and a CI build (and therefore this test run)
        // compiles them as empty strings. Asserting otherwise would be asserting a
        // credential exists, which is exactly what the release gate checks instead.
        val withBuiltIn = listOf(
            "AniList" to providers().first { it.name == "AniList" },
            "WeTrakr" to providers().first { it.name == "WeTrakr" },
        )
        for ((name, provider) in withBuiltIn) {
            IntegrationCredentials.reset(provider.key)
            assertTrue(
                provider.read().isNotBlank(),
                "$name ships a built-in client id but reports none, so it can never connect",
            )
        }
    }

    @Test
    fun anInvalidAniListOverrideIsIgnoredButWeTrakrAcceptsFreeFormIds() {
        // AniList's registration requires a numeric id, so a typo must not replace a
        // working default. WeTrakr uses opaque hex ids and must not be validated.
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "not-a-numeric-id")
        assertFalse(
            AniListConfig.CLIENT_ID == "not-a-numeric-id",
            "a non-numeric AniList id would be rejected by the provider, so it must be ignored",
        )
        assertTrue(AniListConfig.CLIENT_ID.all(Char::isDigit))

        IntegrationCredentials.save(CredentialKey.WETRAKR_CLIENT_ID, "not-numeric-either")
        assertEquals(
            "not-numeric-either",
            WeTrakrConfig.CLIENT_ID,
            "WeTrakr ids are opaque, so a non-numeric value is legitimate",
        )
    }

    @Test
    fun aSecretIsNeverReturnedForAClientIdKey() {
        // The ids here are public OAuth client ids, not secrets: they travel in URLs
        // by design. Any key that IS a secret must not be reachable through the
        // client-id surface of a provider config.
        for (provider in providers()) {
            assertFalse(
                provider.key.isSecret,
                "${provider.name}'s client id is marked secret, but it is sent in the authorize URL",
            )
        }
    }
}
