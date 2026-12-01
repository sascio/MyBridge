package com.nuvio.app.core.credentials

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.*
import platform.Security.*

/**
 * iOS storage for user-entered developer credentials.
 *
 * One Keychain item per credential (`kSecClassGenericPassword`), service
 * `com.nuvio.media.integration-credentials`, account = the credential's stable
 * storage id. Items are `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, so playback and
 * sync keep working after a reboot before the device is first unlocked, while
 * the values still never reach an unencrypted disk.
 *
 * Kept separate from per-profile OAuth tokens: a developer credential belongs to
 * the build and survives sign-out.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual object IntegrationCredentialStorage {
    private const val serviceName = "com.nuvio.media.integration-credentials"

    actual override fun read(key: CredentialKey): String? = withQuery(key) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            check(status == errSecSuccess) { "Unable to read an integration credential (OSStatus $status)" }
            val data: CFDataRef = result.value?.reinterpret() ?: return@memScoped null
            try {
                val bytes = CFDataGetBytePtr(data) ?: return@memScoped null
                ByteArray(CFDataGetLength(data).toInt()) { bytes[it].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    actual override fun write(key: CredentialKey, value: String) = withQuery(key) { query ->
        val bytes = value.encodeToByteArray().toUByteArray()
        require(bytes.isNotEmpty()) { "Integration credentials cannot be empty" }
        val data = CFDataCreate(null, bytes.refTo(0), bytes.size.toLong())
            ?: error("Unable to encode an integration credential")
        try {
            val attributes = dictionary()
            try {
                CFDictionarySetValue(attributes, kSecValueData, data)
                CFDictionarySetValue(attributes, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                val updated = SecItemUpdate(query, attributes)
                if (updated == errSecItemNotFound) {
                    val inserted = dictionary()
                    try {
                        CFDictionarySetValue(inserted, kSecClass, kSecClassGenericPassword)
                        CFDictionarySetValue(inserted, kSecAttrService, service())
                        account(key)?.let { CFDictionarySetValue(inserted, kSecAttrAccount, it) }
                        CFDictionarySetValue(inserted, kSecValueData, data)
                        CFDictionarySetValue(inserted, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                        val status = SecItemAdd(inserted, null)
                        check(status == errSecSuccess) { "Unable to save an integration credential (OSStatus $status)" }
                    } finally {
                        CFRelease(inserted)
                        account(key)?.let { CFRelease(it) }
                    }
                } else {
                    check(updated == errSecSuccess) { "Unable to update an integration credential (OSStatus $updated)" }
                }
            } finally {
                CFRelease(attributes)
            }
        } finally {
            CFRelease(data)
        }
    }

    actual override fun remove(key: CredentialKey) = withQuery(key) { query ->
        val status = SecItemDelete(query)
        check(status == errSecSuccess || status == errSecItemNotFound) {
            "Unable to remove an integration credential (OSStatus $status)"
        }
    }

    actual override fun clear() {
        CredentialKey.entries.forEach(::remove)
    }

    private fun service(): CFStringRef? =
        CFStringCreateWithCString(null, serviceName, kCFStringEncodingUTF8)

    private fun account(key: CredentialKey): CFStringRef? =
        CFStringCreateWithCString(null, key.storageId, kCFStringEncodingUTF8)

    private fun dictionary(): CFMutableDictionaryRef =
        CFDictionaryCreateMutable(null, 0L, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            ?: error("Unable to create a credential query")

    private inline fun <T> withQuery(key: CredentialKey, block: (CFMutableDictionaryRef) -> T): T {
        val service = service() ?: error("Unable to encode the credential service")
        val account = account(key)
        val query = dictionary()
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            account?.let { CFDictionarySetValue(query, kSecAttrAccount, it) }
            return block(query)
        } finally {
            CFRelease(query)
            account?.let { CFRelease(it) }
            CFRelease(service)
        }
    }
}
