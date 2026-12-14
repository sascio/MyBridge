package com.nuvio.app.features.trakt

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nuvio.app.core.storage.ProfileScopedKey
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted Android storage for the Trakt account session.
 *
 * Ciphertext lives in the same SharedPreferences file the plaintext payload used
 * (`nuvio_trakt_auth`) under the same profile-scoped key, encrypted with an
 * AES/GCM key held in the AndroidKeyStore. Using the same file and key name is
 * what keeps `ProfileScopedKey` and `PlatformLocalAccountDataCleaner` unchanged:
 * the cleaner still wipes `nuvio_trakt_auth` and still erases the session.
 *
 * The GCM additional authenticated data is the key name, so a ciphertext moved to
 * another profile's key fails authentication instead of decrypting as that
 * profile's session.
 *
 * ### Migration from the pre-0.1.22 plaintext store
 *
 * The payload used to be stored as raw JSON under the same key. On read, a value
 * that does not decrypt is treated as a legacy plaintext payload *only if* it
 * parses as a JSON object containing an access token; it is then re-saved
 * encrypted and the plaintext blob is overwritten. Anything else that fails to
 * decrypt is unreadable, and unreadable is reported as absent so the user is
 * offered a sign-in again instead of being shown a broken connected state.
 */
internal actual object TraktAuthStorage {
    private const val preferencesName = "nuvio_trakt_auth"
    private const val payloadKey = "trakt_auth_payload"
    private const val keyAlias = "com.streambridge.app.trakt_session.v1"

    private val lock = Any()
    private var preferences: android.content.SharedPreferences? = null

    /**
     * Called from application startup, like the other platform stores.
     *
     * Re-binding rather than latching on the first call: `getSharedPreferences` hands
     * back the same cached instance for the same application, so a second call costs
     * nothing, while latching would keep a stale instance alive if the process's
     * application context were ever replaced.
     */
    fun initialize(context: Context) {
        synchronized(lock) {
            preferences = context.applicationContext
                .getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        }
    }

    actual fun read(profileId: Int): TraktPayloadRead = synchronized(lock) {
        val prefs = preferences ?: return@synchronized TraktPayloadRead.Absent
        val key = storageKey(profileId)
        val stored = prefs.getString(key, null)

        // The ciphertext and the legacy plaintext payload share one key here, so the
        // raw value is offered as both candidates and the policy decides.
        val decrypted = stored?.let { decrypt(key, it) }
        when (val action = TraktSessionReadPolicy.decide(decrypted, stored?.takeIf { decrypted == null })) {
            is TraktStorageAction.Present ->
                TraktPayloadRead(action.payload, TraktPayloadOrigin.PROTECTED)

            is TraktStorageAction.Migrate -> {
                if (writeLocked(prefs, key, action.payload)) {
                    TraktPayloadRead(action.payload, TraktPayloadOrigin.MIGRATED_FROM_LEGACY)
                } else {
                    // Keep the session usable and keep the plaintext so the next
                    // launch can retry; never sign the user out because a write failed.
                    TraktPayloadRead(action.payload, TraktPayloadOrigin.MIGRATION_DEFERRED)
                }
            }

            TraktStorageAction.Discard -> {
                // Not a session and not decryptable: drop it so the user is offered a
                // sign-in instead of a stuck state.
                prefs.edit().remove(key).apply()
                TraktPayloadRead.Absent
            }

            TraktStorageAction.Absent -> TraktPayloadRead.Absent
        }
    }

    actual fun write(profileId: Int, payload: String): Boolean = synchronized(lock) {
        val prefs = preferences ?: return@synchronized false
        writeLocked(prefs, storageKey(profileId), payload)
    }

    actual fun removeProfile(profileId: Int) = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        val key = storageKey(profileId)
        // Removes the encrypted item and any plaintext session left by an older
        // build or by a deferred migration.
        if (!prefs.edit().remove(key).commit()) {
            throw IOException("Unable to remove the Trakt session")
        }
    }

    actual fun clear() = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        if (!prefs.edit().clear().commit()) {
            throw IOException("Unable to clear the Trakt session store")
        }
    }

    private fun writeLocked(
        prefs: android.content.SharedPreferences,
        key: String,
        payload: String,
    ): Boolean = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(aad(key))
        val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(key, "${encode(cipher.iv)}.${encode(encrypted)}").commit()
    } catch (_: Exception) {
        false
    }

    private fun decrypt(key: String, stored: String): String? = try {
        val parts = stored.split('.', limit = 2)
        require(parts.size == 2) { "Malformed protected Trakt session" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
        cipher.updateAAD(aad(key))
        cipher.doFinal(decode(parts[1])).toString(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun aad(key: String): ByteArray = "$keyAlias:$key".toByteArray(Charsets.UTF_8)

    private fun storageKey(profileId: Int): String = ProfileScopedKey.of(payloadKey, profileId)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private fun encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
}
