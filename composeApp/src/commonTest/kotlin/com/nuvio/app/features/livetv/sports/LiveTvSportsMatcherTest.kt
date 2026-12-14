package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The matching engine, against the four ways it finds a game's channel.
 *
 * A test that only checked "some channel came back" would pass against a search for any word in
 * the title. Each of these fixes the reason as well as the channel: the guide's own show, the
 * channel's own name, ESPN's network, and the viewer's own pick each score differently, and the
 * score is what the game page ranks by.
 */
class LiveTvSportsMatcherTest {

    private val arsenal = TeamInfo("soccer/eng.1", "359", "Arsenal", "Arsenal FC", "ARS", location = "London")
    private val everton = TeamInfo("soccer/eng.1", "368", "Everton", "Everton", "EVE", location = "Liverpool")
    private val now = 1_700_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun channel(id: String, name: String, group: String = "Sports", number: Int? = null) =
        LiveTvChannel(id = id, name = name, streamUrl = "https://stream.example/$id", group = group, channelNumber = number)

    private fun game(
        id: String = "e1",
        leagueId: String = "soccer/eng.1",
        title: String = "Arsenal v Everton",
        startMs: Long = now + 2 * hour,
        state: GameState = GameState.PRE,
        home: Side? = Side(arsenal, home = true),
        away: Side? = Side(everton),
        broadcasts: List<String> = emptyList(),
        source: EventSource = EventSource.ESPN,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = startMs,
        state = state,
        title = title,
        home = home,
        away = away,
        broadcasts = broadcasts,
        source = source,
    )

    private fun program(title: String, startMs: Long, minutes: Long = 120, description: String? = null, category: String? = "Football") =
        LiveTvEpgProgram(
            title = title,
            startMillis = startMs,
            endMillis = startMs + minutes * minute,
            description = description,
            category = category,
        )

    private fun match(
        events: List<SportsEvent>,
        channels: List<LiveTvChannel>,
        guide: Map<String, List<LiveTvEpgProgram>> = emptyMap(),
        settings: LiveTvSportsSettings = LiveTvSportsSettings(),
        readGuide: Boolean = true,
    ) = LiveTvSportsMatcher.match(
        LiveTvSportsMatcher.Input(
            events = events,
            channels = channels,
            guide = LiveTvSportsMatcher.Guide(guide),
            settings = settings,
            now = now,
            readGuide = readGuide,
        ),
    )

    // ---- 1. the guide

