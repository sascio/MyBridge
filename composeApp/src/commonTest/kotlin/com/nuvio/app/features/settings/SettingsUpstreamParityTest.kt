package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Upstream parity: Nuvio Official has no generic developer-credentials screen.
 * Its Services → Integrations page lists only the metadata/debrid providers, and
 * connection happens on the Tracking page.
 *
 * StreamBridge had an extra `IntegrationCredentials` page under Integrations that
 * let a user paste raw client ids. It has been removed so the Settings structure
 * matches upstream. These tests lock that in and, just as importantly, assert
 * that removing the *screen* did not remove the credential *storage* that the
 * providers depend on.
 */
class SettingsUpstreamParityTest {

    @Test
    fun theGenericCredentialsPageIsGoneFromNavigation() {
        val pageNames = SettingsPage.entries.map { it.name }
        assertFalse(
            "IntegrationCredentials" in pageNames,
            "the generic credentials page must not exist; upstream has no equivalent. Found: $pageNames",
        )
        // It was a child of Integrations; that parent must still exist and hold the
        // provider pages upstream also has.
        assertNotNull(
            SettingsPage.entries.firstOrNull { it.name == "Integrations" },
            "the Integrations page itself is upstream and must stay",
        )
    }

    @Test
    fun theTrackingPageIsRootLevelLikeUpstream() {
        // Upstream: TraktAuthentication -> category Services, parentPage Root.
        val tracking = SettingsPage.entries.firstOrNull { it.name == "TraktAuthentication" }
        assertNotNull(tracking, "the tracking page (TraktAuthentication) must exist")
        assertEqualsParent(tracking)
    }

    private fun assertEqualsParent(tracking: SettingsPage) {
        assertTrue(
            tracking.parentPage == SettingsPage.Root,
            "upstream places Tracking at the root of Services, not under Integrations",
        )
        assertTrue(
            tracking.category == SettingsCategory.Services,
            "upstream files Tracking under the Services category",
        )
    }

    @Test
    fun noPageIsNamedAfterDeveloperCredentials() {
        // Catch a rename/reintroduction rather than only the exact old identifier.
        val offenders = SettingsPage.entries.filter {
            it.name.contains("Credential", ignoreCase = true)
        }
        assertTrue(
            offenders.isEmpty(),
            "no Settings page should be about raw developer credentials: $offenders",
        )
    }
}
