package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Retrying a failed archive request with a different way of asking.
 *
 * The bookkeeping is the part that goes wrong: an alternative tried twice is a stutter,
 * an alternative skipped is a programme the viewer is told cannot play while the
 * provider would have served it, and a loop is an error that never appears.
 */
class PlayerFallbackSourcesTest {

    private val alternatives = listOf(
        "http://panel.test/timeshift/u/p/60/2026-12-11:20-00/1.ts",
        "http://panel.test/timeshift/u/p/60/2026-12-11:20-00/1.m3u8",
        "http://panel.test/streaming/timeshift.php?stream=1",
    )

    @Test
    fun theFirstAlternativeIsChosenFirst() {
        assertEquals(alternatives[0], nextFallbackUrl(alternatives, emptySet(), "http://x/failed.ts"))
    }

    @Test
    fun anAttemptedAlternativeIsNotChosenAgain() {
        val next = nextFallbackUrl(alternatives, setOf(alternatives[0]), "http://x/failed.ts")
        assertEquals(alternatives[1], next)
    }

    @Test
    fun everyAlternativeIsChosenExactlyOnceAcrossFailures() {
        var attempted = emptySet<String>()
        val chosen = mutableListOf<String>()
        var failed = "http://x/failed.ts"
        while (true) {
            val next = nextFallbackUrl(alternatives, attempted, failed) ?: break
            chosen += next
            attempted = markFallbackAttempted(attempted, next)
            failed = next
        }
        assertEquals(alternatives, chosen)
    }

    @Test
    fun thereIsNothingLeftOnceAllHaveBeenTried() {
        assertNull(nextFallbackUrl(alternatives, alternatives.toSet(), "http://x/failed.ts"))
    }

    @Test
    fun theFailedUrlIsNeverChosenEvenWhenItIsListed() {
        // A playlist, or a generated alternative, can produce the failing URL twice;
        // retrying it only delays the error the viewer needs to see.
        val withDuplicate = listOf("http://x/failed.ts") + alternatives
        assertEquals(alternatives[0], nextFallbackUrl(withDuplicate, emptySet(), "http://x/failed.ts"))
    }

    @Test
    fun blankAlternativesAreIgnored() {
        val withBlanks = listOf("", "  ", alternatives[0])
        assertEquals(alternatives[0], nextFallbackUrl(withBlanks, emptySet(), "http://x/failed.ts"))
    }

    @Test
    fun noAlternativesMeansNoRetry() {
        assertNull(nextFallbackUrl(emptyList(), emptySet(), "http://x/failed.ts"))
    }

    @Test
    fun markingIsIdempotent() {
        val once = markFallbackAttempted(emptySet(), alternatives[0])
        val twice = markFallbackAttempted(once, alternatives[0])
        assertEquals(once, twice)
    }

    @Test
    fun aFallbackOnlyAppliesWhenTheSourceLooksAtFault() {
        // Switching URLs on an offline device turns a clear message into a mystery.
        assertTrue(fallbackSourceApplies(hasAlternatives = true, isOffline = false, isCancellation = false))
        assertFalse(fallbackSourceApplies(hasAlternatives = true, isOffline = true, isCancellation = false))
        assertFalse(fallbackSourceApplies(hasAlternatives = true, isOffline = false, isCancellation = true))
        // Nothing to try means the ordinary error path, unchanged.
        assertFalse(fallbackSourceApplies(hasAlternatives = false, isOffline = false, isCancellation = false))
    }
}
