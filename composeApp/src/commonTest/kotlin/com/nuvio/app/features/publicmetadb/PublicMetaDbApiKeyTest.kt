package com.nuvio.app.features.publicmetadb

import com.nuvio.app.features.settings.publicMetaDbCredentialsConfigured
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Records the requests a [PublicMetaDbApiClient] actually issues, so a test can
 * assert on the `Authorization` header that would leave the device. A fake HTTP
 * engine, not a fake client: the production request-building code runs unchanged.
 */
internal class PublicMetaDbTestHttp(private val route: (HttpRequestData) -> Pair<Int, String>) {
    private val lock = SynchronizedObject()
    private val recorded = mutableListOf<HttpRequestData>()

    val requests: List<HttpRequestData> get() = synchronized(lock) { recorded.toList() }

    private val engine = MockEngine { request ->
        synchronized(lock) { recorded += request }
        val (status, body) = route(request)
        respond(
            content = body,
            status = HttpStatusCode.fromValue(status),
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
    }

    fun authorizationHeaders(): List<String> =
        requests.mapNotNull { it.headers[HttpHeaders.Authorization] }
}

/**
 * The PublicMetaDB API key, from storage through to the wire.
 *
 * PublicMetaDB (Nuvio Enhanced, luqmanfadlli/NuvioMobile-Enhanced @ 6c2ad793) is the
 * one integration with no build-time credential: the Bearer token a user pastes *is*
 * the credential. Two properties have to hold, and each has broken here before:
 *
 *  1. saving a key stores it per profile, and
 *  2. the stored key reaches the `Authorization` header of requests.
 *
 * The second is invisible to a UI-state test — a card can read "Connected" while
 * requests go out unauthenticated — so these tests assert on recorded requests.
 */
class PublicMetaDbApiKeyTest {

    private fun newStore(): PublicMetaDbAuthStore = PublicMetaDbAuthStore(FakePublicMetaDbPersistence())

    private fun newApi(http: PublicMetaDbTestHttp, store: PublicMetaDbAuthStore) =
        // now() is pinned so the request throttle is deterministic; its delay is
        // virtual time under runTest, so this costs nothing.
        PublicMetaDbApiClient(store, http.client, now = { 0L })

    // ---- storage: save, update, retrieve, delete, profile isolation -------------

    @Test
    fun savingAKeyStoresItForTheActiveProfile() {
        val persistence = FakePublicMetaDbPersistence()
        val store = PublicMetaDbAuthStore(persistence)

        assertTrue(store.authorize("pmdb-key-one", 1_000L, store.scope()))

        assertEquals("pmdb-key-one", store.apiKey(), "a saved key must read back")
        assertEquals(1, persistence.profiles.size, "and it must be persisted, not memory-only")
        assertTrue(store.state.value.isAuthenticated, "the card reports the provider as connected")
    }

    @Test
    fun updatingAKeyReplacesTheStoredValue() {
        val persistence = FakePublicMetaDbPersistence()
        val store = PublicMetaDbAuthStore(persistence)
        store.authorize("first-key", 1_000L, store.scope())

        store.authorize("second-key", 2_000L, store.scope())

        assertEquals("second-key", store.apiKey(), "a re-entered key replaces the old one")
        assertEquals(1, persistence.profiles.size, "an update must not accumulate profiles or copies")
    }

    @Test
    fun deletingAKeyClearsItForThatProfileOnly() {
        val store = newStore()
        store.authorize("profile-one-key", 1_000L, store.scope())
        store.selectProfile(2)
        store.authorize("profile-two-key", 2_000L, store.scope())

        store.selectProfile(1)
        assertTrue(store.clearAuth(store.scope(), PublicMetaDbAuthError.AUTHORIZATION_REVOKED, "profile-one-key"))

        assertNull(store.apiKey(), "the deleted key is gone")
        assertFalse(store.state.value.isAuthenticated, "and the card no longer claims a connection")
        store.selectProfile(2)
        assertEquals("profile-two-key", store.apiKey(), "the other profile is untouched")
    }

    @Test
    fun keysAreIsolatedPerProfile() {
        val store = newStore()
        store.authorize("only-on-profile-one", 1_000L, store.scope())

        store.selectProfile(2)
        assertNull(store.apiKey(), "a second profile must not inherit profile 1's key")
        assertFalse(store.state.value.isAuthenticated)

        store.selectProfile(1)
        assertEquals("only-on-profile-one", store.apiKey())
    }

    @Test
    fun aBlankKeyIsRejectedRatherThanStored() {
        val persistence = FakePublicMetaDbPersistence()
        val store = PublicMetaDbAuthStore(persistence)

        store.authorize("   ", 1_000L, store.scope())

        assertNull(store.apiKey(), "whitespace is not a key")
        assertTrue(persistence.profiles.isEmpty(), "nothing may be persisted for a rejected key")
    }

    @Test
    fun theStoredKeyIsNeverExposedThroughTheState() {
        val secret = "super-secret-key-value"
        val store = newStore()
        store.authorize(secret, 1_000L, store.scope())

        val state = store.state.value
        assertTrue(state.keyHint?.isNotBlank() == true, "the card shows a hint")
        assertFalse(state.keyHint!!.contains(secret), "the hint must not be the key: ${state.keyHint}")
        assertFalse(state.toString().contains(secret), "nor may the raw key ride along in the state")
    }

