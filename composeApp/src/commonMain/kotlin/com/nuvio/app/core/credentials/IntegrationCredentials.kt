package com.nuvio.app.core.credentials

import com.nuvio.app.core.build.IntegrationCredentialBuildConfig
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException

/**
 * Platform storage for user-entered developer credentials.
 *
 * Developer credentials (a Trakt client id, an MDBList API key, an AniList
 * client id, …) are different from the OAuth tokens an integration stores after
 * a user signs in: they identify the *build* to the provider and are needed
 * before any account can be connected. They therefore live in their own store,
 * keyed by [CredentialKey], and never share a file with per-profile token
 * storage.
 *
 * Implementations must encrypt at rest and must never log the values:
 * - Android: AES/GCM key in the AndroidKeyStore, ciphertext in SharedPreferences.
 * - iOS: Keychain items (`kSecClassGenericPassword`).
 */
internal expect object IntegrationCredentialStorage {
    /** Returns the stored value for [key], or null when nothing was saved. */
    fun read(key: CredentialKey): String?

    /** Persists [value]. An empty value is treated as "remove". */
    fun write(key: CredentialKey, value: String)

    /** Removes one stored value. */
    fun remove(key: CredentialKey)

    /** Removes every stored developer credential (a full reset). */
    fun clear()
}

/** Every developer credential StreamBridge can hold. */
internal enum class CredentialKey(
    /** Stable storage id. Never rename a shipped value. */
    val storageId: String,
    /** Which integration the credential belongs to. */
    val integration: IntegrationId,
    /** Human-readable field name used in Settings. */
    val displayName: String,
    /**
     * True for values that must be treated as secrets in the UI (masked input,
     * never shown in full, never echoed) and in logs. A public OAuth client id
     * is not a secret: it travels in the authorization URL by design.
     */
    val isSecret: Boolean,
    /**
     * True when the provider will refuse to work without this value. Every
     * provider here needs at least a client id or API key.
     */
    val isRequiredForConnect: Boolean = true,
    /**
     * Hint shown under the field: where the value comes from. Kept short; the
     * full walkthrough lives in docs/INTEGRATION_CREDENTIAL_SETUP.md.
     */
    val sourceHint: String,
) {
    TRAKT_CLIENT_ID(
        storageId = "trakt_client_id",
        integration = IntegrationId.TRAKT,
        displayName = "Trakt Client ID",
        isSecret = false,
        sourceHint = "developer.trakt.tv → My Apps → Client ID",
    ),
    TRAKT_CLIENT_SECRET(
        storageId = "trakt_client_secret",
        integration = IntegrationId.TRAKT,
        displayName = "Trakt Client Secret",
        isSecret = true,
        isRequiredForConnect = false,
        sourceHint = "Only for apps registered before 1 Oct 2026. New apps get none.",
    ),
    TRAKT_REDIRECT_URI(
        storageId = "trakt_redirect_uri",
        integration = IntegrationId.TRAKT,
        displayName = "Trakt Redirect URI",
        isSecret = false,
        isRequiredForConnect = false,
        sourceHint = "Must match the app registration exactly. Default http://localhost",
    ),
    MDBLIST_CLIENT_ID(
        storageId = "mdblist_client_id",
        integration = IntegrationId.MDBLIST,
        displayName = "MDBList Client ID",
        isSecret = false,
        sourceHint = "mdblist.com → Preferences → API access (OAuth device client id)",
    ),
    MDBLIST_API_KEY(
        storageId = "mdblist_api_key",
        integration = IntegrationId.MDBLIST,
        displayName = "MDBList API Key",
        isSecret = true,
        isRequiredForConnect = false,
        sourceHint = "mdblist.com → Preferences → API access key. For rating lookups.",
    ),
    ANILIST_CLIENT_ID(
        storageId = "anilist_client_id",
        integration = IntegrationId.ANILIST,
        displayName = "AniList Client ID",
        isSecret = false,
        sourceHint = "anilist.co/settings/developer → Create New Client (numeric id)",
    ),
    ANILIST_CLIENT_SECRET(
        storageId = "anilist_client_secret",
        integration = IntegrationId.ANILIST,
        displayName = "AniList Client Secret",
        isSecret = true,
        isRequiredForConnect = false,
        sourceHint = "Not used by the native sign-in and optional. Do not paste one into a shipped build.",
    ),
    WETRAKR_CLIENT_ID(
        storageId = "wetrakr_client_id",
        integration = IntegrationId.WETRAKR,
        displayName = "WeTrakr Client ID",
        isSecret = false,
        sourceHint = "WeTrakr developer registration (device authorization)",
    ),
    WETRAKR_API_KEY(
        storageId = "wetrakr_api_key",
        integration = IntegrationId.WETRAKR,
        displayName = "WeTrakr API Key",
        isSecret = true,
        isRequiredForConnect = false,
        sourceHint = "Sent as the wetrakr-api-key header. Optional if the client id is set.",
    ),
    SIMKL_CLIENT_ID(
        storageId = "simkl_client_id",
        integration = IntegrationId.SIMKL,
        displayName = "Simkl Client ID",
        isSecret = false,
        sourceHint = "simkl.com → Settings → API apps → Client ID",
    ),
    ;

    companion object {
        fun forIntegration(integration: IntegrationId): List<CredentialKey> =
            entries.filter { it.integration == integration }

        fun fromStorageId(storageId: String): CredentialKey? =
            entries.firstOrNull { it.storageId == storageId }
    }
}

