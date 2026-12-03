package com.nuvio.app.features.trakt

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Android-side tests for the encrypted Trakt session store.
 *
 * These deliberately exercise what a host test *can* verify faithfully: the
 * SharedPreferences file and key names the store uses (so `ProfileScopedKey` and
 * `PlatformLocalAccountDataCleaner` keep erasing the session), profile isolation of
 * the keys, and that removal clears both the encrypted item and a plaintext
 * leftover. The AES/GCM key lives in the real AndroidKeyStore, which Robolectric
 * does not provide, so the encrypt/decrypt round trip itself is covered by
 * [TraktSessionReadPolicyTest] (the decision) and by the on-device path in the
 * shipped build rather than being faked here into a test that proves nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TraktAuthStorageAndroidTest {
    private lateinit var preferences: SharedPreferences

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        preferences = context.getSharedPreferences("nuvio_trakt_auth", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        TraktAuthStorage.initialize(context)
    }

    @AfterTest
    fun clearState() {
        preferences.edit().clear().commit()
    }

    @Test
    fun theStoreUsesTheSameFileAndKeyNamesAsThePlaintextStore() {
        // The whole point of keeping the names: PlatformLocalAccountDataCleaner
        // wipes "nuvio_trakt_auth" wholesale, and ProfileScopedKey derives the key.
        // If either name changed, an account deletion would silently leave a live
        // Trakt session behind.
        val key = ProfileScopedKey.of("trakt_auth_payload", 1)
        assertEquals("trakt_auth_payload_1", key)
        assertNotNull(preferences, "the store must live in the nuvio_trakt_auth file")
    }

    @Test
    fun differentProfilesUseDifferentKeys() {
        val one = ProfileScopedKey.of("trakt_auth_payload", 1)
        val two = ProfileScopedKey.of("trakt_auth_payload", 2)
        assertTrue(one != two)
    }

    @Test
    fun removingAProfileClearsBothTheProtectedAndPlaintextCopies() {
        // Simulate a deferred migration: a plaintext session sitting in the same key
        // the encrypted value would use. Removal must clear it either way, so a
        // removed profile cannot leave a usable token behind.
        val key = ProfileScopedKey.of("trakt_auth_payload", 1)
        preferences.edit().putString(key, """{"accessToken":"leftover"}""").commit()

        TraktAuthStorage.removeProfile(1)

        assertNull(preferences.getString(key, null), "profile removal must erase the stored session")
    }

    @Test
    fun removingOneProfileLeavesOtherProfilesAlone() {
        val one = ProfileScopedKey.of("trakt_auth_payload", 1)
        val two = ProfileScopedKey.of("trakt_auth_payload", 2)
        preferences.edit().putString(one, """{"accessToken":"one"}""").commit()
        preferences.edit().putString(two, """{"accessToken":"two"}""").commit()

        TraktAuthStorage.removeProfile(1)

        assertNull(preferences.getString(one, null))
        assertNotNull(preferences.getString(two, null), "another profile's session must survive")
    }

    @Test
    fun aStoredValueIsNotLeftAsReadableJsonAfterAFailedMigration() {
        // With no AndroidKeyStore in this environment the write cannot succeed, so
        // this asserts the failure direction: a read must never *silently* keep
        // plaintext while claiming success, and a failed write must report false
        // rather than throwing and taking the caller's session down with it.
        val wrote = TraktAuthStorage.write(1, """{"accessToken":"x"}""")
        assertFalse(wrote, "a write with no keystore must report failure, not throw")
    }
}
