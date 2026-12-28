package com.nuvio.app.features.player

/**
 * Mirrors NuvioTV's `resolveAutoInternalPlayerEngine()`: anime goes to libmpv, everything else to
 * ExoPlayer, HDR/Dolby Vision takes precedence over anime.
 */
internal fun resolveAutoPlaybackEngine(
    playbackEngineSetting: AndroidPlaybackEngine,
    videoId: String?,
    streamFilename: String?,
    streamName: String?,
    streamDescription: String?,
    contentTitle: String?,
    genres: List<String>,
    country: String?,
    sourceUrl: String? = null,
    isLiveTv: Boolean = false,
    hasPlaybackDrm: Boolean = false,
): AndroidPlaybackEngine? {
    if (playbackEngineSetting != AndroidPlaybackEngine.Auto) return null

    // The live player can use libmpv for transports that the Media3 source factory does
    // not reliably handle. Preserve explicit engine choice, and never reroute licensed
    // DRM streams away from the engine that carries their license configuration.
    if (isLiveTv) {
        if (hasPlaybackDrm) return AndroidPlaybackEngine.ExoPlayer
        val scheme = sourceUrl?.substringBefore(':')?.lowercase()
        if (scheme in setOf("udp", "rtp", "rtmp", "rtmps", "rtsps")) return AndroidPlaybackEngine.Libmpv
        return AndroidPlaybackEngine.ExoPlayer
    }

    val streamMetadataText = buildString {
        streamFilename?.let { appendLine(it) }
        streamName?.let { appendLine(it) }
        streamDescription?.let { appendLine(it) }
        append(contentTitle.orEmpty())
    }

    // HDR / Dolby Vision takes precedence: libmpv would improperly tonemap it to SDR.
    if (HDR_OR_DOLBY_VISION_REGEX.containsMatchIn(streamMetadataText)) {
        return AndroidPlaybackEngine.ExoPlayer
    }

    if (isAnimeContent(videoId, genres, country)) return AndroidPlaybackEngine.Libmpv

    return AndroidPlaybackEngine.ExoPlayer
}

internal fun isAnimeContent(
    videoId: String?,
    genres: List<String>,
    country: String?,
): Boolean {
    val hasAnimeId = videoId?.startsWith("kitsu:") == true ||
        videoId?.startsWith("mal:") == true ||
        videoId?.startsWith("anilist:") == true
    if (hasAnimeId) return true

    if (genres.any { it.equals("anime", ignoreCase = true) }) return true

    return genres.any { it.equals("animation", ignoreCase = true) } && isJapan(country)
}

private val HDR_OR_DOLBY_VISION_REGEX = Regex("""(?i)\b(hdr|hdr10\+?|dv|dolby\s*vision)\b""")

// TMDB enrichment rewrites `country` as comma-joined ISO codes ("US, GB"), addon metadata as
// full names ("Japan") — match whole comma-separated tokens.
private fun isJapan(country: String?): Boolean =
    country?.split(',')?.any { token ->
        val value = token.trim()
        value.equals("japan", ignoreCase = true) || value.equals("jp", ignoreCase = true)
    } == true
