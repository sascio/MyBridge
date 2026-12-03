package com.nuvio.app.features.settings

import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.CredentialSource
import com.nuvio.app.core.credentials.CredentialTestResult
import com.nuvio.app.core.credentials.IntegrationConnectionTester
import com.nuvio.app.core.credentials.IntegrationCredentials
import com.nuvio.app.core.credentials.IntegrationId
import com.nuvio.app.core.credentials.IntegrationState
import com.nuvio.app.core.credentials.IntegrationStatus
import com.nuvio.app.features.anilist.AniListTracker
import com.nuvio.app.features.mdblist.MdbListTracker
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.wetrakr.WeTrakrTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Aggregates the five credential-managed integrations into one observable state
 * for Settings.
 *
 * The repository is deliberately thin: it reads [IntegrationCredentials] for the
 * developer-credential half and each provider's own auth object for the
 * account half, and never stores credentials itself. "Connected" always comes
 * from the provider, never from the presence of a key.
 */
internal object IntegrationCredentialsRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(IntegrationCredentialsUiState())
    val state: StateFlow<IntegrationCredentialsUiState> = _state.asStateFlow()

    /** Result of this session's explicit tests, keyed by integration. */
    private val testResults = mutableMapOf<IntegrationId, CredentialTestResult>()
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        refresh()
    }

    /** Recomputes the snapshot from the current credential and auth state. */
    fun refresh() {
        val statuses = IntegrationId.entries.map { integration ->
            val credentials = CredentialKey.forIntegration(integration).map(IntegrationCredentials::resolve)
            val account = accountState(integration)
            IntegrationStatus(
                integration = integration,
                credentials = credentials,
                hasUserAccount = integration.hasUserAccount,
                accountConnected = account.connected,
                accountLabel = account.label,
                accountExpired = account.expired,
                test = testResults[integration],
            )
        }
        _state.value = IntegrationCredentialsUiState(
            statuses = statuses.associateBy { it.integration },
        )
    }

    fun save(key: CredentialKey, value: String) {
        IntegrationCredentials.save(key, value)
        testResults.remove(key.integration)
        refresh()
    }

    fun reset(key: CredentialKey) {
        IntegrationCredentials.reset(key)
        testResults.remove(key.integration)
        refresh()
    }

    fun resetIntegration(integration: IntegrationId) {
        IntegrationCredentials.resetIntegration(integration)
        testResults.remove(integration)
        refresh()
    }

    /**
     * Runs the explicit connection test for [integration].
     *
     * Every branch is a real request or an honest "cannot run"; there is no
     * synthesized success. Results are per-session only: a test proves the
     * credential worked at a point in time, not forever.
     */
    fun test(integration: IntegrationId, onResult: ((CredentialTestResult) -> Unit)? = null) {
        ensureLoaded()
        refresh()
        val status = _state.value.status(integration) ?: return
        scope.launch {
            val result = when {
                !status.credentialsConfigured -> CredentialTestResult(
                    success = false,
                    message = "Add the required credentials first.",
                    skipped = true,
                )

                else -> when (integration) {
                    IntegrationId.TRAKT -> IntegrationConnectionTester.testTrakt(
                        IntegrationCredentials.value(CredentialKey.TRAKT_CLIENT_ID),
                    )

                    IntegrationId.SIMKL -> IntegrationConnectionTester.testSimkl(
                        IntegrationCredentials.value(CredentialKey.SIMKL_CLIENT_ID),
                    )

                    IntegrationId.MDBLIST -> {
                        val apiKey = IntegrationCredentials.value(CredentialKey.MDBLIST_API_KEY)
                        if (apiKey.isNotBlank()) {
                            IntegrationConnectionTester.testMdbListApiKey(apiKey)
                        } else {
                            IntegrationConnectionTester.testMdbListClient(
                                IntegrationCredentials.value(CredentialKey.MDBLIST_CLIENT_ID),
                            )
                        }
                    }

                    IntegrationId.ANILIST -> IntegrationConnectionTester.testAniList(
                        IntegrationCredentials.value(CredentialKey.ANILIST_CLIENT_ID),
                    )

                    IntegrationId.WETRAKR -> IntegrationConnectionTester.testWeTrakr(
                        clientId = IntegrationCredentials.value(CredentialKey.WETRAKR_CLIENT_ID),
                        apiKey = IntegrationCredentials.value(CredentialKey.WETRAKR_API_KEY),
                    )
                }
            }
            testResults[integration] = result
            refresh()
            onResult?.invoke(result)
        }
    }

    /** Human-readable summary used by diagnostics; contains no credential values. */
    fun diagnosticsSummary(): String = _state.value.statuses.values.joinToString("; ") { status ->
        "${status.integration.displayName}: state=${status.state.name} " +
            "credentials=${status.credentials.joinToString(",") { "${it.key.storageId}:${it.source.name}" }}"
    }

    private data class AccountState(
        val connected: Boolean,
        val expired: Boolean,
        val label: String?,
    )

    private fun accountState(integration: IntegrationId): AccountState = runCatching {
        when (integration) {
            IntegrationId.TRAKT -> {
                val ui = TraktAuthRepository.snapshot()
                AccountState(
                    connected = ui.mode == com.nuvio.app.features.trakt.TraktConnectionMode.CONNECTED,
                    expired = false,
                    label = ui.username,
                )
            }

            IntegrationId.SIMKL -> {
                val ui = SimklAuthRepository.snapshot()
                AccountState(
                    connected = ui.mode == com.nuvio.app.features.simkl.SimklConnectionMode.CONNECTED,
                    expired = ui.error == com.nuvio.app.features.simkl.SimklAuthError.AUTHORIZATION_EXPIRED,
                    label = ui.username,
                )
            }

            IntegrationId.MDBLIST -> {
                val auth = MdbListTracker.store.state.value
                AccountState(
                    connected = auth.isAuthenticated,
                    expired = auth.error in setOf(
                        com.nuvio.app.features.mdblist.MdbListAuthError.AUTHORIZATION_REVOKED,
                        com.nuvio.app.features.mdblist.MdbListAuthError.CODE_EXPIRED,
                    ),
                    label = auth.user?.username,
                )
            }

            IntegrationId.ANILIST -> {
                val auth = AniListTracker.store.state.value
                AccountState(
                    connected = auth.isAuthenticated,
                    expired = auth.error in setOf(
                        com.nuvio.app.features.anilist.AniListAuthError.AUTHORIZATION_EXPIRED,
                        com.nuvio.app.features.anilist.AniListAuthError.AUTHORIZATION_REVOKED,
                    ),
                    label = auth.viewer?.name,
                )
            }

            IntegrationId.WETRAKR -> {
                val auth = WeTrakrTracker.store.state.value
                AccountState(
                    connected = auth.isAuthenticated,
                    expired = auth.error in setOf(
                        com.nuvio.app.features.wetrakr.WeTrakrAuthError.AUTHORIZATION_REVOKED,
                        com.nuvio.app.features.wetrakr.WeTrakrAuthError.CODE_EXPIRED,
                    ),
                    label = auth.user?.username,
                )
            }
        }
    }.onFailure {
        if (it is CancellationException) throw it
    }.getOrDefault(AccountState(connected = false, expired = false, label = null))
}

