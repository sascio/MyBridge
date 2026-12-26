package com.nuvio.app.features.livetv.sports

/**
 * Before a game, one team's numbers: league place, last five, chance of winning.
 *
 * Ported from the reference `SportsPreGame.kt`. The drawing of those numbers is a composable and
 * stays with the page; what is here is where each number comes from.
 */
data class PreGameTeam(
    val place: Int?,
    val form: String?,
    val win: Double?,
) {
    val isEmpty: Boolean
        get() = place == null && form.isNullOrEmpty() && win == null
}

/**
 * Each side's numbers before the game starts, from the league table and the game's extras.
 *
 * The form comes from the game's own last-five when the summary has it — that is this season's
 * recent games, which is what "last five" means for a form guide — and falls back to the league
 * table's form when it does not. Only the last five results are shown, so a table's longer string
 * is cut to its end rather than its start.
 */
fun preGameTeams(
    event: SportsEvent,
    sides: List<Side>,
    table: Standings?,
    extras: GameExtras?,
): Map<String, PreGameTeam> = sides.associate { side ->
    val row = table?.find(side.team.id)?.second
    val form = extras?.form
        ?.firstOrNull { it.teamId == side.team.id || it.team.equals(side.team.name, ignoreCase = true) }
        ?.results?.joinToString("") { it.take(1) }
        ?: row?.form
    val win = if (side.home) extras?.homeWin else extras?.awayWin
    side.team.id to PreGameTeam(row?.pos, form?.takeLast(5)?.uppercase(), win)
}
