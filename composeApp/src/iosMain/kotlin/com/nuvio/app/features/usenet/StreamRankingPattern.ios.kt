package com.nuvio.app.features.usenet

/**
 * iOS has no RE2, so a pattern is validated by compiling it with Kotlin's own Regex.
 * That accepts some constructs RE2J refuses, which makes the check slightly more
 * permissive here than on Android: a profile that validates on iOS may be rejected
 * when it is applied where the engine runs. Nothing is lost by that, because the
 * engine itself is Android-only.
 */
internal actual fun isValidRankingPattern(value: String): Boolean =
    runCatching { Regex(value, RegexOption.IGNORE_CASE) }.isSuccess
