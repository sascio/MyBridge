package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Line height for an installed subtitle font.
 *
 * A wrapped subtitle is two or three lines, and how far apart they sit is the
 * difference between a clean block and lines that look cramped. libass takes the
 * font's OS/2 Windows ascent+descent when present and hhea otherwise; doing the
 * same here keeps custom fonts matching the reference player.
 *
 * These are real TrueType tables built byte by byte, because the failure modes
 * that matter are malformed or truncated files - the ones a parser crashes on
 * inside a player.
 */
class SubtitleFontLineHeightTest {

    private fun fontBytes(
        unitsPerEm: Int? = 1000,
        hhea: Triple<Int, Int, Int> = Triple(800, -200, 0),
        win: Pair<Int, Int>? = null,
    ): ByteArray {
        val tables = mutableListOf<Pair<String, ByteArray>>()
        if (unitsPerEm != null) {
            tables += "head" to ByteArray(54).also { putShort(it, 18, unitsPerEm) }
        }
        tables += "hhea" to ByteArray(36).also {
            putShort(it, 4, hhea.first)
            putShort(it, 6, hhea.second)
            putShort(it, 8, hhea.third)
        }
        if (win != null) {
            tables += "OS/2" to ByteArray(96).also {
                putShort(it, 74, win.first)
                putShort(it, 76, win.second)
            }
        }

        val directorySize = 12 + tables.size * 16
        val out = ByteArray(directorySize + tables.sumOf { it.second.size })
        "OTTO".encodeToByteArray().copyInto(out, 0)
        putShort(out, 4, tables.size)
        putShort(out, 6, 0)
        putShort(out, 8, 0)
        putShort(out, 10, 0)

        var offset = directorySize
        tables.forEachIndexed { index, (tag, data) ->
            val record = 12 + index * 16
            tag.encodeToByteArray().copyInto(out, record)
            putInt(out, record + 4, 0)
            putInt(out, record + 8, offset)
            putInt(out, record + 12, data.size)
            data.copyInto(out, offset)
            offset += data.size
        }
        return out
    }

    private fun putShort(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value shr 8) and 255).toByte()
        target[offset + 1] = (value and 255).toByte()
    }

    private fun putInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value shr 24) and 255).toByte()
        target[offset + 1] = ((value shr 16) and 255).toByte()
        target[offset + 2] = ((value shr 8) and 255).toByte()
        target[offset + 3] = (value and 255).toByte()
    }

    @Test
    fun theWindowsMetricsAreUsedWhenTheFontHasThem() {
        // 2146 + 555 over an em of 2048, which is what libass would use.
        val bytes = fontBytes(unitsPerEm = 2048, hhea = Triple(1900, -500, 0), win = 2146 to 555)
        assertEquals(2701f / 2048f, subtitleFontLineHeightEm(bytes)!!, 0.0001f)
    }

    @Test
    fun theWindowsMetricsAlreadyIncludeTheLineGap() {
        val bytes = fontBytes(unitsPerEm = 2048, hhea = Triple(1556, -492, 410), win = 1944 to 598)
        assertEquals(2542f / 2048f, subtitleFontLineHeightEm(bytes)!!, 0.0001f)
    }

    @Test
    fun aFontWithoutWindowsMetricsFallsBackToHhea() {
        // Ascent minus descent, ignoring the line gap, matching libass.
        val bytes = fontBytes(unitsPerEm = 1000, hhea = Triple(910, -290, 200), win = 0 to 0)
        assertEquals(1.2f, subtitleFontLineHeightEm(bytes)!!, 0.0001f)
    }

    @Test
    fun aFontWithNoOs2TableAtAllFallsBackToHhea() {
        val bytes = fontBytes(unitsPerEm = 1000, hhea = Triple(800, -200, 0), win = null)
        assertEquals(1f, subtitleFontLineHeightEm(bytes)!!, 0.0001f)
    }

    @Test
    fun aFontWithNoHeadTableHasNoLineHeight() {
        // Without unitsPerEm the ratio cannot be computed at all.
        val bytes = fontBytes(unitsPerEm = null, win = 900 to 300)
        assertNull(subtitleFontLineHeightEm(bytes))
    }

    @Test
    fun aTruncatedFileIsRejectedRatherThanCrashing() {
        val intact = fontBytes(unitsPerEm = 1000, win = 900 to 300)
        assertNull(subtitleFontLineHeightEm(intact.copyOf(40)))
        assertNull(subtitleFontLineHeightEm(ByteArray(0)))
        assertNull(subtitleFontLineHeightEm(ByteArray(11)))
    }

    @Test
    fun aZeroUnitsPerEmIsRejected() {
        // A malformed head table would otherwise divide by zero.
        val bytes = fontBytes(unitsPerEm = 0, win = 900 to 300)
        assertNull(subtitleFontLineHeightEm(bytes))
    }

    @Test
    fun aFontWhoseMetricsAreAllZeroHasNoLineHeight() {
        val bytes = fontBytes(unitsPerEm = 1000, hhea = Triple(0, 0, 0), win = 0 to 0)
        assertNull(subtitleFontLineHeightEm(bytes))
    }
}
