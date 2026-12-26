package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LiveTvSportsFeedCacheTest {
    @Test
    fun `suspending loader caches successful result`() = runBlocking {
        val cache = cache()
        assertEquals("one", cache.getOrLoadSuspending("network", 60_000L) { load("one") })
        assertEquals("one", cache.getOrLoadSuspending("network", 60_000L) { load("two") })
        assertEquals(1, loads)
    }

    private var now = 1_000_000L
    private var loads = 0

    private fun cache() = LiveTvSportsFeedCache { now }

    private fun load(value: String): String {
        loads++
        return value
    }

    @Test
    fun `a fresh entry is reused without loading again`() {
        loads = 0
        val cache = cache()
        val first = cache.getOrLoad("k", maxAgeMs = 60_000L) { load("one") }
        now += 30_000L
        val second = cache.getOrLoad("k", maxAgeMs = 60_000L) { load("two") }
        assertEquals("one", first)
        assertSame(first, second)
        assertEquals(1, loads)
    }

    @Test
    fun `an expired entry is loaded again`() {
        loads = 0
        val cache = cache()
        cache.getOrLoad("k", maxAgeMs = 60_000L) { load("one") }
        now += 61_000L
        val second = cache.getOrLoad("k", maxAgeMs = 60_000L) { load("two") }
        assertEquals("two", second)
        assertEquals(2, loads)
    }

    @Test
    fun `another key loads on its own`() {
        loads = 0
        val cache = cache()
        cache.getOrLoad("a", 60_000L) { load("A") }
        val b = cache.getOrLoad("b", 60_000L) { load("B") }
        assertEquals("B", b)
        assertEquals(2, loads)
    }

    @Test
    fun `a shorter reuse window reuses less`() {
        loads = 0
        val cache = cache()
        cache.getOrLoad("k", maxAgeMs = 600_000L) { load("one") }
        now += 120_000L
        // The same entry is fresh for ten minutes, but this request only trusts two.
        val second = cache.getOrLoad("k", maxAgeMs = 60_000L) { load("two") }
        assertEquals("two", second)
    }

    @Test
    fun `an entry is kept for at least the longest window asked for`() {
        loads = 0
        val cache = cache()
        // Read with a short window, retained for a long one: a later long-window read still hits.
        cache.getOrLoad("k", maxAgeMs = 1_000L, retainMs = 600_000L) { load("one") }
        now += 300_000L
        val second = cache.getOrLoad("k", maxAgeMs = 600_000L) { load("two") }
        assertEquals("one", second)
        assertEquals(1, loads)
    }

    @Test
    fun `the cache reports how many entries it holds`() {
        val cache = cache()
        assertEquals(0, cache.size)
        cache.getOrLoad("a", 60_000L) { "A" }
        cache.getOrLoad("b", 60_000L) { "B" }
        assertEquals(2, cache.size)
    }

    @Test
    fun `an expired entry is dropped on a later sweep`() {
        val cache = cache()
        cache.getOrLoad("a", maxAgeMs = 1_000L, retainMs = 1_000L) { "A" }
        // Jump past both the reuse window and the sweep interval.
        now += 120_000L
        cache.getOrLoad("b", 60_000L) { "B" }
        assertEquals(1, cache.size)
    }

    @Test
    fun `a fresh entry is not dropped by a sweep`() {
        val cache = cache()
        cache.getOrLoad("a", maxAgeMs = 600_000L, retainMs = 600_000L) { "A" }
        now += 120_000L
        cache.getOrLoad("b", 60_000L) { "B" }
        assertEquals(2, cache.size)
    }

    @Test
    fun `a sweep does not happen on every request`() {
        val cache = cache()
        cache.getOrLoad("a", maxAgeMs = 1_000L, retainMs = 1_000L) { "A" }
        // Time passes less than the sweep interval; the expired entry is still there.
        now += 30_000L
        cache.getOrLoad("b", 60_000L) { "B" }
        assertEquals(2, cache.size)
    }

    @Test
    fun `clearing forgets everything`() {
        loads = 0
        val cache = cache()
        cache.getOrLoad("a", 600_000L) { load("A") }
        cache.clear()
        assertEquals(0, cache.size)
        val again = cache.getOrLoad("a", 600_000L) { load("A2") }
        assertEquals("A2", again)
        assertEquals(2, loads)
    }

    @Test
    fun `a clock that went backwards does not sweep everything away`() {
        val cache = cache()
        cache.getOrLoad("a", maxAgeMs = 600_000L, retainMs = 600_000L) { "A" }
        now -= 5_000L
        // An entry is only dropped when it is past its retain window by the clock's own reckoning.
        cache.getOrLoad("b", 60_000L) { "B" }
        assertEquals(2, cache.size)
    }

    @Test
    fun `the default cache reads the real clock`() {
        val cache = sportsFeedCache()
        assertEquals(0, cache.size)
    }
}
