package com.nuvio.app.features.livetv.filter

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The viewer's own names survive being written down and read back.
 *
 * This is the half of the feature that cannot be noticed when it breaks: a decoder that
 * loses a rename does not fail, it just shows the provider's name again on the next
 * launch, and the viewer types it in a second time without knowing why.
 */
class ChannelDisplayOverridesCodecTest {

    @Test
    fun `a rename comes back as typed`() {
        val overrides = ChannelDisplayOverrides(channelNames = mapOf("c1" to "My Sports"))
        val decoded = ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(overrides))
        assertEquals(mapOf("c1" to "My Sports"), decoded.channelNames)
    }

    @Test
    fun `every kind of override survives one round trip`() {
        val overrides = ChannelDisplayOverrides(
            channelNames = mapOf("c1" to "One"),
            channelNumbers = mapOf("c2" to 7),
            groupNames = mapOf("p1::News" to "Headlines"),
            channelLogos = mapOf("c3" to "https://x.test/logo.png"),
        )
        val decoded = ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(overrides))
        assertEquals(overrides, decoded)
    }

    @Test
    fun `a rename and a number on the same channel are independent`() {
        // Separate records, so setting one never overwrites the other - the bug this
        // shape exists to prevent.
        val overrides = ChannelDisplayOverrides(
            channelNames = mapOf("c1" to "One"),
            channelNumbers = mapOf("c1" to 12),
        )
        val decoded = ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(overrides))
        assertEquals("One", decoded.channelNames["c1"])
        assertEquals(12, decoded.channelNumbers["c1"])
    }

    @Test
    fun `a name with a separator character in it comes back whole`() {
        // A group called "News | Sport" or a name with a percent sign is legal text; the
        // field separator must not split it.
        val name = "100% Sport\u001F| News"
        val overrides = ChannelDisplayOverrides(channelNames = mapOf("c1" to name))
        val decoded = ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(overrides))
        assertEquals(name, decoded.channelNames["c1"])
    }

    @Test
    fun `a record separator in a value does not create a second record`() {
        val name = "one\u001Etwo"
        val overrides = ChannelDisplayOverrides(channelNames = mapOf("c1" to name))
        val decoded = ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(overrides))
        assertEquals(mapOf("c1" to name), decoded.channelNames)
    }

    @Test
    fun `an empty blob reads as no overrides`() {
        assertEquals(ChannelDisplayOverrides(), ChannelDisplayOverridesCodec.decode(""))
        assertEquals(ChannelDisplayOverrides(), ChannelDisplayOverridesCodec.decode("  \n "))
    }

    @Test
    fun `an unknown record kind is ignored rather than guessed at`() {
        // A blob written by a later version must not lose the entries this one understands.
        val written = ChannelDisplayOverridesCodec.encode(
            ChannelDisplayOverrides(channelNames = mapOf("c1" to "One")),
        )
        val withExtra = "$written\u001Enewkind\u001Fc2\u001Fsomething"
        val decoded = ChannelDisplayOverridesCodec.decode(withExtra)
        assertEquals(mapOf("c1" to "One"), decoded.channelNames)
        assertEquals(emptyMap(), decoded.channelNumbers)
    }

    @Test
    fun `a number that is not a positive integer is dropped`() {
        val blob = listOf("number", "c1", "0").joinToString("\u001F")
        assertEquals(emptyMap(), ChannelDisplayOverridesCodec.decode(blob).channelNumbers)
        val notANumber = listOf("number", "c1", "seven").joinToString("\u001F")
        assertEquals(emptyMap(), ChannelDisplayOverridesCodec.decode(notANumber).channelNumbers)
    }

    @Test
    fun `name cleaning round trips both fields`() {
        val cleaning = ChannelNameCleaning(removals = "HD, RAW", cleanGroupNames = true)
        val decoded = ChannelDisplayOverridesCodec.decodeCleaning(
            ChannelDisplayOverridesCodec.encodeCleaning(cleaning),
        )
        assertEquals(cleaning, decoded)
    }

    @Test
    fun `an empty cleaning blob reads as cleaning nothing`() {
        assertEquals(ChannelNameCleaning(), ChannelDisplayOverridesCodec.decodeCleaning(""))
    }

    @Test
    fun `cleaning defaults the group flag to off`() {
        // Only the term list was written: cleaning groups is the riskier half, so a
        // missing flag must not turn it on.
        val onlyTerms = ChannelDisplayOverridesCodec.encodeCleaning(
            ChannelNameCleaning(removals = "HD", cleanGroupNames = false),
        )
        assertEquals(false, ChannelDisplayOverridesCodec.decodeCleaning(onlyTerms).cleanGroupNames)
    }
}
