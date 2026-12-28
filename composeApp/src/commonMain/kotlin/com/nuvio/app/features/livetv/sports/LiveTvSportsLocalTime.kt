package com.nuvio.app.features.livetv.sports

/**
 * The device's offset from UTC at a given moment, in milliseconds.
 *
 * "Today" on the Sports page means today where the viewer is, so the day boundaries need the
 * device's zone. The reference asked `Calendar.getInstance()`, which is the device zone by
 * default; commonMain has no zone database, so each platform answers from its own.
 *
 * It takes a moment rather than returning a constant because the offset changes with daylight
 * saving: a page opened the week the clocks go back would otherwise put late games on the wrong
 * day for six months.
 */
internal expect fun liveTvUtcOffsetMillis(atEpochMillis: Long): Long
