package com.nuvio.app.features.publicmetadb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FakePublicMetaDbPersistence : PublicMetaDbAuthPersistence {
    val profiles = mutableMapOf<Int, String>()
    override fun read(profileId: Int): String? = profiles[profileId]
    override fun write(profileId: Int, value: String?) {
        if (value == null) profiles.remove(profileId) else profiles[profileId] = value
    }
    override fun clear() = profiles.clear()
}

/**
 * PublicMetaDB is the one integration with no build-time credential: the Bearer
 * token the user pastes *is* the credential, and it is stored per profile. These
 * tests pin that contract, because a card that reports the wrong state is how a
 * user ends up believing an integration is configured when it is not.
 */
class PublicMetaDbTokenTest {

    @Test
    fun aFreshProfileHoldsNoToken() {
        val store = PublicMetaDbAuthStore(FakePublicMetaDbPersistence())
        assertNull(store.apiKey(), "no token has been entered")
        assertFalse(store.state.value.isAuthenticated, "and the card must not claim a connection")
    }

    @Test
    fun connectingStoresTheTokenForThatProfileOnly() {
        val persistence = FakePublicMetaDbPersistence()
        val store = PublicMetaDbAuthStore(persistence)
        assertTrue(store.authorize("token-profile-one", 1_000L, store.scope()))
        assertEquals("token-profile-one", store.apiKey())

        // A second profile must start clean; tokens never leak across profiles.
        store.selectProfile(2)
        assertNull(store.apiKey(), "profile 2 has no token")
        assertFalse(store.state.value.isAuthenticated)
        assertNotEquals(1, store.scope().profileId)

        store.selectProfile(1)
        assertEquals("token-profile-one", store.apiKey(), "profile 1 still holds its own token")
    }

    @Test
    fun theStateFollowsTheStoredToken() {
        val store = PublicMetaDbAuthStore(FakePublicMetaDbPersistence())
        store.authorize("a-token", 1_000L, store.scope())
        assertTrue(store.state.value.isAuthenticated, "a stored token reads as connected")
        assertTrue(store.state.value.keyHint?.isNotBlank() == true, "the card shows a hint, never the token")
    }

    @Test
    fun disconnectingClearsTheToken() {
        val persistence = FakePublicMetaDbPersistence()
        val store = PublicMetaDbAuthStore(persistence)
        store.authorize("a-token", 1_000L, store.scope())
        store.clearAllProfiles()
        assertNull(store.apiKey(), "the token is gone after a disconnect")
        assertTrue(persistence.profiles.isEmpty(), "and nothing survives in storage")
    }

    @Test
    fun theTokenIsNeverEchoedInTheState() {
        val store = PublicMetaDbAuthStore(FakePublicMetaDbPersistence())
        val secret = "super-secret-bearer-value"
        store.authorize(secret, 1_000L, store.scope())
        val rendered = store.state.value.toString()
        assertFalse(rendered.contains(secret), "the UI state must not carry the raw token")
    }
}