/** Snapshot rendered by the credentials section in Settings. */
internal data class IntegrationCredentialsUiState(
    val statuses: Map<IntegrationId, IntegrationStatus> = emptyMap(),
) {
    fun status(integration: IntegrationId): IntegrationStatus? = statuses[integration]

    val integrations: List<IntegrationStatus>
        get() = IntegrationId.entries.mapNotNull { statuses[it] }

    /** Number of integrations whose required credentials are all present. */
    val configuredCount: Int
        get() = integrations.count { it.credentialsConfigured }

    /** Number of integrations with a live user account session. */
    val connectedCount: Int
        get() = integrations.count { it.accountConnected }
}

/** True when a credential was supplied by the build rather than typed on this device. */
internal fun IntegrationStatus.credentialSourceLabel(key: CredentialKey): String =
    when (credentials.firstOrNull { it.key == key }?.source) {
        CredentialSource.BUILD_CONFIGURED -> "From build"
        CredentialSource.USER_CONFIGURED -> "Saved on this device"
        CredentialSource.MISSING, null -> "Not set"
    }

/** Short state label for the integration card. */
internal fun IntegrationState.label(): String = when (this) {
    IntegrationState.MISSING_CREDENTIALS -> "Needs credentials"
    IntegrationState.CREDENTIALS_ONLY -> "Credentials saved · not connected"
    IntegrationState.READY -> "Ready"
    IntegrationState.CONNECTED -> "Connected"
    IntegrationState.ACCOUNT_EXPIRED -> "Sign-in expired"
    IntegrationState.TEST_FAILED -> "Test failed"
}
