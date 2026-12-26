package com.nuvio.app.features.livetv.sports

/**
 * Pinned scoreboards: up to three live games stay in the top-left corner while something plays
 * (a Live TV channel or a movie/show), stacked, one small strip each.
 *
 * Ported from the reference `SportsPins.kt`'s rules and `SportsLive`'s pin list. The strip itself
 * is a composable over the navigation stack and stays with the screen that can show it; what is
 * here is which games are pinned and when a finished one unpins itself.
 *
 * Pins are kept in memory only: a new start clears them.
 */
object LiveTvSportsPins {
    /** How many games can be pinned at once. */
    const val MAX_PINS = 3

    /** A game that ended shows "Final" this long, then unpins itself. */
    const val FINAL_LINGER_MS = 2 * 60_000L

    /** A pinned game that vanished from the lists is kept this long before being dropped. */
    const val GONE_LINGER_MS = 10 * 60_000L

    /**
     * Pins or unpins the game.
     *
     * A fourth pin replaces the oldest rather than being refused: the newest game is the one the
     * viewer just asked for, and silently doing nothing would look like a broken button.
     */
    fun toggle(pins: List<String>, id: String): List<String> =
        if (id in pins) pins - id else (pins + id).takeLast(MAX_PINS)

    /**
     * The games that have lingered long enough to drop, and when each was first noticed.
     *
     * [firstSeen] is the caller's record of when a pin was first seen in a state worth timing:
     * the caller keeps it between checks, this only decides the ones that are now due. A game
     * whose event is gone waits ten minutes before being dropped, because a feed that briefly
     * omits a game must not blink its pin away.
     */
    fun dueToDrop(
        pins: List<String>,
        byId: Map<String, SportsEvent>,
        firstSeen: Map<String, Long>,
        now: Long,
    ): List<String> {
        val out = ArrayList<String>()
        for (id in pins) {
            val since = firstSeen[id] ?: continue
            val event = byId[id]
            if (event != null && event.state == GameState.LIVE) continue
            val linger = if (event == null) GONE_LINGER_MS else FINAL_LINGER_MS
            if (now - since > linger) out += id
        }
        return out
    }

    /**
     * The pins to time: a game no longer live (or no longer in the lists) starts its clock the
     * first time it is seen that way, and a game that is live again stops being timed.
     *
     * [now] is used only for a pin being timed for the first time, so an existing clock is never
     * reset by a later check.
     */
    fun firstSeen(
        pins: List<String>,
        byId: Map<String, SportsEvent>,
        seen: Map<String, Long>,
        now: Long,
    ): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (id in pins) {
            val event = byId[id]
            if (event != null && event.state == GameState.LIVE) continue
            out[id] = seen[id] ?: now
        }
        return out
    }
}
