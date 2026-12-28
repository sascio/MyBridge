package com.nuvio.app.features.livetv.calendar

/**
 * Where a US network show actually airs, for viewers west of the Eastern feed.
 *
 * Ported from the reference `CalendarAirTimes`. An American network's 8pm listing is 8pm Eastern;
 * a viewer in Mountain or Pacific time sees it at 7pm or (for Pacific) at the same wall clock on
 * their own feed. The reference schedules against the listing time and then shifts it, because
 * getting this wrong means a reminder or recording fires an hour or three late.
 *
 * The platform clock is injected as [zoneOffsetHours] rather than read from `java.time`, so this
 * is testable and compiles for both Android and iOS.
 */
object LiveTvCalendarAirTimes {

    /**
     * Hours to take off the listed clock time for a viewer this far west, or null when the
     * listing time already applies.
     *
     * The reference's rule, preserved exactly: only a standard offset of -7 (Mountain) shifts by
     * one hour. Pacific, Alaska, Hawaii and anything further west shift by zero — their feed is
     * the same wall clock as Eastern, so the listing time is already right for them.
     */
    fun westShiftHours(zoneOffsetHours: Int?): Int? = when (zoneOffsetHours) {
        null -> null
        in -11..-8 -> 0
        -7 -> 1
        else -> null
    }

    /** True when the viewer is on Mountain time, and so sees a shifted feed. */
    fun westOfCentral(zoneOffsetHours: Int?): Boolean = westShiftHours(zoneOffsetHours) != null

    /**
     * Whether the listing time applies to this viewer at all.
     *
     * A streaming service has no network feed, so its listings are already personalised and must
     * not be shifted. A show on an East Coast network shifts; one whose network is unknown is
     * shifted only when its listed time matches the Eastern schedule time, which is the
     * reference's fallback when a network zone is not known.
     */
    fun applies(
        listedMs: Long?,
        networkZone: String?,
        scheduleMatchesEastern: Boolean,
        streaming: Boolean,
        zoneOffsetHours: Int?,
    ): Boolean {
        if (listedMs == null || streaming) return false
        if (westShiftHours(zoneOffsetHours) == null) return false
        return if (networkZone != null) {
            networkZone.startsWith("America/")
        } else {
            scheduleMatchesEastern
        }
    }

    /**
     * The epoch time to use for the viewer, given an already-decided [shiftHours].
     *
     * Kept as plain arithmetic so the caller decides the instant; the reference did the same
     * conversion through `LocalDateTime.minusHours(...)`, which is exactly this subtraction.
     */
    fun shift(listedMs: Long?, shiftHours: Int?): Long? {
        if (listedMs == null) return null
        val hours = shiftHours ?: return listedMs
        if (hours == 0) return listedMs
        return listedMs - hours * 3_600_000L
    }

    /**
     * Whether a network zone names an American feed.
     *
     * `America/New_York`, `US/Eastern` and `Canada/Eastern` all describe the same feed; the
     * reference matched on the prefix for the same reason.
     */
    fun isAmericanNetwork(networkZone: String?): Boolean {
        if (networkZone == null) return false
        return networkZone.startsWith("America/") ||
            networkZone.startsWith("US/") ||
            networkZone.startsWith("Canada/")
    }
}
