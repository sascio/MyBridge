package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Picked-channel recovery, ported from the reference `SportsPickedChannels`.
 *
 * The point of this code is what happens after a provider refresh renames a channel: the viewer
 * should find their pick still there. The tests are written from that side, because the failure
 * mode is silent — the pick is simply gone and nothing looks broken.
 */
class LiveTvSportsPickedChannelsTest {

    private fun channel(key: String, name: String = key.substringAfterLast('|')) = LiveTvChannel(
        id = key,
        name = name,
        streamUrl = "https://example.invalid/$key.ts",
    )

    @Test
    fun `a stable id is the playlist and the tvg-id`() {
        assertEquals("pl1|SkySportsF1.uk", LiveTvSportsPickedChannels.stableId("pl1|SkySportsF1.uk|Sky Sports F1"))
    }

    @Test
    fun `a channel with no tvg-id has no stable id`() {
        // Nothing reliable to match on: guessing would risk pointing the pick at another channel.
        assertNull(LiveTvSportsPickedChannels.stableId("pl1||Some Channel"))
    }

    @Test
    fun `a portal channel has no stable id`() {
        // Portal keys are built from the portal's own ids and do not change on rename.
        assertNull(LiveTvSportsPickedChannels.stableId("pl1|stalker|12345"))
    }

    @Test
    fun `a key that is not in the three-part shape has no stable id`() {
        assertNull(LiveTvSportsPickedChannels.stableId("nonsense"))
        assertNull(LiveTvSportsPickedChannels.stableId("pl1|only-two"))
    }

    @Test
    fun `a renamed channel keeps its pick`() {
        val settings = LiveTvSportsSettings(networkChannels = mapOf("Sky F1" to "pl1|SkySportsF1.uk|Sky Sports F1"))
        // The provider renames it; the key changes, the tvg-id does not.
        val channels = listOf(channel("pl1|SkySportsF1.uk|Sky Sports F1 HD", "Sky Sports F1 HD"))
        val resolved = LiveTvSportsPickedChannels.resolve(settings, channels)
        assertEquals("pl1|SkySportsF1.uk|Sky Sports F1 HD", resolved.networkChannels["Sky F1"])
    }

    @Test
    fun `the copy closest to the old name wins`() {
        // Three copies under one tvg-id, as every provider ships them.
        val settings = LiveTvSportsSettings(teamChannels = mapOf("Arsenal" to "pl1|Arsenal.tv|Arsenal TV"))
        val channels = listOf(
            channel("pl1|Arsenal.tv|Arsenal TV SD 576", "Arsenal TV SD 576"),
            channel("pl1|Arsenal.tv|Arsenal TV", "Arsenal TV"),
            channel("pl1|Arsenal.tv|Arsenal TV UHD", "Arsenal TV UHD"),
        )
        val resolved = LiveTvSportsPickedChannels.resolve(settings, channels)
        assertEquals("pl1|Arsenal.tv|Arsenal TV", resolved.teamChannels["Arsenal"])
    }

    @Test
    fun `a pick whose channel is gone and has no replacement is left alone`() {
        // Left as-is rather than deleted: the channel may come back, and deleting would lose the
        // viewer's choice for good.
        val settings = LiveTvSportsSettings(leagueChannels = mapOf("NFL" to "pl1|NFL.us|NFL Network"))
        val resolved = LiveTvSportsPickedChannels.resolve(settings, listOf(channel("pl2|Other|Other")))
        assertEquals("pl1|NFL.us|NFL Network", resolved.leagueChannels["NFL"])
    }

    @Test
    fun `a pick that is still present is untouched`() {
        val settings = LiveTvSportsSettings(networkChannels = mapOf("Sky F1" to "pl1|SkySportsF1.uk|Sky Sports F1"))
        val channels = listOf(channel("pl1|SkySportsF1.uk|Sky Sports F1"))
        val resolved = LiveTvSportsPickedChannels.resolve(settings, channels)
        assertTrue(resolved === settings, "nothing changed, so the same instance comes back")
    }

    @Test
    fun `settings with no picks are returned untouched`() {
        val settings = LiveTvSportsSettings()
        assertTrue(LiveTvSportsPickedChannels.resolve(settings, emptyList()) === settings)
    }

    @Test
    fun `an event pick keeps the programme part of its value`() {
        // An event pick's value is "<channel>|<programme>"; only the channel half is rewritten.
        val settings = LiveTvSportsSettings(
            eventChannels = mapOf("Arsenal v Chelsea" to "pl1|SkySportsPL.uk|Sky Sports PL|evt-99"),
        )
        val channels = listOf(channel("pl1|SkySportsPL.uk|Sky Sports Premier League", "Sky Sports Premier League"))
        val resolved = LiveTvSportsPickedChannels.resolve(settings, channels)
        assertEquals(
            "pl1|SkySportsPL.uk|Sky Sports Premier League|evt-99",
            resolved.eventChannels["Arsenal v Chelsea"],
        )
    }

    @Test
    fun `every kind of pick is recovered in one pass`() {
        val settings = LiveTvSportsSettings(
            eventChannels = mapOf("e" to "pl1|EV.uk|Event|p1"),
            networkChannels = mapOf("n" to "pl1|NET.uk|Network"),
            teamChannels = mapOf("t" to "pl1|TEAM.uk|Team TV"),
            leagueChannels = mapOf("l" to "pl1|LG.uk|League TV"),
        )
        val channels = listOf(
            channel("pl1|EV.uk|Event HD", "Event HD"),
            channel("pl1|NET.uk|Network HD", "Network HD"),
            channel("pl1|TEAM.uk|Team TV HD", "Team TV HD"),
            channel("pl1|LG.uk|League TV HD", "League TV HD"),
        )
        val resolved = LiveTvSportsPickedChannels.resolve(settings, channels)
        assertEquals("pl1|EV.uk|Event HD|p1", resolved.eventChannels["e"])
        assertEquals("pl1|NET.uk|Network HD", resolved.networkChannels["n"])
        assertEquals("pl1|TEAM.uk|Team TV HD", resolved.teamChannels["t"])
        assertEquals("pl1|LG.uk|League TV HD", resolved.leagueChannels["l"])
    }

    @Test
    fun `every picked key is reported once`() {
        val settings = LiveTvSportsSettings(
            eventChannels = mapOf("e" to "pl1|EV.uk|Event|p1"),
            networkChannels = mapOf("n" to "pl1|NET.uk|Network"),
            teamChannels = mapOf("t" to "pl1|NET.uk|Network"), // the same channel picked twice
            leagueChannels = mapOf("l" to "pl1|LG.uk|League TV"),
        )
        assertEquals(
            setOf("pl1|EV.uk|Event", "pl1|NET.uk|Network", "pl1|LG.uk|League TV"),
            LiveTvSportsPickedChannels.keys(settings),
        )
    }
}
