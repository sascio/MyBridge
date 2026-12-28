package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvChannelRefreshTest {
    private fun channel(id: String, source: String) = LiveTvChannel(id, id, "https://example.test/live", playlistId = source)

    @Test
    fun failedSourcesKeepOldRowsButSuccessfulAndDisabledSourcesDoNot() {
        val old = listOf(channel("a-old", "a"), channel("b-old", "b"), channel("c-old", "c"))
        val result = retainFailedLiveTvChannels(listOf(channel("b-new", "b")), old, setOf("a"))
        assertEquals(listOf("b-new", "a-old"), result.map { it.id })
    }

    @Test
    fun successfulRetryReplacesOldRowsAndDoesNotDuplicateThem() {
        val previous = listOf(channel("one", "a"))
        assertEquals(previous, retainFailedLiveTvChannels(previous, previous, setOf("a")))
        assertEquals(emptyList(), retainFailedLiveTvChannels(emptyList(), previous, emptySet()))
    }

    @Test
    fun identicalIdsFromDifferentPlaylistsRemainSeparateAndStable() {
        val originals = listOf(channel("same", "a"), channel("same", "b"), channel("same", "c"))
        val result = uniqueLiveTvChannelIds(originals)
        assertEquals(3, result.map { it.id }.toSet().size)
        assertEquals("same", result.first().id)
        assertTrue(result[1].id != result[2].id)
        assertEquals(result, uniqueLiveTvChannelIds(originals))
    }
    @Test
    fun failedEarlierSourceCannotStealSuccessfulSourceIdentity() {
        val original = listOf(channel("same", "a"), channel("same", "b"))
        val prior = uniqueLiveTvChannelIds(original)
        val fresh = uniqueLiveTvChannelIds(listOf(original[1]), prior, setOf(prior[0].id))
        val result = retainFailedLiveTvChannels(fresh, prior, setOf("a"))
        assertEquals(prior[1].id, fresh.single().id)
        assertEquals(prior.map { it.id }.toSet(), result.map { it.id }.toSet())
    }

}
