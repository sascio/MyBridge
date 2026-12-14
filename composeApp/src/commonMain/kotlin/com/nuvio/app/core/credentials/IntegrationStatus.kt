package com.nuvio.app.core.credentials

/**
 * Everything Settings needs to describe one integration without conflating
 * three different situations:
 *
 * 1. the *developer credentials* this build/device holds,
 * 2. whether a *user account* was authenticated with them,
 * 3. whether that connection is currently usable (token valid, not revoked).
 *
 * "An API key is present" is not "connected", and "connected" is not "verified";
 * each is a separate field on purpose.
 */
internal data class IntegrationStatus(
    val integration: IntegrationId,
    /** One entry per credential the integration accepts, with provenance. */
    val credentials: List<CredentialResolution>,
    /** True when the integration authenticates a user account at all. */
    val hasUserAccount: Boolean,
    /** True when the app currently holds a usable account session. */
    val accountConnected: Boolean,
    /** Account label (username / email) when connected. */
    val accountLabel: String? = null,
    /** True when the stored session was rejected and needs a fresh sign-in. */
    val accountExpired: Boolean = false,
    /**
     * Result of the most recent explicit connection test, or null when the user
     * has not tested this integration in the current session.
     */
    val test: CredentialTestResult? = null,
) {
    val requiredCredentials: List<CredentialResolution>
        get() = credentials.filter { it.key.isRequiredForConnect }

    /** True when every required developer credential has an effective value. */
    val credentialsConfigured: Boolean
        get() = requiredCredentials.isNotEmpty() && requiredCredentials.all { it.isPresent }

    /** The single state the card shows. */
    val state: IntegrationState
        get() = when {
            !credentialsConfigured -> IntegrationState.MISSING_CREDENTIALS
            accountExpired -> IntegrationState.ACCOUNT_EXPIRED
            accountConnected && test?.success == false -> IntegrationState.TEST_FAILED
            accountConnected -> IntegrationState.CONNECTED
            hasUserAccount -> IntegrationState.CREDENTIALS_ONLY
            else -> IntegrationState.READY
        }

    /**
     * True when the developer credentials came from the compiled-in build
     * configuration rather than from this device. The card points the user at the
     * field so they can replace them without rebuilding.
     */
    val credentialsFromBuild: Boolean
        get() = credentials.any { it.source == CredentialSource.BUILD_CONFIGURED }
}

/** Mutually exclusive summary state for one integration card. */
internal enum class IntegrationState {
    /** A required developer credential is absent; nothing can be attempted. */
    MISSING_CREDENTIALS,

    /**
     * Required credentials are present but no account is signed in. The user can
     * start the sign-in; nothing is claimed about it working yet.
     */
    CREDENTIALS_ONLY,

    /** No account flow: the credentials are all the integration needs. */
    READY,

    /** A user account is signed in and its token has not been rejected. */
    CONNECTED,

    /** The provider rejected the stored token; the user has to sign in again. */
    ACCOUNT_EXPIRED,

    /** Connected, but the last explicit connection test failed. */
    TEST_FAILED,
}

/**
 * Outcome of an explicit "Test connection" action.
 *
 * [success] is only ever set after a real request to the provider succeeded.
 * There is no optimistic or synthesized success state: a test that could not run
 * reports [skipped] with the reason.
 */
internal data class CredentialTestResult(
    val success: Boolean,
    val message: String,
    val skipped: Boolean = false,
    val checkedAtEpochMs: Long = 0L,
)

/** Reason a test could not be run, so the UI can say why instead of failing silently. */
internal enum class CredentialTestBlocker {
    /** A required credential is missing. */
    MISSING_CREDENTIALS,

    /** The integration needs a signed-in account and there is none. */
    NOT_CONNECTED,

    /** No network transport is available. */
    NO_NETWORK,
}
