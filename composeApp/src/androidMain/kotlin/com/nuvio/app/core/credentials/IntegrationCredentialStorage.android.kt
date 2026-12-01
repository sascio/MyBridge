package com.nuvio.app.core.credentials

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android storage for user-entered developer credentials.
 *
 * Each value is encrypted with AES/GCM using a key that never leaves the
 * AndroidKeyStore, and the ciphertext is kept in a private SharedPreferences
 * file. The GCM additional authenticated data binds a ciphertext to its
 * credential key, so a value copied between keys fails to decrypt instead of
 * silently resolving as another credential.
 *
 * A failed decrypt (key invalidated by a device event, restored backup without
 * the key, corrupt entry) removes that entry and reports "absent". That is the
 * safe direction: an undecryptable credential must not be treated as present.
 *
 * This store is deliberately separate from per-profile OAuth token storage
 * (`AuthStorage`, `TraktAuthStorage`, `PlatformAniListAuthPersistence`): a
 * developer credential belongs to the build, not to a signed-in account, and
 * must survive a sign-out.
 */
internal actual object IntegrationCredentialStorage {
    private const val preferencesName = "streambridge_integration_credentials"
    private const val keyAlias = "com.streambridge.app.integration_credentials.v1"
    private const val aadPrefix = "com.streambridge.app.integration_credentials"

    private val lock = Any()
    private var preferences: android.content.SharedPreferences? = null

    /** Called once from application startup, like the other platform stores. */
    fun initialize(context: Context) {
        if (preferences != null) return
        synchronized(lock) {
            if (preferences != null) return
            preferences = context.applicationContext
                .getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        }
    }

    actual override fun read(key: CredentialKey): String? = synchronized(lock) {
        val prefs = preferences ?: return@synchronized null
        val stored = prefs.getString(key.storageId, null) ?: return@synchronized null
        try {
            val parts = stored.split('.', limit = 2)
            require(parts.size == 2) { "Malformed protected credential" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
            cipher.updateAAD(aad(key))
            cipher.doFinal(decode(parts[1])).toString(Charsets.UTF_8)
        } catch (_: Exception) {
            // Unreadable is indistinguishable from absent for the caller. Drop it
            // so the user is offered the field again instead of a stuck state.
            if (!prefs.edit().remove(key.storageId).commit()) {
                throw IOException("Unable to clear an unreadable integration credential")
            }
            null
        }
    }

    actual override fun write(key: CredentialKey, value: String) = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(aad(key))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val encoded = "${encode(cipher.iv)}.${encode(encrypted)}"
        if (!prefs.edit().putString(key.storageId, encoded).commit()) {
            throw IOException("Unable to save an integration credential")
        }
    }

    actual override fun remove(key: CredentialKey) = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        if (!prefs.edit().remove(key.storageId).commit()) {
            throw IOException("Unable to remove an integration credential")
        }
    }

    actual override fun clear() = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        if (!prefs.edit().clear().commit()) {
            throw IOException("Unable to clear integration credentials")
        }
    }

    private fun aad(key: CredentialKey): ByteArray = "$aadPrefix:${key.storageId}".toByteArray(Charsets.UTF_8)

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
