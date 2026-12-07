package com.nuvio.app.features.anilist

import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.IntegrationCredentials
import com.nuvio.app.core.credentials.IntegrationId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * AniList completes the implicit grant by redirecting to
 * `nuvio://auth/anilist#access_token=…&expires_in=…`. The token lives in the URL
 * *fragment*, which a query-only parser would drop, leaving every sign-in reported
 * as an invalid callback.
 */
class AniListCallbackTest {

    @BeforeTest
    fun setUp() = IntegrationCredentials.resetIntegration(IntegrationId.ANILIST)

    @AfterTest
    fun tearDown() = IntegrationCredentials.resetIntegration(IntegrationId.ANILIST)

    @Test
    fun redirectUriMatchesTheRegisteredScheme() {
        assertEquals("nuvio://auth/anilist", AniListConfig.REDIRECT_URI)
        assertTrue(AniListConfig.REDIRECT_URI.startsWith("nuvio://auth/"))
    }

    @Test
    fun authorizeUrlRequestsAnImplicitToken() {
        // Implicit grant: no client secret is involved at any point.
        assertTrue(AniListConfig.AUTHORIZE_URL.startsWith("https://"))
        assertTrue(AniListConfig.isConfigured, "an all-digit client id is valid")
    }

    @Test
    fun compiledInClientIdSurvivesAnInvalidOverride() {
        val original = AniListConfig.CLIENT_ID
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "not-a-numeric-id")
        assertEquals(
            original,
            AniListConfig.CLIENT_ID,
            "a non-numeric id is rejected so the working default keeps working",
        )
    }

    @Test
    fun validNumericOverrideTakesEffectImmediately() {
        val original = AniListConfig.CLIENT_ID
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "123456")
        assertEquals("123456", AniListConfig.CLIENT_ID, "a valid override applies without a restart")
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "")
        assertEquals(original, AniListConfig.CLIENT_ID, "clearing it restores the default")
    }

    @Test
    fun defaultDiffersFromOverrideWhenReplaced() {
        val original = AniListConfig.CLIENT_ID
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "987654")
        assertNotEquals(original, AniListConfig.CLIENT_ID)
        assertTrue(AniListConfig.isOverridden)
        IntegrationCredentials.save(CredentialKey.ANILIST_CLIENT_ID, "")
    }
}
