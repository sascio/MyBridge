package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.filter.ChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.ChannelDisplayOverridesCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvEpgAssignmentTest {
    private val channel = LiveTvChannel("channel", "One", "https://example.test/video", epgId = "one")

    @Test
    fun explicitChoiceUsesTheSelectedSourceEvenWhenIdsAndNamesCollide() {
        val a = parseXmltvGuide("""
            <tv><channel id="one"><display-name>One</display-name></channel>
            <channel id="two"><display-name>Two &amp; Friends</display-name></channel>
            <programme channel="one" start="20261001100000 +0000" stop="20261001110000 +0000"><title>Automatic</title></programme></tv>
        """.trimIndent(), 0, Long.MAX_VALUE).copy(sourceKey = "a", sourceLabel = "First guide")
        val b = parseXmltvGuide("""
            <tv><channel id="one"><display-name>One</display-name></channel>
            <programme channel="one" start="20261001100000 +0000" stop="20261001110000 +0000"><title>Manual</title></programme></tv>
        """.trimIndent(), 0, Long.MAX_VALUE).copy(sourceKey = "b", sourceLabel = "Second guide")
        val guides = listOf(a, b)
        assertEquals("Two & Friends", a.choices().single { it.xmltvId == "two" }.name)
        assertEquals("Automatic", matchEpgToChannels(listOf(channel), guides).getValue(channel.id).single().title)
        val selection = b.choices().single().id
        val mapping = mapOf(channel.id to selection)
        assertEquals("Manual", matchEpgToChannels(listOf(channel), guides, mapping).getValue(channel.id).single().title)
        assertTrue(matchEpgToChannels(listOf(channel), listOf(a), mapping).isEmpty())
    }

    @Test
    fun guideAssignmentsRoundTripBesideExistingDisplayOverrides() {
        val state = ChannelDisplayOverrides(channelNames = mapOf(channel.id to "My name"),
            channelEpgAssignments = mapOf(channel.id to "source|guide.id%"))
        assertEquals(state, ChannelDisplayOverridesCodec.decode(ChannelDisplayOverridesCodec.encode(state)))
    }
}
