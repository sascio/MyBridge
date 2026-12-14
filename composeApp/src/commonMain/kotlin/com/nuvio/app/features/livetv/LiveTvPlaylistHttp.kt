package com.nuvio.app.features.livetv

/**
 * What a playlist or guide download handed back.
 *
 * [notModified] is set when a conditional request was answered with 304: the copy the
 * app already holds is still current, and nothing was sent back to replace it.
 */
internal data class LiveTvPlaylistDownload(
    val body: String,
    val status: Int,
    val finalUrl: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val notModified: Boolean = false,
)

/**
 * Downloads a URL the viewer typed in - a playlist or a guide.
 *
 * Kept apart from the addon client on purpose. Addon calls are JSON manifest requests
 * that should be small and quick; a playlist is a whole catalogue that a slow IPTV
 * panel may take a long time to send, behind a server that wants a browser's
 * User-Agent. Using one client for both meant playlists failed in exactly the cases
 * other players handle.
 */
internal expect suspend fun liveTvFetchPlaylist(
    url: String,
    userAgent: String? = null,
    etag: String? = null,
    lastModified: String? = null,
    referer: String? = null,
    extraHeaders: Map<String, String> = emptyMap(),
): LiveTvPlaylistDownload
