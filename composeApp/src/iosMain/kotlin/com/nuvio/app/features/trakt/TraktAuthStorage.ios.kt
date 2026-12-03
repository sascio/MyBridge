package com.nuvio.app.features.trakt

import com.nuvio.app.core.storage.ProfileScopedKey
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSUserDefaults
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * Encrypted iOS storage for the Trakt account session.
 *
 * One Keychain item per profile key (`kSecClassGenericPassword`, service
 * `com.streambridge.app.trakt-session`, account = the `ProfileScopedKey` form
 * `trakt_auth_payload_<profileId>`).
 *
 * Items are `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, matching the
 * AniList/Discord credential storage already in the app: the session survives a
 * reboot once the device has been unlocked, and is never migrated to another
 * device by an iCloud or computer backup.
 *
 * The account name is the same profile-scoped key the pre-0.1.22 `NSUserDefaults`
 * store used, so `ProfileScopedKey` stays unchanged and the migration has a stable
 * name to match on.
 *
 * ### Migration from the pre-0.1.22 `NSUserDefaults` store
 *
 * A session is still in `NSUserDefaults` for existing users. On read, if the
 * Keychain has no item and defaults contain a session payload, it is written to the
 * Keychain and only then removed from defaults. If the Keychain write fails the
 * plaintext value is left in place so a later launch can retry; the user stays
 * signed in for this launch instead of being signed out by a storage failure.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual object TraktAuthStorage {
    private const val serviceName = "com.streambridge.app.trakt-session"
    private const val payloadKey = "trakt_auth_payload"

    actual fun read(profileId: Int): TraktPayloadRead {
        val account = storageKey(profileId)
        val defaults = NSUserDefaults.standardUserDefaults

        // Keychain and NSUserDefaults are separate stores on iOS, so each candidate
        // is read from its own place and the shared policy decides.
        val decrypted = keychainPayload(account)
        when (val action = TraktSessionReadPolicy.decide(decrypted, defaults.stringForKey(account))) {
            is TraktStorageAction.Present ->
                return TraktPayloadRead(action.payload, TraktPayloadOrigin.PROTECTED)

            is TraktStorageAction.Migrate -> {
                return if (writeKeychain(account, action.payload)) {
                    // Only remove the plaintext copy once the Keychain write succeeded.
                    defaults.removeObjectForKey(account)
                    TraktPayloadRead(action.payload, TraktPayloadOrigin.MIGRATED_FROM_LEGACY)
                } else {
                    // Never sign the user out because a write failed; keep the
                    // plaintext so the next launch can retry.
                    TraktPayloadRead(action.payload, TraktPayloadOrigin.MIGRATION_DEFERRED)
                }
            }

            TraktStorageAction.Discard -> {
                // Stale, unparseable leftover: drop it rather than carrying it forward.
                defaults.removeObjectForKey(account)
                return TraktPayloadRead.Absent
            }

            TraktStorageAction.Absent -> return TraktPayloadRead.Absent
        }
    }

    actual fun write(profileId: Int, payload: String): Boolean =
        writeKeychain(storageKey(profileId), payload)

    actual fun removeProfile(profileId: Int) {
        val account = storageKey(profileId)
        deleteKeychain(account)
        // Also clears a plaintext leftover from an older build or a deferred migration.
        NSUserDefaults.standardUserDefaults.removeObjectForKey(account)
    }

    actual fun clear() = deleteKeychain(account = null)

    private fun storageKey(profileId: Int): String = ProfileScopedKey.of(payloadKey, profileId)

    private fun keychainPayload(account: String): String? = withQuery(account) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            result.value = null
            val status = SecItemCopyMatching(query, result.ptr)
            if (status != errSecSuccess) return@memScoped null
            val data: CFDataRef = result.value?.reinterpret() ?: return@memScoped null
            try {
                val bytes = CFDataGetBytePtr(data) ?: return@memScoped null
                ByteArray(CFDataGetLength(data).toInt()) { bytes[it].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    /**
     * Writes [payload] for [account].
     *
     * Returns false rather than throwing: a failed write must not sign the user out,
     * it must leave the existing value (encrypted or pending plaintext) intact so the
     * next launch can retry.
     */
    private fun writeKeychain(account: String, payload: String): Boolean {
        val bytes = payload.encodeToByteArray().toUByteArray()
        if (bytes.isEmpty()) return false
        val data = CFDataCreate(null, bytes.refTo(0), bytes.size.toLong()) ?: return false
        return try {
            withQuery(account) { query ->
                val attributes = dictionary()
                try {
                    CFDictionarySetValue(attributes, kSecValueData, data)
                    CFDictionarySetValue(attributes, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                    val updated = SecItemUpdate(query, attributes)
                    if (updated == errSecItemNotFound) {
                        val inserted = dictionary()
                        val service = service()
                        val accountRef = accountString(account)
                        try {
                            CFDictionarySetValue(inserted, kSecClass, kSecClassGenericPassword)
                            CFDictionarySetValue(inserted, kSecAttrService, service)
                            CFDictionarySetValue(inserted, kSecAttrAccount, accountRef)
                            CFDictionarySetValue(inserted, kSecValueData, data)
                            CFDictionarySetValue(
                                inserted, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
                            )
                            SecItemAdd(inserted, null) == errSecSuccess
                        } finally {
                            CFRelease(inserted)
                            accountRef?.let { CFRelease(it) }
                            service?.let { CFRelease(it) }
                        }
                    } else {
                        updated == errSecSuccess
                    }
                } finally {
                    CFRelease(attributes)
                }
            }
        } finally {
            CFRelease(data)
        }
    }

    /** Deletes one account's item, or every item for this service when [account] is null. */
    private fun deleteKeychain(account: String?) {
        withQuery(account) { query -> SecItemDelete(query) }
    }

    private fun dictionary(): CFMutableDictionaryRef =
        CFDictionaryCreateMutable(null, 0L, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            ?: error("Unable to create a Trakt session query")

    private fun service(): CFStringRef? = CFStringCreateWithCString(null, serviceName, kCFStringEncodingUTF8)

    private fun accountString(account: String): CFStringRef? =
        CFStringCreateWithCString(null, account, kCFStringEncodingUTF8)

    private inline fun <T> withQuery(account: String?, block: (CFMutableDictionaryRef) -> T): T {
        val service = service() ?: error("Unable to encode the Trakt session service")
        val accountRef = account?.let(::accountString)
        val query = dictionary()
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            accountRef?.let { CFDictionarySetValue(query, kSecAttrAccount, it) }
            return block(query)
        } finally {
            CFRelease(query)
            accountRef?.let { CFRelease(it) }
            CFRelease(service)
        }
    }
}
