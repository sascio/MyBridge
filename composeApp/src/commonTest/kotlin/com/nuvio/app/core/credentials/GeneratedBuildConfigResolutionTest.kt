package com.nuvio.app.core.credentials

import com.nuvio.app.core.build.IntegrationCredentialBuildConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The generated build map must be readable by the resolver, key for key.
 *
 * This is the regression test for the 0.1.22 device report. `generateRuntimeConfigs`
 * emitted the UPPER_SNAKE build names (`TRAKT_CLIENT_ID`) while
 * `IntegrationCredentials.registerBuildConfig()` reads `values[key.storageId]`
 * (`trakt_client_id`). Every lookup missed, so a build with all the ids compiled in
 * still told the user Trakt, Simkl and MDBList were unconfigured.
 *
 * The previous guard for this contract computed a lowercased copy of the keys
 * *inside the test* and asserted against that, so it passed on a build whose map
 * nothing could read. There is no lowercasing here: the map is used exactly as the
 * generator emits it, through the same entry point the app calls at startup.
 */
class GeneratedBuildConfigResolutionTest {

    /** Maps every runtime credential key to the id it is stored under. */
    private val keysByStorageId: Map<String, CredentialKey> =
        CredentialKey.entries.associateBy { it.storageId }

    @Test
    fun everyGeneratedKeyIsAResolverKey() {
        val unknown = IntegrationCredentialBuildConfig.values.keys
            .filterNot { it in keysByStorageId }
        assertTrue(
            unknown.isEmpty(),
            "generateRuntimeConfigs emitted keys no credential can look up: $unknown. " +
                "Keys must be CredentialKey.storageId values, because " +
                "IntegrationCredentials.registerBuildConfig() reads values[key.storageId] " +
                "and nothing else.",
        )
    }

    @Test
    fun theResolverFindsEveryNonBlankGeneratedValue() {
        // Copy the map in exactly as MainActivity does at startup.
        IntegrationCredentials.registerBuildConfig()

        val configured = IntegrationCredentialBuildConfig.values
            .filterValues { it.isNotBlank() }
        // A stock developer build injects nothing; nothing to prove there.
        if (configured.isEmpty()) return

        // Only real credentials: the callback URI is a public default, not a
        // credential, and is deliberately retried with a fallback.
        val credentialKeys = configured.keys
            .mapNotNull { keysByStorageId[it] }
            .filterNot { it == CredentialKey.TRAKT_REDIRECT_URI }

        assertTrue(
            credentialKeys.isNotEmpty(),
            "the generated map has values but none maps to a CredentialKey: " +
                configured.keys.toString(),
        )

        for (key in credentialKeys) {
            val resolution = IntegrationCredentials.resolve(key)
            assertTrue(
                resolution.isPresent,
                "${key.storageId} was compiled into this build under the key " +
                    "\"$key.storageId\" but resolves as MISSING. The generated map and " +
                    "the resolver disagree on the key shape.",
            )
            assertEquals(
                CredentialSource.BUILD_CONFIGURED,
                resolution.source,
                "${key.storageId} must resolve from the build, not from device storage",
            )
        }
    }

    @Test
    fun aValueRegisteredByStorageIdIsVisibleToTheResolver() {
        // Independent of what CI injects: register a synthetic value under the
        // storage id and read it back through the public API. This fails if the
        // resolver ever starts keying on something other than storageId.
        val synthetic = "synthetic-storage-id-value"
        IntegrationCredentials.registerBuildValue(CredentialKey.SIMKL_CLIENT_ID, synthetic)

        assertEquals(synthetic, IntegrationCredentials.value(CredentialKey.SIMKL_CLIENT_ID))
        assertEquals(
            CredentialSource.BUILD_CONFIGURED,
            IntegrationCredentials.source(CredentialKey.SIMKL_CLIENT_ID),
        )

        // Restore whatever the build had so other tests are unaffected.
        IntegrationCredentials.registerBuildConfig()
    }
}
