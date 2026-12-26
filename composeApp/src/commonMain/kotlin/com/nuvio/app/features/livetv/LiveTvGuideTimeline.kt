package com.nuvio.app.features.livetv

internal const val LIVE_TV_GUIDE_SLOT_MILLIS = 30L * 60L * 1000L
internal const val LIVE_TV_GUIDE_WINDOW_MILLIS = 12L * 60L * 60L * 1000L
private const val HOUR = 60L * 60L * 1000L

internal fun liveTvGuideWindowStart(nowMillis: Long): Long =
    (nowMillis / LIVE_TV_GUIDE_SLOT_MILLIS) * LIVE_TV_GUIDE_SLOT_MILLIS - LIVE_TV_GUIDE_SLOT_MILLIS

internal data class LiveTvGuideBlock(val programme: LiveTvEpgProgram, val archiveOnly: Boolean = false)

internal fun liveTvGuideEarliestArchive(channel: LiveTvChannel, now: Long): Long? =
    channel.catchup?.let { now - it.days.coerceIn(1, 14) * 24 * HOUR }

/** Real listings keep their original times. Archive-only blocks never cover a real listing or future time. */
internal fun liveTvGuideBlocks(
    channel: LiveTvChannel,
    programmes: List<LiveTvEpgProgram>,
    windowStart: Long,
    now: Long,
    noGuideLabel: String,
    canReplay: (LiveTvEpgProgram) -> Boolean,
): List<LiveTvGuideBlock> {
    val windowEnd = windowStart + LIVE_TV_GUIDE_WINDOW_MILLIS
    val listings = programmes.filter { it.endMillis > it.startMillis && it.endMillis > windowStart && it.startMillis < windowEnd }
        .sortedBy { it.startMillis }
    val blocks = listings.map(::LiveTvGuideBlock)
    val earliest = liveTvGuideEarliestArchive(channel, now) ?: return blocks
    val end = minOf(now, windowEnd)
    var cursor = maxOf(windowStart, earliest)
    if (cursor >= end) return blocks
    val archive = mutableListOf<LiveTvGuideBlock>()
    fun fill(until: Long) {
        while (cursor < until) {
            val nextHour = (cursor / HOUR + 1) * HOUR
            val stop = minOf(nextHour, until)
            if (stop - cursor >= 60_000) {
                val programme = LiveTvEpgProgram(noGuideLabel, cursor, stop)
                if (canReplay(programme)) archive += LiveTvGuideBlock(programme, archiveOnly = true)
            }
            cursor = stop
        }
    }
    for (listing in listings) {
        if (listing.startMillis >= end) break
        fill(listing.startMillis)
        cursor = maxOf(cursor, listing.endMillis)
    }
    fill(end)
    return (blocks + archive).sortedBy { it.programme.startMillis }
}
