package com.nuvio.app.features.livetv

internal suspend fun fetchXmltvGuide(url: String, nowMillis: Long): LiveTvEpgGuide {
    val xml = downloadXmltv(url)
    return parseXmltvGuide(
        xml = xml,
        windowStartMillis = nowMillis - LIVE_TV_EPG_PAST_WINDOW_MILLIS,
        windowEndMillis = nowMillis + LIVE_TV_EPG_FUTURE_WINDOW_MILLIS,
    )
}

private suspend fun downloadXmltv(url: String): String {
    // A guide is downloaded the same way a playlist is: it is an address the viewer
    // typed in, it is large, a provider may serve it gzipped without saying so, and a
    // slow EPG host can take longer than a metadata call would allow. Going through the
    // addon client meant the same failures the playlists had.
    return liveTvFetchPlaylist(
        url = url,
        extraHeaders = mapOf(
            "Accept" to "application/xml, text/xml, application/gzip, application/octet-stream, */*",
        ),
    ).body
}
