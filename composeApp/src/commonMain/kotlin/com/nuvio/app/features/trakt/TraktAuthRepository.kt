package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.createPkceMaterial
import com.nuvio.app.core.auth.oauthStateMatches
import com.nuvio.app.core.build.RuntimeCredentials
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.runBlocking

object TraktAuthRepository : TrackingAuthProvider {
    /**
     * Data API host. Every non-OAuth call (sync, progress, library, search) uses
     * this host; Trakt moved only the OAuth routes to auth.trakt.tv, see
     * [TraktOAuthContract].
     */
    private const val BASE_URL = TraktOAuthContract.DATA_API_BASE_URL
    internal const val ACTIVATE_URL = TraktOAuthContract.ACTIVATE_URL
    private const val API_VERSION = "2"
    private const val DEVICE_CODE_PREFIX = "device:"
    private const val DEVICE_CODE_SEPARATOR = "|"
    private const val DEFAULT_DEVICE_POLL_INTERVAL_SECONDS = 5
    private const val DEFAULT_DEVICE_EXPIRES_IN_SECONDS = 600
    private const val AUTH_METHOD_PAYLOAD_KEY = "authentication_method"

    private val log = Logger.withTag("TraktAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()

    private val _uiState = MutableStateFlow(TraktAuthUiState(credentialsConfigured = hasRequiredCredentials()))
    val uiState: StateFlow<TraktAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.TRAKT,
        displayName = "Trakt",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.COMMENTS,
            TrackingCapability.RECOMMENDATIONS,
            TrackingCapability.RATINGS,
        ),
    )

    init {
        TrackingProviderRegistry.register(this)
    }

    private var hasLoaded = false
    private var currentProfileId: Int = 1
    private var profileGeneration: Long = 0L
    private var authState = TraktAuthState()
    private var authenticationMethod = TraktAuthenticationMethod.BROWSER_REDIRECT
    private var devicePollingJob: Job? = null

    override fun ensureLoaded() {
        ensureLoaded(ProfileRepository.activeProfileId)
    }

    override fun onProfileChanged() {
        onProfileChanged(ProfileRepository.activeProfileId)
    }

    fun ensureLoaded(profileId: Int) {
        if (hasLoaded && currentProfileId == profileId) return
        loadFromDisk(profileId)
    }

    fun onProfileChanged(profileId: Int) {
        loadFromDisk(profileId)
    }

    override fun clearLocalState() {
        devicePollingJob?.cancel()
        devicePollingJob = null
        hasLoaded = false
        currentProfileId = 1
        profileGeneration += 1L
        authState = TraktAuthState()
        authenticationMethod = TraktAuthenticationMethod.BROWSER_REDIRECT
        publish()
    }

    override fun removeStoredProfile(profileId: Int) {
        TraktAuthStorage.removeProfile(profileId)
    }

    fun snapshot(profileId: Int = ProfileRepository.activeProfileId): TraktAuthUiState {
        ensureLoaded(profileId)
        return _uiState.value
    }

    /**
     * Only the client id is required.
     *
     * Trakt issues no client secret to applications created since 2026-10-01
     * (`trakt/trakt-api#974`); those sign in with PKCE, and a secret from an
     * older registration is optional and deprecated. A blank id is the only
     * genuinely unusable state, so an unconfigured install reports missing
     * credentials while a PKCE-only install connects normally.
     */
    fun hasRequiredCredentials(): Boolean = RuntimeCredentials.isConfigured(TraktConfig.CLIENT_ID)

    /**
     * How this build is configured to sign in: PKCE-only, legacy secret, or nothing.
     *
     * Internal because [TraktCredentialMode] describes this app's own
     * configuration, not a platform contract: `TraktAuthRepository` is public
     * only because it implements [TrackingAuthProvider].
     */
    internal fun credentialMode(): TraktCredentialMode = traktCredentialMode(
        clientId = TraktConfig.CLIENT_ID,
        clientSecret = TraktConfig.CLIENT_SECRET,
        configured = RuntimeCredentials::isConfigured,
    )

    /** True when a secret from a pre-2026-10 app is configured and still sent. */
    fun hasLegacyClientSecret(): Boolean = RuntimeCredentials.isConfigured(TraktConfig.CLIENT_SECRET)

    internal fun selectedAuthenticationMethod(profileId: Int = ProfileRepository.activeProfileId): TraktAuthenticationMethod {
        ensureLoaded(profileId)
        return authenticationMethod
    }

    internal fun setAuthenticationMethod(
        method: TraktAuthenticationMethod,
        profileId: Int = ProfileRepository.activeProfileId,
    ) {
        ensureLoaded(profileId)
        if (authenticationMethod == method) return

        devicePollingJob?.cancel()
        devicePollingJob = null
        authenticationMethod = method
        clearPendingAuthorization()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = null,
            errorMessage = null,
        )
    }

    fun onConnectRequested(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (!hasRequiredCredentials()) {
            publish(errorMessage = localizedString(Res.string.trakt_missing_credentials))
            return null
        }

        devicePollingJob?.cancel()
        clearPendingAuthorization()

        return when (authenticationMethod) {
            TraktAuthenticationMethod.BROWSER_REDIRECT -> {
                // One material pair per sign-in: the state that comes back is
                // matched against this value and the verifier that completes the
                // token exchange is the one whose challenge was sent.
                val material = createPkceMaterial(TraktPkceCrypto)
                authState = authState.copy(
                    pendingAuthorizationState = material.state,
                    pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
                    pendingCodeVerifier = material.verifier,
                )
                persist(profileId)
                publish(
                    statusMessage = localizedString(Res.string.trakt_complete_sign_in_browser),
                    errorMessage = null,
                )
                buildAuthorizationUrl(material.state)
            }

            TraktAuthenticationMethod.DEVICE_CODE -> {
                publish(
                    isLoading = true,
                    statusMessage = localizedString(Res.string.trakt_device_request_code),
                    errorMessage = null,
                )
                scope.launch {
                    startDeviceAuthorization(profileId)
                }
                null
            }
        }
    }

    fun pendingAuthorizationUrl(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (!hasRequiredCredentials()) return null
        val pendingState = authState.pendingAuthorizationState ?: return null
        if (pendingState.startsWith(DEVICE_CODE_PREFIX)) return ACTIVATE_URL
        return buildAuthorizationUrl(pendingState)
    }

    internal fun pendingDeviceUserCode(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        return pendingDeviceAuthorization()?.userCode
    }

    fun onCancelAuthorization(profileId: Int = ProfileRepository.activeProfileId) {
        ensureLoaded(profileId)
        devicePollingJob?.cancel()
        devicePollingJob = null
        clearPendingAuthorization()
        persist(profileId)
        publish(statusMessage = null, errorMessage = null, isLoading = false)
    }

    fun onCancelDeviceFlow(profileId: Int = ProfileRepository.activeProfileId) {
        onCancelAuthorization(profileId)
    }

    fun onAuthLaunchFailed(reason: String) {
        publish(errorMessage = reason)
    }

    fun onAuthCallbackReceived(callbackUrl: String) {
        val profileId = ProfileRepository.activeProfileId
        ensureLoaded(profileId)
        if (!hasRequiredCredentials() || !pendingDeviceCode().isNullOrBlank()) return
        if (!callbackUrl.startsWith("${TraktConfig.REDIRECT_URI}?", ignoreCase = true) &&
            !callbackUrl.equals(TraktConfig.REDIRECT_URI, ignoreCase = true)
        ) {
            return
        }

        scope.launch {
            completeAuthorizationFromCallback(callbackUrl, profileId)
        }
    }

    override fun handleAuthCallback(url: String): Boolean {
        if (!isTraktAuthCallback(url)) return false
        onAuthCallbackReceived(url)
        return true
    }

    private fun isTraktAuthCallback(url: String): Boolean =
        url == TraktConfig.REDIRECT_URI || url.startsWith("${TraktConfig.REDIRECT_URI}?")

    suspend fun authorizedHeaders(profileId: Int = currentProfileId): Map<String, String>? {
        ensureLoaded(profileId)
        if (!authState.isAuthenticated) return null

        val hasValidToken = refreshTokenIfNeeded(force = false, profileId = profileId)
        if (!hasValidToken) return null

        val accessToken = authState.accessToken?.trim().orEmpty()
        if (accessToken.isBlank()) return null

        return mapOf(
            "trakt-api-version" to API_VERSION,
            "trakt-api-key" to TraktConfig.CLIENT_ID,
            "Authorization" to "Bearer $accessToken",
        )
    }

    suspend fun refreshUserSettings(profileId: Int = currentProfileId): String? {
        ensureLoaded(profileId)
        val headers = authorizedHeaders(profileId) ?: return null
        val response = runCatching {
            httpGetTextWithHeaders(
                url = "$BASE_URL/users/settings",
                headers = headers,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to fetch Trakt user settings: ${error.message}" }
        }.getOrNull() ?: return null

        val parsed = runCatching {
            json.decodeFromString<TraktUserSettingsResponse>(response)
        }.getOrNull() ?: return null

        authState = authState.copy(
            username = parsed.user?.username,
            userSlug = parsed.user?.ids?.slug,
        )
        persist(profileId)
        publish()
        return authState.username
    }

    fun onDisconnectRequested(profileId: Int = currentProfileId) {
        ensureLoaded(profileId)
        scope.launch {
            disconnect(profileId)
        }
    }

    private suspend fun startDeviceAuthorization(profileId: Int = currentProfileId) {
        val requestBody = TraktDeviceCodeBody(clientId = TraktConfig.CLIENT_ID).toJson()

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = "${TraktOAuthContract.AUTH_BASE_URL}/oauth/device/code",
                body = requestBody,
                headers = emptyMap(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to request Trakt device code: ${error.message}" }
        }.getOrNull()

        val parsed = response?.let { payload ->
            runCatching { json.decodeFromString<TraktDeviceCodeResponse>(payload) }.getOrNull()
        }

        if (parsed == null || parsed.deviceCode.isBlank() || parsed.userCode.isBlank()) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_device_start_failed),
            )
            return
        }

        authState = authState.copy(
            pendingAuthorizationState = buildPendingDeviceAuthorizationState(parsed.deviceCode, parsed.userCode),
            pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
        )
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = buildDeviceAuthorizationMessage(parsed),
            errorMessage = null,
        )
        startDeviceTokenPolling(
            deviceCode = parsed.deviceCode,
            intervalSeconds = parsed.interval,
            expiresInSeconds = parsed.expiresIn,
            profileId = profileId,
        )
    }

    private fun startDeviceTokenPolling(
        deviceCode: String,
        intervalSeconds: Int?,
        expiresInSeconds: Int?,
        profileId: Int = currentProfileId,
    ) {
        devicePollingJob?.cancel()
        devicePollingJob = scope.launch {
            val pollIntervalSeconds = intervalSeconds
                ?.coerceAtLeast(DEFAULT_DEVICE_POLL_INTERVAL_SECONDS)
                ?: DEFAULT_DEVICE_POLL_INTERVAL_SECONDS
            val expiresInMillis = (expiresInSeconds
                ?.coerceAtLeast(pollIntervalSeconds)
                ?: DEFAULT_DEVICE_EXPIRES_IN_SECONDS) * 1_000L
            val startedAtMillis = TraktPlatformClock.nowEpochMs()

            while (pendingDeviceCode() == deviceCode &&
                TraktPlatformClock.nowEpochMs() - startedAtMillis < expiresInMillis
            ) {
                delay(pollIntervalSeconds * 1_000L)
                val completed = pollDeviceToken(deviceCode, profileId)
                if (completed) return@launch
            }

            if (pendingDeviceCode() == deviceCode) {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = null,
                    errorMessage = localizedString(Res.string.trakt_device_code_expired),
                )
            }
        }
    }

    private suspend fun pollDeviceToken(deviceCode: String, profileId: Int = currentProfileId): Boolean {
        val body = TraktDeviceTokenBody(
            deviceCode = deviceCode,
            clientId = TraktConfig.CLIENT_ID,
            clientSecret = TraktConfig.CLIENT_SECRET.takeIf { hasLegacyClientSecret() },
        ).toJson()

        // Trakt's device token endpoint signals flow state through the HTTP status
        // code (400 pending, 404 invalid, 409 already used, 410 expired, 418 denied,
        // 429 slow down). It must therefore be issued with the raw helper that exposes
        // the status: httpPostJsonWithHeaders throws on every non-2xx, which collapsed
        // "denied" and "expired" into an indistinguishable failure and left the user
        // polling a dead code until the local timeout elapsed.
        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "${TraktOAuthContract.AUTH_BASE_URL}/oauth/device/token",
                body = body,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                ),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.d { "Trakt device token poll transport failure: ${error.message}" }
        }.getOrNull() ?: return false

        when (traktDevicePollAction(response.status)) {
            TraktDevicePollAction.PENDING -> return false
            TraktDevicePollAction.SLOW_DOWN -> {
                // Back off one extra interval; the loop supplies the base delay.
                delay(DEFAULT_DEVICE_POLL_INTERVAL_SECONDS * 1_000L)
                return false
            }

            TraktDevicePollAction.DENIED -> {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = null,
                    errorMessage = localizedString(Res.string.trakt_authorization_denied),
                )
                return true
            }

            TraktDevicePollAction.EXPIRED -> {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = null,
                    errorMessage = localizedString(Res.string.trakt_device_code_expired),
                )
                return true
            }

            TraktDevicePollAction.FAILED -> {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = null,
                    errorMessage = localizedString(Res.string.trakt_device_start_failed),
                )
                return true
            }

            TraktDevicePollAction.ACCEPT -> Unit
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response.body)
        }.getOrNull() ?: return false

        if (parsed.accessToken.isBlank()) return false

        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingCodeVerifier = null,
        )
        persist(profileId)
        refreshUserSettings(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_connected_status),
            errorMessage = null,
        )
        return true
    }

    private suspend fun completeAuthorizationFromCallback(callbackUrl: String, profileId: Int = currentProfileId) {
        publish(isLoading = true, errorMessage = null)

        val params = parseTraktAuthCallback(callbackUrl)

        if (!params.error.isNullOrBlank()) {
            val errorDescription = params.errorDescription
                ?: localizedString(Res.string.trakt_authorization_denied)
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = errorDescription,
            )
            return
        }

        val code = params.code?.trim().orEmpty()
        if (code.isBlank()) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                errorMessage = localizedString(Res.string.trakt_missing_auth_code),
            )
            return
        }

        // A code is only accepted for the attempt this app started. A missing,
        // malformed or mismatched state is a hard failure: it is either a stale
        // callback or an injected one, and both must not consume the pending
        // verifier.
        val expectedState = authState.pendingAuthorizationState
        if (!oauthStateMatches(expectedState, params.state)) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_invalid_callback_state),
            )
            return
        }

        val verifier = authState.pendingCodeVerifier?.takeIf { it.isNotBlank() }
        if (verifier == null) {
            // The payload lost its verifier (an older build wrote the pending
            // state). Trakt cannot exchange the code without it, so fail with the
            // actionable message instead of sending a request that must fail.
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_missing_code_verifier),
            )
            return
        }

        exchangeAuthorizationCode(code, verifier, profileId)
    }

    private suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
        profileId: Int = currentProfileId,
    ) {
        val body = TraktAuthorizationCodeBody(
            code = code,
            clientId = TraktConfig.CLIENT_ID,
            clientSecret = TraktConfig.CLIENT_SECRET.takeIf { hasLegacyClientSecret() },
            redirectUri = TraktConfig.REDIRECT_URI,
            codeVerifier = codeVerifier,
        ).toJson()

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = TraktOAuthContract.TOKEN_URL,
                body = body,
                headers = mapOf("Accept" to "application/json"),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to exchange Trakt auth code: ${error.message}" }
        }.getOrNull()

        if (response == null) {
            clearPendingAuthorization()
            persist(profileId)
            publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_sign_in_complete_failed))
            return
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response)
        }.getOrNull()

        if (parsed == null || parsed.accessToken.isBlank()) {
            clearPendingAuthorization()
            persist(profileId)
            publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_invalid_token_response))
            return
        }

        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingCodeVerifier = null,
        )
        persist(profileId)
        TraktSyncRepository.clearCurrentProfile()
        TraktLibraryRepository.clearCurrentProfile()
        refreshUserSettings(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_connected_status),
            errorMessage = null,
        )
    }

    private suspend fun disconnect(profileId: Int = currentProfileId) {
        publish(isLoading = true, errorMessage = null)

        val token = authState.accessToken?.takeIf { it.isNotBlank() }
        if (!token.isNullOrBlank() && hasRequiredCredentials()) {
            val body = traktOAuthJsonBody(
                listOf(
                    "token" to token,
                    "client_id" to TraktConfig.CLIENT_ID,
                    "client_secret" to TraktConfig.CLIENT_SECRET.takeIf { hasLegacyClientSecret() },
                ),
            )
            runCatching {
                httpPostJsonWithHeaders(
                    url = TraktOAuthContract.REVOKE_URL,
                    body = body,
                    headers = mapOf("Accept" to "application/json"),
                )
            }.onFailure { error ->
                if (error is CancellationException) throw error
                log.w { "Failed to revoke Trakt token: ${error.message}" }
            }
        }

        authState = TraktAuthState()
        persist(profileId)
        TraktSyncRepository.clearCurrentProfile()
        TraktLibraryRepository.clearCurrentProfile()
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_disconnected_status),
            errorMessage = null,
        )
    }

    private suspend fun refreshTokenIfNeeded(force: Boolean, profileId: Int = currentProfileId): Boolean = refreshMutex.withLock {
        if (!hasRequiredCredentials()) return@withLock false
        val refreshToken = authState.refreshToken?.takeIf { it.isNotBlank() }
            ?: return@withLock false

        if (!force && !isTokenExpiredOrExpiring(authState)) {
            return@withLock true
        }

        // Refresh tokens are single-use: Trakt rotates them and rejects a replay,
        // so the rotated token must be persisted before anything else uses it.
        val body = TraktRefreshTokenBody(
            refreshToken = refreshToken,
            clientId = TraktConfig.CLIENT_ID,
            clientSecret = TraktConfig.CLIENT_SECRET.takeIf { hasLegacyClientSecret() },
            redirectUri = TraktConfig.REDIRECT_URI,
        ).toJson()

        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "${TraktOAuthContract.AUTH_BASE_URL}/oauth/token",
                body = body,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                ),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Trakt token refresh transport failure: ${error.message}" }
        }.getOrNull() ?: return@withLock false

        if (ProfileRepository.activeProfileId != profileId || authState.refreshToken != refreshToken) {
            return@withLock false
        }

        when (traktTokenRefreshResponseAction(response.status)) {
            TraktTokenRefreshResponseAction.INVALIDATE -> {
                log.w { "Trakt rejected the refresh token with HTTP 400; clearing local credentials" }
                invalidateCredentials(profileId)
                return@withLock false
            }

            TraktTokenRefreshResponseAction.TRANSIENT_FAILURE -> {
                log.w { "Trakt token refresh failed with HTTP ${response.status}" }
                return@withLock false
            }

            TraktTokenRefreshResponseAction.ACCEPT -> Unit
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response.body)
        }.getOrNull() ?: return@withLock false

        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
        )
        persist(profileId)
        publish()
        true
    }

    private fun invalidateCredentials(profileId: Int) {
        authState = TraktAuthState()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = null,
            errorMessage = localizedString(Res.string.trakt_authorization_expired_reconnect),
        )
    }

    private fun loadFromDisk(profileId: Int) {
        devicePollingJob?.cancel()
        devicePollingJob = null
        currentProfileId = profileId
        profileGeneration += 1L
        hasLoaded = true
        val read = TraktAuthStorage.read(profileId)
        if (read.origin == TraktPayloadOrigin.MIGRATION_DEFERRED) {
            // The session was read but could not be re-saved encrypted. It is used for
            // this launch and retried on the next one; never sign the user out for it.
            log.w { "Trakt session is still in the legacy plaintext store (profile $profileId); retrying next launch" }
        }
        val payload = read.payload.orEmpty().trim()
        authenticationMethod = readAuthenticationMethod(payload)
        authState = if (payload.isBlank()) {
            TraktAuthState()
        } else {
            runCatching { json.decodeFromString<TraktAuthState>(payload) }
                .getOrElse {
                    log.w { "Failed to parse Trakt auth payload: ${it.message}" }
                    TraktAuthState()
                }
        }
        publish(statusMessage = null, errorMessage = null)
        pendingDeviceCode()?.takeIf { hasRequiredCredentials() }?.let { deviceCode ->
            startDeviceTokenPolling(
                deviceCode = deviceCode,
                intervalSeconds = DEFAULT_DEVICE_POLL_INTERVAL_SECONDS,
                expiresInSeconds = DEFAULT_DEVICE_EXPIRES_IN_SECONDS,
                profileId = profileId,
            )
        }
    }

    private fun clearPendingAuthorization() {
        authState = authState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingCodeVerifier = null,
        )
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        statusMessage: String? = _uiState.value.statusMessage,
        errorMessage: String? = _uiState.value.errorMessage,
    ) {
        val tokenExpiresAtMillis = authState.createdAt
            ?.let { createdAtSeconds ->
                authState.expiresIn?.let { expiresInSeconds ->
                    (createdAtSeconds + expiresInSeconds) * 1_000L
                }
            }

        val configured = hasRequiredCredentials()
        val mode = traktConnectionMode(authState, configured)

        _isAuthenticated.value = mode == TraktConnectionMode.CONNECTED
        _uiState.value = TraktAuthUiState(
            mode = mode,
            credentialsConfigured = configured,
            isLoading = isLoading,
            username = authState.username,
            tokenExpiresAtMillis = tokenExpiresAtMillis,
            pendingAuthorizationStartedAtMillis = authState.pendingAuthorizationStartedAtMillis,
            statusMessage = statusMessage,
            errorMessage = errorMessage,
        )
    }

    private fun persist(profileId: Int = currentProfileId) {
        val authPayload = runCatching {
            val encodedState = json.encodeToString(authState)
            val stateObject = json.parseToJsonElement(encodedState).jsonObject
            val merged = buildJsonObject {
                stateObject.forEach { (key, value) ->
                    put(key, value)
                }
                put(AUTH_METHOD_PAYLOAD_KEY, JsonPrimitive(authenticationMethod.storageValue))
            }
            merged.toString()
        }.getOrElse {
            log.w { "Failed to persist Trakt auth method: ${it.message}" }
            json.encodeToString(authState)
        }
        if (!TraktAuthStorage.write(profileId, authPayload)) {
            // The session stays valid in memory for this launch; only persistence
            // failed. Say so instead of pretending the sign-in was saved.
            log.w { "Trakt session could not be saved to encrypted storage (profile $profileId)" }
        }
    }

    private fun readAuthenticationMethod(payload: String): TraktAuthenticationMethod {
        if (payload.isBlank()) return TraktAuthenticationMethod.BROWSER_REDIRECT
        val value = runCatching {
            json.parseToJsonElement(payload)
                .jsonObject[AUTH_METHOD_PAYLOAD_KEY]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
        return TraktAuthenticationMethod.fromStorageValue(value)
    }

    private fun pendingDeviceCode(): String? = pendingDeviceAuthorization()?.deviceCode

    private fun pendingDeviceAuthorization(): PendingDeviceAuthorization? {
        val pendingState = authState.pendingAuthorizationState
            ?.takeIf { it.startsWith(DEVICE_CODE_PREFIX) }
            ?.removePrefix(DEVICE_CODE_PREFIX)
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val parts = pendingState.split(DEVICE_CODE_SEPARATOR, limit = 2)
        val deviceCode = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val userCode = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        return PendingDeviceAuthorization(
            deviceCode = deviceCode,
            userCode = userCode,
        )
    }

    private fun buildPendingDeviceAuthorizationState(deviceCode: String, userCode: String): String =
        buildString {
            append(DEVICE_CODE_PREFIX)
            append(deviceCode)
            if (userCode.isNotBlank()) {
                append(DEVICE_CODE_SEPARATOR)
                append(userCode)
            }
        }

    private fun buildDeviceAuthorizationMessage(response: TraktDeviceCodeResponse): String {
        val verificationUrl = response.verificationUrl.takeIf { it.isNotBlank() } ?: ACTIVATE_URL
        return localizedString(
            Res.string.trakt_device_activation_instruction,
            verificationUrl,
            response.userCode,
        )
    }

    /**
     * Builds the authorization URL for a sign-in whose verifier is already part
     * of the pending state. [pendingAuthorizationUrl] is also used to re-open the
     * browser for the same attempt, which is why the verifier is read from the
     * persisted state instead of being generated here.
     */
    /**
     * Builds the authorization URL for the sign-in that is waiting for the
     * browser round-trip.
     *
     * The verifier belongs to the pending state: [pendingAuthorizationUrl] is
     * also used to re-open the browser for the same attempt, so it is read from
     * the persisted state rather than regenerated here. A pending state without a
     * verifier (for example a payload written by an older build) is replaced with
     * a fresh pair so the next callback can still complete.
     */
    private fun buildAuthorizationUrl(state: String): String {
        val storedVerifier = authState.pendingCodeVerifier?.takeIf { it.isNotBlank() }
        val storedState = authState.pendingAuthorizationState?.takeIf { it.isNotBlank() }
        val effectiveState: String
        val effectiveVerifier: String
        if (storedVerifier != null && storedState != null) {
            effectiveState = storedState
            effectiveVerifier = storedVerifier
        } else {
            val material = createPkceMaterial(TraktPkceCrypto)
            effectiveState = material.state
            effectiveVerifier = material.verifier
            authState = authState.copy(
                pendingAuthorizationState = material.state,
                pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
                pendingCodeVerifier = material.verifier,
            )
            persist()
        }
        // The requested state is informational here: the URL always carries the
        // state the app will accept back, which is what keeps this safe.
        check(effectiveState == state || storedVerifier == null)
        return buildTraktAuthorizationUrl(
            clientId = TraktConfig.CLIENT_ID,
            redirectUri = TraktConfig.REDIRECT_URI,
            state = effectiveState,
            codeChallenge = TraktPkce.challenge(TraktPkceCrypto, effectiveVerifier),
        )
    }

    private fun isTokenExpiredOrExpiring(state: TraktAuthState): Boolean {
        val createdAt = state.createdAt ?: return true
        val expiresIn = state.expiresIn ?: return true
        val expiresAtSeconds = createdAt + expiresIn
        val nowSeconds = TraktPlatformClock.nowEpochMs() / 1_000L
        return nowSeconds >= (expiresAtSeconds - 60)
    }

    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }

    private fun localizedString(resource: StringResource, vararg formatArgs: Any): String =
        runBlocking { getString(resource, *formatArgs) }
}

