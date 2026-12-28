package com.nuvio.app.features.livetv.sports

import java.util.TimeZone

/** The device's own zone, with its daylight saving in force at that moment. */
internal actual fun liveTvUtcOffsetMillis(atEpochMillis: Long): Long =
    TimeZone.getDefault().getOffset(atEpochMillis).toLong()
