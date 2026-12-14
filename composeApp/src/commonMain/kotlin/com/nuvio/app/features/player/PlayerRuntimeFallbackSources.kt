package com.nuvio.app.features.player

/**
 * Choosing among a launch's alternative URLs when the one that was opened does not play.
 *
 * An IPTV panel frequently refuses one way of asking for an archive programme while
 * accepting another, and nothing in the playlist says which. Without this the viewer
 * sees "cannot play" for a programme the provider is perfectly willing to serve, and has
 * no way to discover the alternative - it is not guessable from the screen.
 *
 * The decision is a pure function so the part that can actually be wrong - which URL is
 * next, and whether any remain - is testable without a running player.
 */

/**
 * The next alternative worth trying, or null when every one has been tried.
 *
 * The URL that just failed is skipped even if it is listed, because a playlist (or a
 * generated alternative) can produce it twice, and retrying the same failing request
 * only delays the error the viewer needs to see.
 */
internal fun nextFallbackUrl(
    fallbackUrls: List<String>,
    attempted: Set<String>,
    failedUrl: String,
): String? = fallbackUrls.firstOrNull { url ->
    url.isNotBlank() && url != failedUrl && url !in attempted
}

/** Records [url] as tried. Pure, so "each alternative is tried once" can be asserted. */
internal fun markFallbackAttempted(attempted: Set<String>, url: String): Set<String> = attempted + url

/**
 * Whether a failure is worth spending an alternative on.
 *
 * A fallback exists to find a *different way to ask the same provider*, so it only makes
 * sense while the player believes the source itself is at fault. A failure that is really
 * "the device is offline" or "the user cancelled" must not silently switch URLs - that
 * would turn a clear message into a mysterious one.
 */
internal fun fallbackSourceApplies(
    hasAlternatives: Boolean,
    isOffline: Boolean,
    isCancellation: Boolean,
): Boolean = hasAlternatives && !isOffline && !isCancellation

/**
 * Switches the player to the next alternative archive URL, keeping the playback position.
 *
 * Returns true when a switch was made, meaning the caller must not surface an error yet -
 * the replacement source has not had its chance to fail.
 *
 * The position is carried over because these are different requests for the *same*
 * programme; starting again from zero would punish the viewer for the provider's
 * inconsistency.
 */
internal fun PlayerScreenRuntime.tryFallbackUrlAfterError(): Boolean {
    val failedUrl = activeSourceUrl
    if (failedUrl.isBlank()) return false
    val next = nextFallbackUrl(
        fallbackUrls = fallbackSourceUrls,
        attempted = attemptedFallbackUrls,
        failedUrl = failedUrl,
    ) ?: return false
    attemptedFallbackUrls = markFallbackAttempted(attemptedFallbackUrls, next)
    // A URL that fails repeatedly must not leave the previous error on screen while the
    // next attempt is loading.
    errorMessage = null
    activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
    activeInitialProgressFraction = null
    activeSourceUrl = next
    return true
}
