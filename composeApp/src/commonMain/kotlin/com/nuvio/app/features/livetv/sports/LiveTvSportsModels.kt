package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlinx.serialization.Serializable

/**
 * The Sports page's model, ported from the reference `sports/SportsModels.kt`.
 *
 * A league is either two teams playing (the usual case) or one event with many competitors — a
 * race, a golf tournament, a fight card — and the two are laid out differently everywhere, so
 * [LeagueKind] is carried on the league rather than guessed per event.
 */
enum class Sport(val label: String, val icon: String) {
    AMERICAN_FOOTBALL("American Football", "🏈"),
    BASKETBALL("Basketball", "🏀"),
    HOCKEY("Hockey", "🏒"),
    BASEBALL("Baseball", "⚾"),
    FOOTBALL("Football", "⚽"),
    RUGBY("Rugby", "🏉"),
    FIGHTING("Fighting", "🥊"),
    RACING("Racing", "🏁"),
    GOLF("Golf", "⛳"),
    TENNIS("Tennis", "🎾"),
    CRICKET("Cricket", "🏏"),
    DARTS("Darts", "🎯"),
    SNOOKER("Snooker", "🎱"),
    WRESTLING("Wrestling", "💪"),
    AUSSIE_RULES("Aussie Rules", "🏉"),
    VOLLEYBALL("Volleyball", "🏐"),
    LACROSSE("Lacrosse", "🥍"),
    GAELIC("Gaelic Games", "☘️"),
    NETBALL("Netball", "🤾"),
    OTHER("More Sports", "🏅"),
    ;

    /** Home team first with "v" (UK style) instead of away team first with "at" (US style). */
    val homeFirst: Boolean
        get() = this == FOOTBALL || this == RUGBY || this == CRICKET || this == AUSSIE_RULES
}

/** How a league's events look: two teams, or one event with many competitors (a race, a fight card). */
enum class LeagueKind { TEAMS, EVENT }

/**
 * One competition the Sports page knows about.
 *
 * [espnPath] is its ESPN feed ("football/nfl"), or null for one found only in the TV guide.
 * [guideWords] is how guides usually name it, used to find it in the guide. [regions] is where
 * it is shown and suggested by default.
 */
data class League(
    val id: String,
    val sport: Sport,
    val name: String,
    val short: String,
    val espnPath: String? = null,
    val kind: LeagueKind = LeagueKind.TEAMS,
    val guideWords: List<String> = emptyList(),
    val regions: Set<String> = ALL_REGIONS,
    /** Usual length in minutes, for "ends about" times and the time bar. */
    val minutes: Int = 180,
    /** College sports: guides name the school ("Michigan"), not the nickname. */
    val schoolNames: Boolean = false,
    /** Extra ESPN query (college: every game, not only the ranked ones). */
    val espnQuery: String = "",
    /** A sport found only through the TV guide (darts, snooker…): these words in a live show's title. */
    val guideOnly: Boolean = false,
    /** sporting-events.org dataset for event dates (guide-only sports). */
    val fixtureSlug: String? = null,
    /** Badge colour for the league tag. */
    val color: Long = 0xFF2A2F3A,
    /**
     * Guide-only shows that are live without saying so (wrestling's weekly shows: guides call them
     * "WWE SmackDown", not "Live: …"). Repeats and highlights are still left out.
     */
    val liveByDefault: Boolean = false,
    /** National teams (England, France, USA…): following one covers all their competitions. */
    val national: Boolean = false,
    /** Women's national teams: their own countries list (ESPN's England women aren't England men). */
    val women: Boolean = false,
) {
    /** National leagues that share a countries list: same sport, men's or women's. */
    val nationalGroup: String
        get() = sport.name + if (women) "|w" else ""

    companion object {
        val ALL_REGIONS: Set<String> = setOf("US", "UK", "IE", "CA", "AU", "OTHER")
    }
}

/** A team (or athlete) as the feeds describe it. */
data class TeamInfo(
    val leagueId: String,
    val id: String,
    val name: String,
    val fullName: String,
    val abbr: String,
    val location: String? = null,
    val color: Long? = null,
    val altColor: Long? = null,
    val logo: String? = null,
    val record: String? = null,
) {
    val key: String
        get() = "$leagueId:$id"
}

