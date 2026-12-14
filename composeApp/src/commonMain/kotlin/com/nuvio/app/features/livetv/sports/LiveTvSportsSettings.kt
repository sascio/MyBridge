package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Sports preferences and follows, ported from the reference `SportsSettings` / `SportsFollows`.
 *
 * The JSON keys are kept exactly as the reference wrote them. They are short and opaque
 * (`onlyMyChannels`, `e`/`t`/`s` on a reminder) and, more importantly, they are what an existing
 * install already has on disk: renaming one would silently reset that preference for every
 * viewer who had set it.
 */
@Serializable
data class LiveTvSportsSettings(
    val showInSidebar: Boolean = true,
    /** "" = from the device's own country. */
    val region: String = "",
    val hideScores: Boolean = false,
    /**
     * Score Delay: scores, clocks and results show this many seconds late, to match an IPTV
     * stream's delay (0 = off). A stream is typically 20–40 seconds behind the live game, so
     * showing the real score spoils a goal the viewer has not seen yet.
     */
    val scoreDelaySeconds: Int = 30,
    val scoreOnInfoBar: Boolean = true,
    /** The pin button on Live TV's info bar and the pinned scoreboards in the corner. */
    val pinnedScores: Boolean = true,
    val bestChannelFirst: Boolean = true,
    val remindMyTeams: Boolean = true,
    /** Minutes before the start (0 = at the start). */
    val remindMinutes: Int = 15,
    /** When a reminder goes off: switch to the game by itself, about a minute before it starts. */
    val autoSwitch: Boolean = false,
    val scoringAlerts: Boolean = false,
    /** Leave out games none of your channels show (games of teams you follow always show). */
    @SerialName("onlyMyChannels") val onlyOnMyChannels: Boolean = false,
    /** The video window on the Sports page (games play there; off: the full-width layout). */
    val videoWindow: Boolean = true,
    /** Leagues taken off the Sports page. */
    val hiddenLeagues: Set<String> = emptySet(),
    /** A network as ESPN names it (lowercase) → the channel you picked for it. */
    val networkChannels: Map<String, String> = emptyMap(),
    /** Event id → "channelKey|startMs": the channel you picked for that game. */
    val eventChannels: Map<String, String> = emptyMap(),
    /** "eventId|channelKey": channels you said aren't showing that game. */
    val blocked: Set<String> = emptySet(),
    /** A team ("family|team id", see [LiveTvSportsCatalog.teamFamily]) → the channel for all its games. */
    val teamChannels: Map<String, String> = emptyMap(),
    /** A competition (league id: Formula 1, PGA Tour…) → the channel that shows all of its events. */
    val leagueChannels: Map<String, String> = emptyMap(),
    /** Channel groups (lowercase names) whose channels go to the top of every game's list. */
    val preferredGroups: Set<String> = emptySet(),
    /** "Channels from" on the game page ("" = all). */
    val channelRegion: String = "",
    /** League Networks: a network's id → the channel you picked for it. */
    val leagueNetworkChannels: Map<String, String> = emptyMap(),
) {
    fun toJson(): String = sportsJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(raw: String?): LiveTvSportsSettings {
            if (raw.isNullOrBlank()) return LiveTvSportsSettings()
            return runCatching { sportsJson.decodeFromString(serializer(), raw) }
                .getOrElse { LiveTvSportsSettings() }
                // A saved negative delay would show scores in the past; clamp it on the way in,
                // as the reference does when it reads the value.
                .let { if (it.scoreDelaySeconds < 0) it.copy(scoreDelaySeconds = 0) else it }
        }
    }
}

