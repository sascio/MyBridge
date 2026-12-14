package com.nuvio.app.features.addons

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An addon that answers a manifest request with a body far larger than the app is
 * willing to keep must not be buffered whole: the response used to be read into a
 * byte array in its entirety before anything looked at how big it was.
 *
 * These drive the reader with a small limit rather than the real
 * [com.nuvio.app.core.network.API_RESPONSE_MAX_BYTES]. The behaviour under test is
 * the cut-off and its marker, not the constant, and a real 16 MiB body would make
 * this test slow and memory-hungry for no extra confidence.
 */
class AddonHttpTextLimitTest {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun responseBodyOf(text: String) =
        Buffer().writeUtf8(text).asResponseBody(jsonMediaType, text.toByteArray().size.toLong())

    private fun read(text: String, limit: Int) =
        readResponseBodyLimited(body = responseBodyOf(text), maxBytes = limit)

    @Test
    fun responses_above_the_limit_are_cut_off_and_marked() {
        val limit = 1_024
        val oversized = "a".repeat(limit + 4_096)

        val text = read(oversized, limit)

        assertTrue(text.endsWith("\n...[truncated]"), "an oversized body must be marked as cut off")
        assertEquals(
            limit,
            text.removeSuffix("\n...[truncated]").length,
            "exactly the limit is kept, not the whole body",
        )
    }

    @Test
    fun responses_within_the_limit_are_returned_unchanged() {
        val manifest = """{"id":"demo.addon","name":"Demo"}"""

        val text = read(manifest, 4_096)

        assertEquals(manifest, text)
        assertFalse(text.contains("[truncated]"))
    }

    @Test
    fun a_body_of_exactly_the_limit_is_not_marked_as_cut_off() {
        val limit = 64
        val exact = "b".repeat(limit)

        assertEquals(exact, read(exact, limit), "a body that fits exactly must not report a cut-off")
    }

    @Test
    fun a_missing_body_reads_as_empty() {
        assertEquals("", readResponseBodyLimited(body = null, maxBytes = 1_024))
    }
}
