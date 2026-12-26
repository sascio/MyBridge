package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Games saved the way the app already understands them, instead of the feed's own answer. The
 * feed's answer is many times bigger (pictures, links, odds, every detail of every game) and had
 * to be read and sorted through again every time the app opened: on slower boxes that kept the
 * processor busy for minutes after start-up. This is just what the app shows.
 *
 * Ported from the reference `SportsEventCodec.kt`.
 */
object LiveTvSportsEventCodec {

    fun encode(events: List<SportsEvent>): String = buildJsonArray {
        for (e in events) {
            add(
                buildJsonObject {
                    put("i", e.id)
                    put("l", e.leagueId)
                    put("t", e.startMs)
                    put("st", e.state.name)
                    put("n", e.title)
                    if (!e.hasTime) put("nt", true)
                    e.subtitle?.let { put("sub", it) }
                    e.status?.let { put("s", it) }
                    e.away?.let { put("a", side(it, e.leagueId)) }
                    e.home?.let { put("h", side(it, e.leagueId)) }
                    if (e.broadcasts.isNotEmpty()) put("b", JsonArray(e.broadcasts.map { JsonPrimitive(it) }))
                    e.situation?.let { put("si", it) }
                    if (e.source != EventSource.ESPN) put("src", e.source.name)
                    e.progress?.takeIf { !it.isNaN() && !it.isInfinite() }?.let { put("p", it.toDouble()) }
                    e.espnId?.let { put("e", it) }
                    e.note?.let { put("no", it) }
                    e.endMs?.let { put("end", it) }
                    e.word?.let { put("w", it) }
                    if (e.standings.isNotEmpty()) {
                        put(
                            "sd",
                            buildJsonArray {
                                e.standings.forEach { s ->
                                    add(
                                        buildJsonObject {
                                            put("p", s.pos)
                                            put("n", s.name)
                                            s.detail?.let { put("d", it) }
                                        },
                                    )
                                }
                            },
                        )
                    }
                    e.about?.let { put("ab", it) }
                    if (e.sessions.isNotEmpty()) {
                        put(
                            "ss",
                            buildJsonArray {
                                e.sessions.forEach { s ->
                                    add(
                                        buildJsonObject {
                                            put("n", s.label)
                                            put("t", s.startMs)
                                            put("m", s.minutes)
                                            if (s.race) put("r", true)
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
    }.toString()

    /** Null when the text isn't a saved list (an old file, or a damaged one). */
    fun decode(text: String): List<SportsEvent>? = runCatching {
        val arr = Feeds.rootOrArray(text) as? JsonArray ?: return@runCatching null
        val out = ArrayList<SportsEvent>(arr.size)
        for (element in arr) {
            val o = element as? JsonObject ?: continue
            val id = Feeds.strRaw(o, "i").ifBlank { null } ?: continue
            val league = Feeds.strRaw(o, "l").ifBlank { null } ?: continue
            out += SportsEvent(
                id = id,
                leagueId = league,
                startMs = Feeds.long(o, "t"),
                hasTime = !Feeds.bool(o, "nt", false),
                state = runCatching { GameState.valueOf(Feeds.strRaw(o, "st")) }.getOrDefault(GameState.PRE),
                title = Feeds.strRaw(o, "n"),
                subtitle = str(o, "sub"),
                status = str(o, "s"),
                away = Feeds.obj(o, "a")?.let { side(it, league) },
                home = Feeds.obj(o, "h")?.let { side(it, league) },
                broadcasts = Feeds.strings(Feeds.arr(o, "b")),
                situation = str(o, "si"),
                source = str(o, "src")?.let { runCatching { EventSource.valueOf(it) }.getOrNull() }
                    ?: EventSource.ESPN,
                progress = if (Feeds.has(o, "p")) Feeds.double(o, "p").toFloat() else null,
                espnId = str(o, "e"),
                note = str(o, "no"),
                endMs = if (Feeds.has(o, "end")) Feeds.long(o, "end") else null,
                word = str(o, "w"),
                standings = Feeds.objects(Feeds.arr(o, "sd")).mapNotNull { s ->
                    Standing(Feeds.strRaw(s, "p"), Feeds.strRaw(s, "n"), str(s, "d"))
                },
                about = str(o, "ab"),
                sessions = Feeds.objects(Feeds.arr(o, "ss")).mapNotNull { s ->
                    EventSession(
                        Feeds.strRaw(s, "n"),
                        Feeds.long(s, "t"),
                        Feeds.int(s, "m", 60),
                        Feeds.bool(s, "r", false),
                    )
                },
            )
        }
        out
    }.getOrNull()

    private fun side(s: Side, eventLeague: String): JsonObject = buildJsonObject {
        val t = s.team
        put("id", t.id)
        put("n", t.name)
        put("f", t.fullName)
        put("ab", t.abbr)
        if (t.leagueId != eventLeague) put("l", t.leagueId)
        t.location?.let { put("lo", it) }
        t.color?.let { put("c", it) }
        t.altColor?.let { put("c2", it) }
        t.logo?.let { put("lg", it) }
        t.record?.let { put("tr", it) }
        s.score?.let { put("s", it) }
        s.record?.let { put("r", it) }
        if (s.winner) put("w", true)
        if (s.home) put("h", true)
        if (s.periods.isNotEmpty()) put("pe", JsonArray(s.periods.map { JsonPrimitive(it) }))
    }

    private fun side(o: JsonObject, league: String): Side = Side(
        team = TeamInfo(
            leagueId = str(o, "l") ?: league,
            id = Feeds.strRaw(o, "id"),
            name = Feeds.strRaw(o, "n"),
            fullName = Feeds.strRaw(o, "f"),
            abbr = Feeds.strRaw(o, "ab"),
            location = str(o, "lo"),
            color = if (Feeds.has(o, "c")) Feeds.long(o, "c") else null,
            altColor = if (Feeds.has(o, "c2")) Feeds.long(o, "c2") else null,
            logo = str(o, "lg"),
            record = str(o, "tr"),
        ),
        score = str(o, "s"),
        record = str(o, "r"),
        winner = Feeds.bool(o, "w", false),
        home = Feeds.bool(o, "h", false),
        periods = Feeds.strings(Feeds.arr(o, "pe")),
    )

    private fun str(o: JsonObject, k: String): String? = Feeds.str(o, k)
}
