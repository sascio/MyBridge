package com.nuvio.app.features.usenet

import com.google.re2j.Pattern

/**
 * User-written sorting patterns run on RE2J on Android, which refuses lookaround and
 * backreferences, so matching a pattern stays bounded in time no matter what a user
 * writes. Compiling is the test: a pattern RE2J accepts is one it can run.
 */
internal actual fun isValidRankingPattern(value: String): Boolean =
    runCatching { Pattern.compile(value, Pattern.CASE_INSENSITIVE) }.isSuccess