/** The integrations whose developer credentials StreamBridge can manage at runtime. */
internal enum class IntegrationId(
    val displayName: String,
    /** Where an application or API key is created. Shown in Settings as the "get credentials" link. */
    val registrationUrl: String,
    /**
     * True when the integration signs a *user account* in through OAuth. False
     * for integrations that only need a key for metadata or ratings.
     */
    val hasUserAccount: Boolean,
) {
    TRAKT(
        displayName = "Trakt",
        registrationUrl = "https://developer.trakt.tv/",
        hasUserAccount = true,
    ),
    SIMKL(
        displayName = "Simkl",
        registrationUrl = "https://simkl.com/settings/developer/",
        hasUserAccount = true,
    ),
    MDBLIST(
        displayName = "MDBList",
        registrationUrl = "https://mdblist.com/preferences/",
        hasUserAccount = true,
    ),
    ANILIST(
        displayName = "AniList",
        registrationUrl = "https://anilist.co/settings/developer",
        hasUserAccount = true,
    ),
    WETRAKR(
        displayName = "WeTrakr",
        registrationUrl = "https://wetrakr.com",
        hasUserAccount = true,
    ),
}

/**
 * Where the effective value of a credential came from.
 *
 * This is the distinction the Settings screen has to make visible: a value that
 * was never supplied, one that was compiled in from GitHub Secrets, and one the
 * user typed on this device are three different situations.
 */
internal enum class CredentialSource {
    /** Nothing was supplied anywhere. */
    MISSING,

    /** Compiled in by the release build (GitHub Secrets → local.properties → generated config). */
    BUILD_CONFIGURED,

    /** Entered by the user on this device and stored encrypted. */
    USER_CONFIGURED,
}

/** Effective value plus its provenance, for one credential key. */
internal data class CredentialResolution(
    val key: CredentialKey,
    val value: String,
    val source: CredentialSource,
) {
    val isPresent: Boolean get() = value.isNotBlank()
}

/**
 * Rules for resolving a credential, kept pure so they are unit-testable.
 *
 * Precedence is **user-configured over build-configured**: a user who types a
 * client id on the device is trying to replace the compiled-in one, and CI
 * credentials for a fork should never override a deliberate local choice. The
 * reverse (build wins) would make the Settings field appear to do nothing.
 */