@Serializable
data class LiveTvSportsFollows(
    val teams: List<FollowedTeam> = emptyList(),
    /** Whole leagues (every game), by league id. */
    val leagues: Set<String> = emptySet(),
    /** Names to look for in the guide ("Luke Littler"). */
    val words: List<String> = emptyList(),
    val reminders: List<SportsReminderJson> = emptyList(),
    /** True once Pick Your Teams has been seen (it opens by itself the first time otherwise). */
    val setUp: Boolean = false,
    /** Leagues with their own button in the Sports top bar (and a row under My Teams), in order. */
    val pins: List<String> = emptyList(),
    /** Leagues taken off the top bar (not added back by themselves when you follow a team there). */
    val unpinned: Set<String> = emptySet(),
    /**
     * The order of My Sports' rows (Arrange My Sports): "t:" + a team's key, "l:" + a league id,
     * "w:" + a name. Rows not in it (followed since) go after, in the order they were followed.
     */
    val order: List<String> = emptyList(),
    /** Single games with score alerts on (Score alerts on the game page). */
    val alertGames: List<GameAlertPickJson> = emptyList(),
) {
    val isEmpty: Boolean
        get() = teams.isEmpty() && leagues.isEmpty() && words.isEmpty() && pins.isEmpty()

    /**
     * Whether [teamId] is followed in [leagueId] or in any competition it also plays in.
     *
     * A football club's id is the same in the Premier League, the Champions League and the cups,
     * and a country's is the same in the World Cup, qualifiers and friendlies. Following a team
     * once therefore covers every competition, which is what a viewer expects.
     */
    fun followsTeam(leagueId: String, teamId: String?): Boolean {
        if (teamId == null) return false
        val family = LiveTvSportsCatalog.teamFamily(leagueId)
        return teams.any {
            it.teamId == teamId &&
                (it.leagueId == leagueId || LiveTvSportsCatalog.teamFamily(it.leagueId) == family)
        }
    }

    /** The followed team [team] is, if any. */
    fun followedTeam(team: TeamInfo): FollowedTeam? {
        val family = LiveTvSportsCatalog.teamFamily(team.leagueId)
        return teams.firstOrNull {
            it.teamId == team.id &&
                (it.leagueId == team.leagueId || LiveTvSportsCatalog.teamFamily(it.leagueId) == family)
        }
    }

    fun toJson(): String = sportsJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(raw: String?): LiveTvSportsFollows {
            if (raw.isNullOrBlank()) return LiveTvSportsFollows()
            return runCatching { sportsJson.decodeFromString(serializer(), raw) }
                .getOrElse { LiveTvSportsFollows() }
        }
    }
}

/** A reminder as stored. Separate from [SportsReminder] so a nullable [autoSwitch] round-trips. */
@Serializable
data class SportsReminderJson(
    @SerialName("e") val eventId: String,
    @SerialName("t") val title: String,
    @SerialName("s") val startMs: Long,
    /** Absent means "as the settings say"; present pins the choice made with the reminder. */
    @SerialName("a") val autoSwitch: Boolean? = null,
) {
    fun toModel() = SportsReminder(eventId, title, startMs, autoSwitch)

    companion object {
        fun of(reminder: SportsReminder) =
            SportsReminderJson(reminder.eventId, reminder.title, reminder.startMs, reminder.autoSwitch)
    }
}

@Serializable
data class GameAlertPickJson(
    @SerialName("e") val eventId: String,
    @SerialName("l") val leagueId: String,
    @SerialName("s") val startMs: Long,
) {
    fun toModel() = GameAlertPick(eventId, leagueId, startMs)

    companion object {
        fun of(pick: GameAlertPick) = GameAlertPickJson(pick.eventId, pick.leagueId, pick.startMs)
    }
}

/** One of your saved channel links (Settings → Sports → Your Channel Links). */
data class ChannelLink(
    val kind: Kind,
    /** The saved key: network name, "family|team id", league id or game id. */
    val key: String,
    val label: String,
    /** null: that channel isn't in your playlists any more. */
    val channelName: String?,
) {
    enum class Kind(val heading: String) {
        NETWORK("Networks"),
        TEAM("Teams"),
        LEAGUE("Leagues and events"),
        GAME("Single games"),
    }

    companion object {
        /** Words that stay lower case in a network name ("ESPN Plus", not "ESPN PLUS"). */
        private val words = setOf(
            "plus", "one", "two", "news", "golf", "the", "and", "of", "sport", "sports",
            "main", "max", "box", "arena", "now", "play", "live",
        )

        /** A network as saved (lowercase) back into a readable name: "espn plus" → "ESPN Plus". */
        fun networkLabel(network: String): String = network.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                when {
                    word.any { it.isDigit() } && word.length <= 4 -> word.uppercase()
                    word.length <= 4 && word !in words -> word.uppercase()
                    else -> word.replaceFirstChar { it.uppercase() }
                }
            }
    }
}

internal val sportsJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}
