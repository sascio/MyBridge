package com.nuvio.app.features.livetv.sports

/**
 * League tables, ported from the reference `SportsStandings`.
 *
 * ESPN's tables for the leagues it covers (any sport with one, plus the F1, NASCAR and IndyCar
 * driver championships) and TheSportsDB's for the rest.
 *
 * The interesting part is not the fetching but the shape: a feed gives divisions inside
 * conferences, in an order that is not always meaningful (NBA divisions arrive worst-first), and
 * with columns that differ by sport. This turns that into the three views a viewer thinks in —
 * division, conference, whole league — and a table whose columns are the ones the feed actually
 * filled in.
 */

/** A column of the table: [key] picks the value from a row, [label] heads it ("W", "GD", "PTS"). */
data class StandingsColumn(val key: String, val label: String)

/** What a place in the table leads to (Champions League, relegation…), with its colour. */
data class StandingsZone(val label: String, val color: Long)

data class StandingsRow(
    /** The team's (or driver's) id in its feed. */
    val id: String,
    val name: String,
    val shortName: String,
    val abbr: String,
    val logo: String?,
    val pos: Int,
    /** Column key -> what to show. */
    val values: Map<String, String>,
    /** Last results, oldest first ("WDLWW"), when known. */
    val form: String? = null,
    val zone: StandingsZone? = null,
    /** US sports: "x" clinched a playoff place, "y" the division, "z" first in the conference, "e" out. */
    val clincher: String? = null,
    val clincherText: String? = null,
    /** Playoff seed (US sports), when given. */
    val seed: Int? = null,
    /** Places moved since the last round: + up, - down. */
    val change: Int? = null,
    val record: String? = null,
    val home: String? = null,
    val road: String? = null,
    val streak: String? = null,
    /** Win % (US sports) or points (tables), for sorting a merged view. */
    val sortValue: Double = 0.0,
    /** A driver, not a team. */
    val athlete: Boolean = false,
    /** The team's colours (from its league's team list), for its row. */
    val color: Long? = null,
    val altColor: Long? = null,
)

/** A division, a conference, a group, or the whole league. [parent]: its conference, if any. */
data class StandingsGroup(val name: String, val parent: String?, val rows: List<StandingsRow>)

enum class StandingsView { DIVISION, CONFERENCE, LEAGUE }

enum class StandingsKind {
    /** Points tables (football, rugby, Aussie rules…): P W D L GD PTS. */
    TABLE,

    /** US sports: W L PCT GB STRK. */
    RECORD,

    /** Hockey: GP W L OTL PTS. */
    HOCKEY,

    /** Drivers' championship. */
    RACING,
}