    // ---- requests: the key must actually be used -------------------------------

    @Test
    fun requestsCarryTheConfiguredKeyAsABearerToken() = runTest {
        val http = PublicMetaDbTestHttp { 200 to "[]" }
        val store = newStore()
        store.authorize("bearer-key-under-test", 1_000L, store.scope())

        newApi(http, store).get(store.scope(), "/api/external/lists")

        assertEquals(
            listOf("Bearer bearer-key-under-test"),
            http.authorizationHeaders(),
            "the request must be authorised with the stored key",
        )
    }

    @Test
    fun updatingTheKeyChangesWhatTheNextRequestSends() = runTest {
        val http = PublicMetaDbTestHttp { 200 to "[]" }
        val store = newStore()
        val api = newApi(http, store)

        store.authorize("old-key", 1_000L, store.scope())
        api.get(store.scope(), "/api/external/lists")
        store.authorize("new-key", 2_000L, store.scope())
        api.get(store.scope(), "/api/external/lists")

        assertEquals(
            listOf("Bearer old-key", "Bearer new-key"),
            http.authorizationHeaders(),
            "a replaced key must be the one subsequent requests use",
        )
    }

    @Test
    fun aRequestWithoutAKeyNeverReachesTheNetwork() = runTest {
        val http = PublicMetaDbTestHttp { 200 to "[]" }
        val store = newStore()

        val failure = assertFailsWith<PublicMetaDbAuthException> {
            newApi(http, store).get(store.scope(), "/api/external/lists")
        }

        assertEquals(PublicMetaDbAuthError.AUTHORIZATION_REVOKED, failure.error)
        assertTrue(http.requests.isEmpty(), "no unauthenticated request may leave the app")
    }

    @Test
    fun aRevokedKeyFailsLocallyInsteadOfSendingIt() = runTest {
        val http = PublicMetaDbTestHttp { 200 to "[]" }
        val store = newStore()
        store.authorize("a-key", 1_000L, store.scope())

        store.clearAuth(store.scope(), PublicMetaDbAuthError.AUTHORIZATION_REVOKED, "a-key")
        // clearAuth advances the generation, so a previously captured scope is
        // stale and would fail with CancellationException instead — take the
        // current scope, which is what a live caller holds.
        val scope = store.scope()

        assertFailsWith<PublicMetaDbAuthException> {
            newApi(http, store).get(scope, "/api/external/lists")
        }
        assertTrue(http.requests.isEmpty(), "the cleared key is not sent again")
    }

    @Test
    fun a401FromTheServerRevokesTheStoredKey() = runTest {
        val http = PublicMetaDbTestHttp { 401 to """{"message":"Unauthorized"}""" }
        val store = newStore()
        store.authorize("a-rejected-key", 1_000L, store.scope())

        assertFailsWith<PublicMetaDbAuthException> {
            newApi(http, store).get(store.scope(), "/api/external/lists")
        }

        assertEquals(listOf("Bearer a-rejected-key"), http.authorizationHeaders(), "the key was tried")
        assertNull(store.apiKey(), "but a 401 clears it, so the card shows the key is no longer valid")
    }

    // ---- validation: the connect flow ------------------------------------------

    @Test
    fun aGoodKeyVerifiesAndABadOneDoesNot() = runTest {
        val good = PublicMetaDbTestHttp { 200 to "[]" }
        assertEquals(
            PublicMetaDbKeyCheck.VALID,
            newApi(good, newStore()).verify("a-good-key"),
        )

        val bad = PublicMetaDbTestHttp { 401 to """{"message":"Unauthorized"}""" }
        assertEquals(
            PublicMetaDbKeyCheck.INVALID,
            newApi(bad, newStore()).verify("a-bad-key"),
        )

        // Verification is a real request, so the candidate key must be attached.
        assertEquals(listOf("Bearer a-good-key"), good.authorizationHeaders())
        assertEquals(listOf("Bearer a-bad-key"), bad.authorizationHeaders())
    }

    @Test
    fun anEmptyKeyIsInvalidWithoutTouchingTheNetwork() = runTest {
        val http = PublicMetaDbTestHttp { 200 to "[]" }

        assertEquals(PublicMetaDbKeyCheck.INVALID, newApi(http, newStore()).verify("   "))
        assertTrue(http.requests.isEmpty(), "an empty key cannot be verified over the network")
    }

    // ---- the settings gate that once blocked the whole flow --------------------

    @Test
    fun theConnectControlIsNotGatedOnAlreadyHavingAKey() {
        // TrackingProviderCard renders `enabled = credentialsConfigured && !isLoading`
        // on Connect and shows missingCredentialsMessage when the flag is false.
        // Returning `auth.isAuthenticated` here disabled Connect precisely in the
        // state where a user needs it — no key yet — so the dialog was unreachable
        // and a fresh install could never configure PublicMetaDB at all. Nuvio
        // Enhanced passes `true`.
        assertTrue(
            publicMetaDbCredentialsConfigured(),
            "Connect must be offered before any key exists, or the key can never be configured",
        )
    }
}