/** One side of a game: who, and the score when there is one. */
data class Side(
    val team: TeamInfo,
    val score: String? = null,
    val record: String? = null,
    val winner: Boolean = false,
    val home: Boolean = false,
    /** Score per quarter / period / inning / half. */
    val periods: List<String> = emptyList(),
)

enum class GameState { PRE, LIVE, POST, OFF }

/** One line of a race result or leaderboard: "1", "Kyle Larson", "-12" (golf) or null. */
data class Standing(val pos: String, val name: String, val detail: String? = null)

/** One session of a race weekend ("Practice 1", "Qualifying", "Race"), with its own time. */
data class EventSession(
    val label: String,
    val startMs: Long,
    val minutes: Int,
    val race: Boolean = false,
)

enum class EventSource { ESPN, GUIDE, FIXTURES }

data class SportsEvent(
    val id: String,
    val leagueId: String,
    val startMs: Long,
    /** False for events that come with a date only (no start time). */
    val hasTime: Boolean = true,
    val state: GameState,
    val title: String,
    val subtitle: String? = null,
    /** "3rd · 4:12", "72'", "Final", "Halftime"… (the start time is worked out on screen). */
    val status: String? = null,
    val away: Side? = null,
    val home: Side? = null,
    val broadcasts: List<String> = emptyList(),
    /** "DET ball · 2nd & 7 at CHI 38". */
    val situation: String? = null,
    val source: EventSource = EventSource.ESPN,
    /** Game progress from the game clock (0..1), when the feed gives it. */
    val progress: Float? = null,
    /** Guide events: the channels showing it (already known). */
    val guideHits: List<GuideHit> = emptyList(),
    /** ESPN's own id for the game (for its scoring plays). */
    val espnId: String? = null,
    /** Short note on event cards ("Day 4 of 7", "Main card"). */
    val note: String? = null,
    /** When it ends, when known (shows found in the guide). */
    val endMs: Long? = null,
    /** A name you follow that this show mentions ("Luke Littler"). */
    val word: String? = null,
    /** A race's finishing (or running) order, a golf leaderboard: position, name, detail. */
    val standings: List<Standing> = emptyList(),
    /** A few lines about the event (wrestling shows, from TheSportsDB). */
    val about: String? = null,
    /** A race weekend's sessions, in time order (the event itself is the next or live one). */
    val sessions: List<EventSession> = emptyList(),
) {
    val sides: List<Side>
        get() = listOfNotNull(away, home)

    val hasScore: Boolean
        get() = (state == GameState.LIVE || state == GameState.POST) &&
            sides.size == 2 && sides.all { !it.score.isNullOrBlank() }

    /** The two sides in the order people say them: "Bears at Lions", "Liverpool v Man City". */
    fun ordered(sport: Sport): List<Side> =
        if (sport.homeFirst) listOfNotNull(home, away) else listOfNotNull(away, home)
}

/**
 * A guide programme that looks like it is showing [event].
 *
 * The reference carries the channel and programme together in a `Pair`; a named type keeps the
 * two attached and lets the reason survive with it.
 */
data class GuideHit(
    val channelKey: String,
    val program: LiveTvEpgProgram,
)

/** A channel that's showing (or probably showing) an event, and why we think so. */
data class ChannelMatch(
    val channelKey: String,
    val score: Int,
    val how: String,
    val program: LiveTvEpgProgram? = null,
    val quality: String? = null,
    val catchup: Boolean = false,
) {
    /** Confident enough to offer as "watch this" without asking. */
    val sure: Boolean
        get() = score >= 80
}

/** A team you follow, with enough saved to show it before the feeds have loaded. */
@Serializable
data class FollowedTeam(
    val leagueId: String,
    val teamId: String,
    val name: String,
    val abbr: String,
    val color: Long? = null,
    val logo: String? = null,
) {
    val key: String
        get() = "$leagueId:$teamId"
}

/**
 * "Remind me" on a game.
 *
 * [autoSwitch] switches to the game when it starts; null means "as the Sports settings say", so
 * a global change is not overridden by every reminder made before it.
 */
data class SportsReminder(
    val eventId: String,
    val title: String,
    val startMs: Long,
    val autoSwitch: Boolean? = null,
)

/** A single game you asked score alerts for (its scores and the final result), without following its teams. */
data class GameAlertPick(
    val eventId: String,
    val leagueId: String,
    val startMs: Long,
)
