package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression tests for moving the Trakt account session off plaintext storage.
 *
 * The migration decision is pure so it can be tested without a platform keystore.
 * These tests are the guarantee that an existing signed-in user is not silently
 * logged out, which is the failure mode that matters most here: a user who has to
 * re-authorise Trakt has to re-approve an OAuth grant on a device that may not even
 * have a browser session to do it with.
 */
class TraktSessionReadPolicyTest {

    private val sessionPayload =
        """{"accessToken":"a-token","refreshToken":"a-refresh","username":"saif","createdAt":1700000000}"""

    @Test
    fun anEncryptedSessionIsUsedAsIs() {
        val action = TraktSessionReadPolicy.decide(
            decryptedPayload = sessionPayload,
            legacyPayload = "should-be-ignored",
        )
        assertEquals(TraktStorageAction.Present(sessionPayload), action)
    }

    @Test
    fun aLegacyPlaintextSessionIsMigratedNotDropped() {
        val action = TraktSessionReadPolicy.decide(decryptedPayload = null, legacyPayload = sessionPayload)
        assertEquals(TraktStorageAction.Migrate(sessionPayload), action)
    }

    @Test
    fun nothingStoredIsAbsent() {
        assertEquals(TraktStorageAction.Absent, TraktSessionReadPolicy.decide(null, null))
        assertEquals(TraktStorageAction.Absent, TraktSessionReadPolicy.decide("", "   "))
    }

    @Test
    fun aValueThatIsNotASessionIsDiscarded() {
        // A leftover that is neither ciphertext nor a session must not be carried
        // forward, and must not be treated as a session either.
        assertEquals(TraktStorageAction.Discard, TraktSessionReadPolicy.decide(null, "not-json"))
        assertEquals(TraktStorageAction.Discard, TraktSessionReadPolicy.decide(null, """{"foo":"bar"}"""))
        assertEquals(TraktStorageAction.Discard, TraktSessionReadPolicy.decide(null, """{"accessToken":""}"""))
        assertEquals(TraktStorageAction.Discard, TraktSessionReadPolicy.decide(null, "[1,2,3]"))
    }

    @Test
    fun aSessionWithoutARefreshTokenStillMigrates() {
        // The legacy payload shape is not validated beyond having an access token:
        // a payload from an older build that lacked a refresh token must still be
        // carried over rather than dropped, so the user keeps their session for as
        // long as the access token lasts and is re-prompted only after it expires.
        val action = TraktSessionReadPolicy.decide(
            decryptedPayload = null,
            legacyPayload = """{"accessToken":"only-access"}""",
        )
        assertEquals(TraktStorageAction.Migrate("""{"accessToken":"only-access"}"""), action)
    }

    @Test
    fun anUnreadableCiphertextIsNotMistakenForASession() {
        // The Android store keeps ciphertext under the same key the plaintext used,
        // so an undecryptable value is offered as the legacy candidate. Base64 with a
        // dot is not JSON and must not be migrated.
        assertEquals(TraktStorageAction.Discard, TraktSessionReadPolicy.decide(null, "AAAA.BBBB"))
    }

    @Test
    fun decisionPrefersTheEncryptedValueWhenBothExist() {
        // If a plaintext copy lingers after a successful migration (for example an
        // interrupted cleanup), the encrypted value is authoritative.
        val action = TraktSessionReadPolicy.decide(
            decryptedPayload = """{"accessToken":"new"}""",
            legacyPayload = """{"accessToken":"old"}""",
        )
        assertEquals(TraktStorageAction.Present("""{"accessToken":"new"}"""), action)
    }

    @Test
    fun originReportingDistinguishesTheMigrationStates() {
        // The origin is what makes a deferred migration visible instead of silent.
        assertEquals(TraktPayloadOrigin.ABSENT, TraktPayloadRead.Absent.origin)
        assertFalse(TraktPayloadRead.Absent.isPresent)

        val deferred = TraktPayloadRead(sessionPayload, TraktPayloadOrigin.MIGRATION_DEFERRED)
        assertTrue(deferred.isPresent, "a deferred migration must still sign the user in")

        val migrated = TraktPayloadRead(sessionPayload, TraktPayloadOrigin.MIGRATED_FROM_LEGACY)
        assertTrue(migrated.isPresent)
    }
}