internal enum class TraktTokenRefreshResponseAction {
    ACCEPT,
    INVALIDATE,
    TRANSIENT_FAILURE,
}

internal fun traktTokenRefreshResponseAction(status: Int): TraktTokenRefreshResponseAction = when {
    status == 400 -> TraktTokenRefreshResponseAction.INVALIDATE
    status in 200..299 -> TraktTokenRefreshResponseAction.ACCEPT
    else -> TraktTokenRefreshResponseAction.TRANSIENT_FAILURE
}

private data class PendingDeviceAuthorization(
    val deviceCode: String,
    val userCode: String?,
)

internal enum class TraktAuthenticationMethod(
    val storageValue: String,
) {
    BROWSER_REDIRECT("browser_redirect"),
    DEVICE_CODE("device_code");

    companion object {
        fun fromStorageValue(value: String?): TraktAuthenticationMethod =
            entries.firstOrNull { it.storageValue == value } ?: BROWSER_REDIRECT
    }
}

@Serializable
private data class TraktDeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String,
    @SerialName("expires_in") val expiresIn: Int? = null,
    @SerialName("interval") val interval: Int? = null,
)

@Serializable
private data class TraktTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
private data class TraktUserSettingsResponse(
    val user: TraktUserDto? = null,
)

@Serializable
private data class TraktUserDto(
    val username: String? = null,
    val ids: TraktUserIdsDto? = null,
)

@Serializable
private data class TraktUserIdsDto(
    val slug: String? = null,
)