    @Test
    fun `a guide show naming both teams finds its channel`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports Premier League")),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton", now + 2 * hour))),
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals(1, hits.size)
        assertEquals("c1", hits[0].channel.id)
        assertEquals(100, hits[0].score)
        assertTrue(hits[0].how.startsWith("Guide:"), "how was ${hits[0].how}")
        assertNotNull(hits[0].program)
    }

    @Test
    fun `a guide show for another game does not match`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports Premier League")),
            guide = mapOf("c1" to listOf(program("Liverpool v Chelsea", now + 2 * hour))),
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `a guide show that names the game only in its description still matches`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports Premier League")),
            guide = mapOf("c1" to listOf(program("Premier League Live", now + 2 * hour, description = "Arsenal v Everton from the Emirates"))),
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c1", hits[0].channel.id)
        assertTrue(hits[0].score >= 80, "score was ${hits[0].score}")
    }

    @Test
    fun `a replay in the guide is not a live game`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports Premier League")),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton Replay", now + 2 * hour))),
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `a guide show far from kick-off does not match`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports")),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton", now - 20 * hour))),
        )
        assertNull(result.matches["e1"])
    }

    // ---- 2. the channel's own name

    @Test
    fun `a channel named for both teams is found without a guide`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c9", "NFL 03: Arsenal @ Everton")),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c9", hits[0].channel.id)
        assertEquals("Channel name", hits[0].how)
        assertEquals(95, hits[0].score)
    }

    @Test
    fun `a channel named for only one team is not enough`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c9", "Arsenal TV")),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `a separator row in a playlist is never a game's channel`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c9", "##### ARSENAL EVERTON #####")),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    // ---- 3. the network ESPN lists

    @Test
    fun `a channel named for ESPN's network with a sports show on is found`() {
        val result = match(
            events = listOf(game(broadcasts = listOf("ESPN"))),
            channels = listOf(channel("c5", "ESPN HD")),
            guide = mapOf("c5" to listOf(program("Football Live", now + 2 * hour, category = "Sports event"))),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c5", hits[0].channel.id)
        assertEquals(62, hits[0].score)
        assertEquals("ESPN listed by ESPN", hits[0].how)
    }

    @Test
    fun `a channel named for ESPN with a news show on is not the game`() {
        val result = match(
            events = listOf(game(broadcasts = listOf("ESPN"))),
            channels = listOf(channel("c5", "ESPN HD")),
            guide = mapOf("c5" to listOf(program("SportsCenter", now + 2 * hour, category = "Sports news"))),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `FOX News is not the FOX that carries the game`() {
        val result = match(
            events = listOf(game(broadcasts = listOf("FOX"))),
            channels = listOf(channel("c6", "FOX News HD")),
            guide = mapOf("c6" to listOf(program("Football Live", now + 2 * hour))),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `a national network still counts with nothing listed at that time`() {
        val result = match(
            events = listOf(game(broadcasts = listOf("ESPN"))),
            channels = listOf(channel("c5", "ESPN HD")),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals(45, hits[0].score)
    }

    @Test
    fun `your own channel for a network counts even when no channel is named like it`() {
        val result = match(
            events = listOf(game(broadcasts = listOf("Apple TV"))),
            channels = listOf(channel("c7", "My Sports 1")),
            settings = LiveTvSportsSettings(networkChannels = mapOf("apple tv" to "c7")),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c7", hits[0].channel.id)
        assertEquals(75, hits[0].score)
        assertEquals("Your channel for Apple TV", hits[0].how)
    }

    // ---- 4. the viewer's own picks

    @Test
    fun `your pick for a game beats everything else`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(
                channel("c1", "Sky Sports Premier League"),
                channel("c2", "My Backup"),
            ),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton", now + 2 * hour))),
            settings = LiveTvSportsSettings(eventChannels = mapOf("e1" to "c2|start")),
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c2", hits[0].channel.id)
        assertEquals(200, hits[0].score)
        assertEquals("Your pick", hits[0].how)
        // The viewer's link decides the channel, so the guide is not searched for this game:
        // the reference skips that (slow) step once a game is linked.
        assertEquals(1, hits.size)
    }

    @Test
    fun `your channel for a competition covers every game in it`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c3", "Match Centre")),
            settings = LiveTvSportsSettings(leagueChannels = mapOf("soccer/eng.1" to "c3")),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c3", hits[0].channel.id)
        assertEquals(140, hits[0].score)
    }

    @Test
    fun `your channel for a team covers every game it plays`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c4", "Arsenal Club TV")),
            settings = LiveTvSportsSettings(teamChannels = mapOf(teamChannelKey("soccer/eng.1", "359") to "c4")),
            readGuide = false,
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("c4", hits[0].channel.id)
        assertEquals(150, hits[0].score)
        assertEquals("Your channel for Arsenal", hits[0].how)
    }

    @Test
    fun `a channel you said is wrong is left out`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports Premier League")),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton", now + 2 * hour))),
            settings = LiveTvSportsSettings(blocked = setOf("e1|c1")),
        )
        assertNull(result.matches["e1"])
    }

    // ---- ranking, quality and regions

    @Test
    fun `your group's channel is offered first, and the picture quality breaks a tie`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(
                channel("sd", "Sky Sports SD", group = "Other"),
                channel("fhd", "Sky Sports FHD", group = "My Sports"),
            ),
            guide = mapOf(
                "sd" to listOf(program("Arsenal v Everton", now + 2 * hour)),
                "fhd" to listOf(program("Arsenal v Everton", now + 2 * hour)),
            ),
            settings = LiveTvSportsSettings(preferredGroups = setOf("my sports")),
        )
        val hits = result.matches["e1"]
        assertNotNull(hits)
        assertEquals("fhd", hits[0].channel.id)
        assertEquals("FHD", hits[0].quality)
    }

    @Test
    fun `a channel's own name says its quality when the guide does not`() {
        assertEquals("4K", LiveTvSportsMatcher.nameQuality("Sky Sports UHD"))
        assertEquals("FHD", LiveTvSportsMatcher.nameQuality("Sky Sports FHD"))
        assertEquals("HD", LiveTvSportsMatcher.nameQuality("Sky Sports HD"))
        assertEquals("SD", LiveTvSportsMatcher.nameQuality("Sky Sports SD"))
        assertNull(LiveTvSportsMatcher.nameQuality("Sky Sports Premier League"))
    }

    @Test
    fun `copies of one channel are grouped together`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(
                channel("hd", "Sky Sports HD"),
                channel("fhd", "Sky Sports FHD"),
            ),
            guide = mapOf(
                "hd" to listOf(program("Arsenal v Everton", now + 2 * hour)),
                "fhd" to listOf(program("Arsenal v Everton", now + 2 * hour)),
            ),
        )
        val groups = LiveTvSportsMatcher.groupCopies(result.matches["e1"].orEmpty())
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].size)
    }

    @Test
    fun `a channel's region is read from its group, its name prefix and its tags`() {
        assertEquals("UK", LiveTvSportsMatcher.channelRegionCode(channel("a", "UK: Sky Sports 1", group = "Sports")))
        assertEquals("US", LiveTvSportsMatcher.channelRegionCode(channel("b", "ESPN", group = "USA Sports")))
        assertEquals("IE", LiveTvSportsMatcher.channelRegionCode(channel("c", "RTE [IE]", group = "Sports")))
        assertEquals("lang:es", LiveTvSportsMatcher.channelRegionCode(channel("d", "ES: Deportes", group = "Sports")))
    }

    // ---- what the reference keeps between searches

    @Test
    fun `a second search over the same guide gives the same answer`() {
        val channels = listOf(channel("c1", "Sky Sports Premier League"))
        val guide = mapOf("c1" to listOf(program("Arsenal v Everton", now + 2 * hour)))
        val first = match(listOf(game()), channels, guide)
        val second = match(listOf(game()), channels, guide)
        assertEquals(first.matches["e1"]?.map { it.channel.id }, second.matches["e1"]?.map { it.channel.id })
        assertEquals(first.matches["e1"]?.map { it.score }, second.matches["e1"]?.map { it.score })
    }

    @Test
    fun `a game that has finished long ago gets no new channel by name`() {
        val result = match(
            events = listOf(game(state = GameState.POST, startMs = now - 12 * hour)),
            channels = listOf(channel("c9", "Arsenal v Everton")),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `a game beyond the search window is left alone`() {
        val result = match(
            events = listOf(game(startMs = now + 80 * hour)),
            channels = listOf(channel("c9", "Arsenal v Everton")),
            readGuide = false,
        )
        assertNull(result.matches["e1"])
    }

    @Test
    fun `the summary says how many games and channels were searched`() {
        val result = match(
            events = listOf(game()),
            channels = listOf(channel("c1", "Sky Sports")),
            guide = mapOf("c1" to listOf(program("Arsenal v Everton", now + 2 * hour))),
        )
        assertTrue(result.summary.contains("1 games and events"), result.summary)
        assertTrue(result.summary.contains("1 channels searched"), result.summary)
    }
}