internal object CredentialResolutionPolicy {

    fun resolve(
        key: CredentialKey,
        buildValue: String?,
        userValue: String?,
        isConfigured: (String?) -> Boolean = { !it.isNullOrBlank() },
    ): CredentialResolution {
        val stored = userValue?.trim().orEmpty()
        if (isConfigured(stored)) {
            return CredentialResolution(key, stored, CredentialSource.USER_CONFIGURED)
        }
        val compiled = buildValue?.trim().orEmpty()
        if (isConfigured(compiled)) {
            return CredentialResolution(key, compiled, CredentialSource.BUILD_CONFIGURED)
        }
        return CredentialResolution(key, "", CredentialSource.MISSING)
    }
}

/**
 * In-memory index of user-entered credentials, loaded from
 * [IntegrationCredentialStorage] once and kept in sync with every write.
 *
 * Reads are synchronous: the values are needed by HTTP client construction on
 * the calling thread (headers, OAuth URLs) and the backing stores are small.
 */
internal object IntegrationCredentials {
    private val lock = SynchronizedObject()
    private var loaded = false
    private val values = mutableMapOf<CredentialKey, String>()

    /** Build-time values, mirrored from the generated config by [registerBuildValue]. */
    private val buildValues = mutableMapOf<CredentialKey, String>()

    /**
     * Copies the generated build-time credential map into the resolver.
     *
     * Called once from platform startup. Safe to call more than once: it only
     * replaces the mirrored build values.
     */
    fun registerBuildConfig() {
        for (key in CredentialKey.entries) {
            registerBuildValue(key, IntegrationCredentialBuildConfig.values[key.storageId])
        }
    }

    fun registerBuildValue(key: CredentialKey, value: String?) {
        synchronized(lock) {
            if (value.isNullOrBlank()) {
                buildValues.remove(key)
            } else {
                buildValues[key] = value.trim()
            }
        }
    }

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            for (key in CredentialKey.entries) {
                val stored = runCatching { IntegrationCredentialStorage.read(key) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                    ?.trim()
                    .orEmpty()
                if (stored.isNotEmpty()) values[key] = stored
            }
            loaded = true
        }
    }

    fun resolve(key: CredentialKey): CredentialResolution {
        ensureLoaded()
        // Read both maps inside one lock so a concurrent save cannot produce a
        // mixed pair (new user value against an old build value).
        val snapshot = synchronized(lock) { values[key] to buildValues[key] }
        return CredentialResolutionPolicy.resolve(key, snapshot.second, snapshot.first)
    }

    fun value(key: CredentialKey): String = resolve(key).value

    /** True when the credential has an effective value (user or build). */
    fun isConfigured(key: CredentialKey): Boolean = resolve(key).isPresent

    /**
     * Saves a user-entered value. Passing a blank value removes the override,
     * which lets the user fall back to the build configuration.
     */
    fun save(key: CredentialKey, value: String) {
        ensureLoaded()
        val trimmed = value.trim()
        synchronized(lock) {
            if (trimmed.isEmpty()) {
                values.remove(key)
            } else {
                values[key] = trimmed
            }
        }
        if (trimmed.isEmpty()) {
            IntegrationCredentialStorage.remove(key)
        } else {
            IntegrationCredentialStorage.write(key, trimmed)
        }
    }

    /** Removes the user override for [key]; a build-provided value still applies. */
    fun reset(key: CredentialKey) = save(key, "")

    /** Removes every user override for [integration]. */
    fun resetIntegration(integration: IntegrationId) {
        CredentialKey.forIntegration(integration).forEach(::reset)
    }

    fun source(key: CredentialKey): CredentialSource = resolve(key).source

    /**
     * Presence-only report for diagnostics. Never includes a value, so it is
     * safe for logs and CI output.
     */
    fun presenceReport(): String = CredentialKey.entries.joinToString(" ") { key ->
        "${key.storageId}=${source(key).name}"
    }
}
