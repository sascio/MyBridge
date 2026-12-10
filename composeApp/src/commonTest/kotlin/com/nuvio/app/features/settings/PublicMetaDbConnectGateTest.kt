package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Connect control and the "unavailable in this build" message are two halves
 * of one condition. Both live in [TrackingProviderCard], and both were once wrong
 * for PublicMetaDB because its card derived the flag from "already connected" —
 * so a profile with no key got a disabled button *and* an error telling it the
 * provider was unavailable, making the API-key dialog unreachable.
 *
 * This test exercises the decision itself rather than the rendered card, which
 * cannot be observed from a unit test.
 *
 * It deliberately does **not** read source files. An earlier version scraped
 * `PublicMetaDbProviderCard.kt` with `java.io.File` to assert on its text; that
 * compiles for the JVM but not for Kotlin/Native, so it broke the iOS simulator
 * test job at link time, and it was a weak check regardless — it would pass on a
 * card that never called the function it claimed to verify.
 */
class PublicMetaDbConnectGateTest {

    @Test
    fun aFreshProfileCanStillPressConnect() {
        // A fresh install has no key: credentialsConfigured is what PublicMetaDB
        // passes (true, unconditionally) and nothing is loading yet.
        assertTrue(
            trackingConnectEnabled(credentialsConfigured = publicMetaDbCredentialsConfigured(), isLoading = false),
            "with no key entered, Connect must be tappable or the dialog can never open",
        )
    }

    @Test
    fun connectIsDisabledOnlyWhileBusy() {
        assertFalse(
            trackingConnectEnabled(credentialsConfigured = true, isLoading = true),
            "a verification in flight must not allow a second one",
        )
    }

    @Test
    fun aCardWithoutBuildCredentialsExplainsItselfAndStaysDisabled() {
        // This is the state PublicMetaDB must never be in: it has no build-time
        // credential, so the flag is constant true and this branch is unreachable.
        assertTrue(trackingShouldExplainMissingCredentials(credentialsConfigured = false))
        assertFalse(trackingConnectEnabled(credentialsConfigured = false, isLoading = false))
    }

    @Test
    fun aConfiguredCardDoesNotClaimToBeUnavailable() {
        assertFalse(
            trackingShouldExplainMissingCredentials(credentialsConfigured = true),
            "showing 'unavailable in this build' while Connect works would be a lie",
        )
    }

    @Test
    fun publicMetaDbNeverReportsItselfAsUnconfigured() {
        val configured = publicMetaDbCredentialsConfigured()

        assertTrue(
            configured,
            "PublicMetaDB takes a user-entered key, so it is never 'missing a build credential'",
        )

        // The regression, stated end to end: with the flag true, the card is both
        // usable and silent about being unavailable.
        assertTrue(trackingConnectEnabled(configured, isLoading = false))
        assertFalse(trackingShouldExplainMissingCredentials(configured))
    }
}
