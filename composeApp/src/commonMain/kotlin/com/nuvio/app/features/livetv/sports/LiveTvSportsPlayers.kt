package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One player on a team's page (from TheSportsDB, through the nuvio-data job's players files).
 *
 * Ported from the reference `SportsPlayers.kt`.
 */
data class Player(
    val id: String,
    val name: String,
    val number: String? = null,
    val position: String? = null,
    val country: String? = null,
    val born: String? = null,
    val height: String? = null,
    val weight: String? = null,
    val side: String? = null,
    val photo: String? = null,
    val bio: String? = null,
) {
    /**
     * Age today, from a birth date like 1994-10-14.
     *
     * Whole years, counting the day as reached only once the birthday has passed. Read by
     * epoch-day arithmetic rather than a calendar library: the port has no kotlinx-datetime at
     * compile time and the reference's LocalDate is JVM-only.
     */
    fun age(nowMs: Long = LiveTvSportsFeeds.currentTimeMillis()): Int? {
        val born = born?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val epochDays = LiveTvSportsTime.parseEpochDays(born) ?: return null
        val today = LiveTvSportsTime.floorDiv(nowMs, 86_400_000L)
        val (bYear, bMonth, bDay) = LiveTvSportsTime.civilFromDays(epochDays)
        val (tYear, tMonth, tDay) = LiveTvSportsTime.civilFromDays(today)
        var age = tYear - bYear
        if (tMonth < bMonth || (tMonth == bMonth && tDay < bDay)) age -= 1
        return age.takeIf { it in 10..70 }
    }

    /**
     * A smaller copy of the photo (TheSportsDB makes /small ones, 250 pixels).
     */
    fun smallPhoto(): String? = photo?.let {
        if (it.endsWith("/small") || it.endsWith("/medium") || it.endsWith("/tiny")) it else "$it/small"
    }

    /** Up to two letters from the name, for a placeholder when there is no photo. */
    fun initials(): String {
        val words = name.split(' ').filter { it.isNotBlank() }
        val first = words.firstOrNull()?.take(1).orEmpty()
        val last = if (words.size > 1) words.last().take(1) else ""
        return (first + last).uppercase()
    }
}

/** A team's players. */
data class Roster(val players: List<Player>)

/**
 * A team's squad: the index, the roster, and the order to list it in.
 *
 * Ported from the reference `SportsPlayers` object.
 */
object LiveTvSportsPlayers {
    /** A team in players/index.json. */
    data class Entry(
        val id: String,
        val name: String,
        val others: List<String>,
        val league: String,
    )

    fun parseIndex(root: JsonObject): List<Entry> {
        val a = root["teams"] as? JsonArray ?: return emptyList()
        return a.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val id = Feeds.strRaw(o, "id").trim()
            val name = Feeds.strRaw(o, "n").trim()
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val alts = (o["a"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
            Entry(id, name, alts, Feeds.strRaw(o, "l").trim())
        }
    }

    fun parseRoster(root: JsonObject): Roster {
        val a = root["players"] as? JsonArray ?: return Roster(emptyList())
        fun JsonObject.s(k: String): String? = Feeds.str(this, k)?.trim()?.takeIf { it.isNotEmpty() }
        return Roster(a.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val n = o.s("n") ?: return@mapNotNull null
            Player(
                id = o.s("id").orEmpty(),
                name = n,
                number = o.s("num"),
                position = o.s("pos"),
                country = o.s("nat"),
                born = o.s("born"),
                height = o.s("h"),
                weight = o.s("w"),
                side = o.s("side"),
                photo = o.s("img"),
                bio = o.s("bio"),
            )
        })
    }

    /**
     * The index entry for the app's [team]: same name (or the place and name together), the one
     * in its league when several.
     */
    fun find(team: TeamInfo, index: List<Entry>): Entry? {
        val wanted = listOfNotNull(
            team.fullName.takeIf { it.isNotBlank() },
            team.name,
            team.location?.takeIf { it.isNotBlank() }?.let { "$it ${team.name}" },
        ).map { LiveTvSportsCatalog.norm(it).trim() }.distinct()
        val hits = index.filter { e ->
            (listOf(e.name) + e.others).any { LiveTvSportsCatalog.norm(it).trim() in wanted }
        }
        if (hits.size <= 1) return hits.firstOrNull()
        val league = LiveTvSportsCatalog.norm(LiveTvSportsCatalog.league(team.leagueId)?.name.orEmpty()).trim()
        return hits.firstOrNull {
            val l = LiveTvSportsCatalog.norm(it.league).trim()
            league.isNotEmpty() && l.isNotEmpty() && (l.contains(league) || league.contains(l))
        } ?: hits.firstOrNull { it.name.equals(team.fullName, ignoreCase = true) } ?: hits.first()
    }

    /**
     * Groups for the list: goalkeepers first for football, otherwise by the position as written;
     * a number sort within.
     */
    fun grouped(players: List<Player>): List<Pair<String, List<Player>>> {
        val order = listOf("goalkeeper", "defender", "midfielder", "forward", "striker")
        fun rank(p: String): Int = order.indexOfFirst { p.lowercase().contains(it) }.let { if (it < 0) 99 else it }
        return players.groupBy { it.position ?: "Others" }
            .toList()
            .sortedWith(compareBy({ rank(it.first) }, { it.first }))
            .map { (k, v) -> k to v.sortedWith(compareBy({ it.number?.toIntOrNull() ?: 999 }, { it.name })) }
    }
}
