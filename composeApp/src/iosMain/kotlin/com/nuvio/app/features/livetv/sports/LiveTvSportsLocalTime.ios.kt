package com.nuvio.app.features.livetv.sports

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone

/**
 * The device's own zone. `secondsFromGMTForDate` is the offset in force at that date, so a page
 * opened either side of a clock change still puts its games on the right day.
 */
internal actual fun liveTvUtcOffsetMillis(atEpochMillis: Long): Long {
    val date = NSDate.dateWithTimeIntervalSince1970(atEpochMillis / 1_000.0)
    return NSTimeZone.localTimeZone.secondsFromGMTForDate(date) * 1_000L
}