data class Standings(
    val leagueId: String,
    val season: String?,
    val kind: StandingsKind,
    val columns: List<StandingsColumn>,
    /** The smallest groups the feed gives (divisions, or the league's single table). */
    val groups: List<StandingsGroup>,
    val source: String,
    val fetchedAt: Long,
) {
    /** The conferences (AFC, NFC…), when the groups have them. */
    val conferences: List<String>
        get() = groups.mapNotNull { it.parent }.distinct()

    /** True when there are divisions inside conferences (Division / Conference / League make sense). */
    val hasDivisions: Boolean
        get() = conferences.isNotEmpty()

    /** The groups for a view: divisions of one conference, a whole conference, or the league. */
    fun view(view: StandingsView, conference: String?): List<StandingsGroup> {
        if (!hasDivisions) return groups
        // An unknown conference falls back to the first rather than showing nothing, so a
        // remembered selection that no longer exists does not empty the screen.
        val conf = conference?.takeIf { it in conferences } ?: conferences.first()
        return when (view) {
            StandingsView.DIVISION -> groups.filter { it.parent == conf }
            StandingsView.CONFERENCE -> listOf(
                merged(conf, groups.filter { it.parent == conf }.flatMap { it.rows }, bySeed = true),
            )
            StandingsView.LEAGUE -> listOf(
                merged(
                    LiveTvSportsCatalog.league(leagueId)?.name ?: "League",
                    groups.flatMap { it.rows },
                    bySeed = false,
                ),
            )
        }
    }

    private fun merged(name: String, rows: List<StandingsRow>, bySeed: Boolean): StandingsGroup {
        // Only sort by seed when every row has one; a partial set would put the seeded rows in
        // order and the rest nowhere in particular.
        val sorted = if (bySeed && rows.all { it.seed != null }) {
            rows.sortedBy { it.seed }
        } else {
            rows.sortedByDescending { it.sortValue }
        }
        return StandingsGroup(name, null, sorted.mapIndexed { index, row -> row.copy(pos = index + 1) })
    }

    /** Where [teamId] is: its group and row (in the smallest groups). */
    fun find(teamId: String): Pair<StandingsGroup, StandingsRow>? {
        for (group in groups) {
            group.rows.firstOrNull { it.id == teamId }?.let { return group to it }
        }
        return null
    }

    /** "2nd in Premier League", "1st in AFC West", for a team's row header. */
    fun placeText(teamId: String): String? {
        val (group, row) = find(teamId) ?: return null
        val where = when {
            groups.size == 1 -> LiveTvSportsCatalog.league(leagueId)?.name ?: group.name
            else -> shortGroupName(group.name)
        }
        return ordinal(row.pos) + " in " + where
    }

    /**
     * Playoff lines for a merged conference (or league) view: after these places, a line
     * ("Playoffs", "Play-In"). Only for US leagues with seeds.
     */
    fun playoffLines(view: StandingsView): List<Pair<Int, String>> {
        val conferenceView = (hasDivisions && view == StandingsView.CONFERENCE) || (!hasDivisions && groups.size > 1)
        val leagueView = !hasDivisions && groups.size == 1
        return when (leagueId) {
            "football/nfl" -> if (conferenceView) listOf(7 to "Playoff line") else emptyList()
            "basketball/nba" -> if (conferenceView) listOf(6 to "Playoffs", 10 to "Play-In") else emptyList()
            "hockey/nhl" -> if (conferenceView) listOf(8 to "Playoff line") else emptyList()
            "baseball/mlb" -> if (conferenceView) listOf(6 to "Playoff line") else emptyList()
            "soccer/usa.1" -> if (conferenceView || groups.size > 1) listOf(9 to "Playoff line") else emptyList()
            "basketball/wnba" -> if (leagueView || view == StandingsView.LEAGUE) listOf(8 to "Playoff line") else emptyList()
            else -> emptyList()
        }
    }

    companion object {
        /**
         * "1st", "2nd", "3rd", "4th" … "11th", "12th", "13th" … "21st".
         *
         * The teens are the trap: 11, 12 and 13 take "th", not "st", "nd" and "rd", and a table
         * that says "11st" reads as broken.
         */
        fun ordinal(n: Int): String {
            val suffix = if (n % 100 in 11..13) {
                "th"
            } else {
                when (n % 10) {
                    1 -> "st"
                    2 -> "nd"
                    3 -> "rd"
                    else -> "th"
                }
            }
            return "$n$suffix"
        }

        /** "American Football Conference" -> "AFC"; "AFC West" stays. */
        fun shortGroupName(name: String): String = when (name) {
            "American Football Conference" -> "AFC"
            "National Football Conference" -> "NFC"
            "American League" -> "AL"
            "National League" -> "NL"
            else -> name
        }

        /** The ESPN address for [league]'s standings (US leagues by division). */
        fun espnUrl(league: League): String? {
            val path = league.espnPath ?: return null
            val divisions = path in setOf("football/nfl", "basketball/nba", "hockey/nhl", "baseball/mlb")
            return "https://site.api.espn.com/apis/v2/sports/$path/standings" + if (divisions) "?level=3" else ""
        }
    }
}
