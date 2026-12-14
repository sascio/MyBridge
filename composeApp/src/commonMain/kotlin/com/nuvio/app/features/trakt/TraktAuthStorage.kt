package com.nuvio.app.features.trakt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Where a Trakt account session was read from.
 *
 * The distinction exists so the one-time migration off the plaintext store is
 * observable from a test rather than being an invisible side effect.
 */
internal enum class TraktPayloadOrigin {
    /** Nothing was stored for this profile. */
    ABSENT,

    /** Read from the encrypted store: the steady state. */
    PROTECTED,

    /** Read from the pre-0.1.22 plaintext store and re-saved encrypted. */
    MIGRATED_FROM_LEGACY,

    /**
     * A plaintext session existed but could not be re-saved encrypted.
     *
     * The session is still usable for this launch so the user is not signed out,
     * and the plaintext copy is kept so a later launch can retry the migration.
     * This is the only state in which a session is left in plaintext on disk.
     */
    MIGRATION_DEFERRED,
}

/** One read of a profile's Trakt session, with its provenance. */
internal data class TraktPayloadRead(
    val payload: String?,
    val origin: TraktPayloadOrigin,
) {
    val isPresent: Boolean get() = !payload.isNullOrBlank()

    companion object {
        val Absent = TraktPayloadRead(null, TraktPayloadOrigin.ABSENT)
    }
}

/**
 * What a platform store should do with one profile's stored session.
 *
 * Kept as a pure type so the decision is unit-tested once in common code instead
 * of being duplicated (and diverging) across the Android and iOS stores, neither
 * of which is convenient to exercise with a real platform keystore in CI.
 */
internal sealed interface TraktStorageAction {
    /** A usable encrypted session is already stored. */
    data class Present(val payload: String) : TraktStorageAction

    /**
     * A plaintext session must be moved into the encrypted store.
     *
     * The platform must write [payload] first and only then remove the plaintext
     * copy; if the write fails the plaintext copy stays and the read reports
     * [TraktPayloadOrigin.MIGRATION_DEFERRED] rather than losing the session.
     */
    data class Migrate(val payload: String) : TraktStorageAction

    /** Nothing usable is stored. */
    data object Absent : TraktStorageAction

    /** A stale value that is not a session and should be dropped. */
    data object Discard : TraktStorageAction
}

/**
 * Pure decision logic for reading a Trakt session out of (possibly legacy) storage.
 *
 * Inputs are the two places a session can live:
 *
 * - [decryptedPayload]: the result of trying to decrypt the protected store, or
 *   null when nothing is stored or the stored value does not decrypt.
 * - [legacyPayload]: the raw value from the pre-0.1.22 plaintext store.
 *
 * Both are passed explicitly because the two platforms differ: on Android the
 * ciphertext and the legacy payload share one SharedPreferences key (so the raw
 * value is offered as both), while on iOS they are separate Keychain and
 * NSUserDefaults entries.
 */
internal object TraktSessionReadPolicy {

    fun decide(decryptedPayload: String?, legacyPayload: String?): TraktStorageAction {
        val decrypted = decryptedPayload?.trim()
        if (!decrypted.isNullOrEmpty()) {
            return TraktStorageAction.Present(decrypted)
        }

        val legacy = legacyPayload?.trim()
        if (legacy.isNullOrEmpty()) return TraktStorageAction.Absent

        return if (isSessionPayload(legacy)) {
            TraktStorageAction.Migrate(legacy)
        } else {
            // Something is stored but it is not a session: drop it so the user is
            // offered a sign-in rather than seeing a broken connected state.
            TraktStorageAction.Discard
        }
    }

    /**
     * True when [value] is a Trakt session payload.
     *
     * Checked structurally rather than by trusting the blob: the shape the previous
     * build wrote is a JSON object carrying an access token. A value that merely
     * happens to be JSON but is not a session is not migrated.
     */
    fun isSessionPayload(value: String): Boolean {
        val trimmed = value.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val obj = Json.parseToJsonElement(trimmed) as? JsonObject ?: return@runCatching false
            obj["accessToken"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
        }.getOrDefault(false)
    }
}

/**
 * Encrypted, per-profile storage for the Trakt account session.
 *
 * The session contains the OAuth access token, the single-use refresh token and
 * the username, so it is bearer-equivalent material: anyone holding it can act as
 * the signed-in account. It used to live in plaintext (`SharedPreferences` on
 * Android, `NSUserDefaults` on iOS) while AniList, MDBList, WeTrakr and
 * PublicMetaDB already used the platform keystore, so Trakt was the last provider
 * to be brought in line.
 *
 * Storage keys keep the historical, profile-scoped form
 * (`trakt_auth_payload_<profileId>`) so `ProfileScopedKey` and
 * `PlatformLocalAccountDataCleaner` keep working unchanged:
 *
 * - Android binds the ciphertext to the key name as GCM additional authenticated
 *   data, so a value copied to another profile's key fails to decrypt rather than
 *   silently resolving as that profile's session.
 * - iOS stores one Keychain item per profile key, account = the key name.
 */
internal expect object TraktAuthStorage {
    /**
     * Reads the session for [profileId], migrating a plaintext session to encrypted
     * storage when one is found.
     *
     * Must never lose a session: if the encrypted write fails the previously stored
     * session is returned instead of null, and the plaintext copy is left in place
     * so a later read can retry.
     */
    fun read(profileId: Int): TraktPayloadRead

    /**
     * Saves the session. Returns true only when the value is durably stored
     * encrypted; a false result means the caller is still signed in for this
     * launch but the session may not survive a restart.
     */
    fun write(profileId: Int, payload: String): Boolean

    /** Removes every trace of [profileId]'s session: encrypted and legacy plaintext. */
    fun removeProfile(profileId: Int)

    /** Removes the whole Trakt auth store (all profiles). */
    fun clear()
}
