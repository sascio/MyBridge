package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveTvSportsPlayersTest {
    private fun json(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun `an index entry keeps its id, name, aliases and league`() {
        val index = LiveTvSportsPlayers.parseIndex(
            json("""{"teams":[{"id":"133604","n":"Arsenal","a":["Arsenal FC","The Gunners"],"l":"English Premier League"}]}"""),
        )
        assertEquals(1, index.size)
        assertEquals("133604", index[0].id)
        assertEquals("Arsenal", index[0].name)
        assertEquals(listOf("Arsenal FC", "The Gunners"), index[0].others)
        assertEquals("English Premier League", index[0].league)
    }

    @Test
    fun `an entry with no name or id is dropped`() {
        val index = LiveTvSportsPlayers.parseIndex(
            json("""{"teams":[{"id":"","n":"Arsenal"},{"id":"1","n":""},{"id":"2","n":"Chelsea"}]}"""),
        )
        assertEquals(listOf("Chelsea"), index.map { it.name })
    }

    @Test
    fun `a roster skips players with no name`() {
        val roster = LiveTvSportsPlayers.parseRoster(
            json(
                """{"players":[
                    {"id":"1","n":"Bukayo Saka","num":"7","pos":"Forward","nat":"England","born":"2001-09-05"},
                    {"id":"2","n":""},
                    {"id":"3","n":"Martin Odegaard","num":"8","pos":"Midfielder"}
                ]}""",
            ),
        )
        assertEquals(listOf("Bukayo Saka", "Martin Odegaard"), roster.players.map { it.name })
        assertEquals("7", roster.players[0].number)
        assertEquals("Forward", roster.players[0].position)
        assertEquals("England", roster.players[0].country)
        assertEquals("2001-09-05", roster.players[0].born)
    }

    @Test
    fun `a blank field reads as absent`() {
        val roster = LiveTvSportsPlayers.parseRoster(
            json("""{"players":[{"id":"1","n":"Saka","num":"  ","pos":"Forward"}]}"""),
        )
        assertNull(roster.players[0].number)
    }

    @Test
    fun `a team is found by its full name`() {
        val index = listOf(
            LiveTvSportsPlayers.Entry("1", "Chelsea", emptyList(), "English Premier League"),
            LiveTvSportsPlayers.Entry("2", "Arsenal FC", listOf("Arsenal"), "English Premier League"),
        )
        val team = TeamInfo(leagueId = "soccer/eng.1", id = "a", name = "Arsenal", fullName = "Arsenal FC", abbr = "ARS")
        assertEquals("2", LiveTvSportsPlayers.find(team, index)?.id)
    }

    @Test
    fun `a team is found by one of its aliases`() {
        val index = listOf(
            LiveTvSportsPlayers.Entry("2", "Arsenal FC", listOf("The Gunners"), "English Premier League"),
        )
        val team = TeamInfo(leagueId = "soccer/eng.1", id = "a", name = "The Gunners", fullName = "The Gunners", abbr = "GUN")
        assertEquals("2", LiveTvSportsPlayers.find(team, index)?.id)
    }

    @Test
    fun `two teams of one name are told apart by their league`() {
        val index = listOf(
            LiveTvSportsPlayers.Entry("1", "United", emptyList(), "Major League Soccer"),
            LiveTvSportsPlayers.Entry("2", "United", emptyList(), "English Premier League"),
        )
        val team = TeamInfo(leagueId = "soccer/eng.1", id = "a", name = "United", fullName = "United", abbr = "UNI")
        assertEquals("2", LiveTvSportsPlayers.find(team, index)?.id)
    }

    @Test
    fun `a team in no index is not found`() {
        val team = TeamInfo(leagueId = "soccer/eng.1", id = "a", name = "Nowhere", fullName = "Nowhere", abbr = "NOW")
        assertNull(LiveTvSportsPlayers.find(team, emptyList()))
    }

    @Test
    fun `football positions come in the order a team sheet uses`() {
        val players = listOf(
            Player("1", "Striker", position = "Forward"),
            Player("2", "Keeper", position = "Goalkeeper"),
            Player("3", "Back", position = "Defender"),
            Player("4", "Mid", position = "Midfielder"),
        )
        assertEquals(
            listOf("Goalkeeper", "Defender", "Midfielder", "Forward"),
            LiveTvSportsPlayers.grouped(players).map { it.first },
        )
    }

    @Test
    fun `a player with no position is grouped as others`() {
        val players = listOf(Player("1", "Mystery"), Player("2", "Keeper", position = "Goalkeeper"))
        assertEquals(listOf("Goalkeeper", "Others"), LiveTvSportsPlayers.grouped(players).map { it.first })
    }

    @Test
    fun `players within a group are sorted by number then name`() {
        val players = listOf(
            Player("1", "Zed", number = "9", position = "Forward"),
            Player("2", "Amy", number = "7", position = "Forward"),
            Player("3", "Bob", number = null, position = "Forward"),
        )
        assertEquals(listOf("Amy", "Zed", "Bob"), LiveTvSportsPlayers.grouped(players)[0].second.map { it.name })
    }

    @Test
    fun `a photo is asked for in a smaller size`() {
        val photo = "https://r2.thesportsdb.com/images/media/player/thumb/abc.jpg"
        assertEquals("$photo/small", Player("1", "A", photo = photo).smallPhoto())
    }

    @Test
    fun `a photo already small is left alone`() {
        val photo = "https://r2.thesportsdb.com/images/media/player/thumb/abc.jpg/small"
        assertEquals(photo, Player("1", "A", photo = photo).smallPhoto())
        val medium = "https://x/y/medium"
        assertEquals(medium, Player("1", "A", photo = medium).smallPhoto())
    }

    @Test
    fun `a player with no photo has no smaller one`() {
        assertNull(Player("1", "A").smallPhoto())
    }

    @Test
    fun `initials take the first letter of the first and last name`() {
        assertEquals("BS", Player("1", "Bukayo Saka").initials())
        assertEquals("MO", Player("1", "Martin Odegaard").initials())
    }

    @Test
    fun `one name gives one initial`() {
        assertEquals("P", Player("1", "Pele").initials())
        assertEquals("R", Player("1", "Ronaldinho").initials())
    }

    @Test
    fun `initials ignore extra spaces`() {
        assertEquals("BS", Player("1", "Bukayo  Saka").initials())
    }

    @Test
    fun `age counts whole years from a birth date`() {
        // Born 1994-10-14; a fixed "now" of 2026-12-01 is after that birthday.
        val p = Player("1", "A", born = "1994-10-14")
        assertEquals(32, p.age(nowMs = 1_796_083_200_000L))
    }

    @Test
    fun `age has not gone up before the birthday`() {
        // Born 1994-10-14; 2026-10-01 is before that year's birthday, so still 31.
        val p = Player("1", "A", born = "1994-10-14")
        assertEquals(31, p.age(nowMs = 1_790_812_800_000L))
    }

    @Test
    fun `an age outside ten to seventy reads as unknown`() {
        val ancient = Player("1", "A", born = "1899-01-01")
        assertNull(ancient.age(nowMs = 1_796_083_200_000L))
        val baby = Player("1", "A", born = "2026-01-01")
        assertNull(baby.age(nowMs = 1_796_083_200_000L))
    }

    @Test
    fun `a birth date that is not a date reads as unknown`() {
        assertNull(Player("1", "A", born = "not a date").age(nowMs = 1_796_083_200_000L))
        assertNull(Player("1", "A", born = "").age(nowMs = 1_796_083_200_000L))
        assertNull(Player("1", "A").age(nowMs = 1_796_083_200_000L))
    }
}
