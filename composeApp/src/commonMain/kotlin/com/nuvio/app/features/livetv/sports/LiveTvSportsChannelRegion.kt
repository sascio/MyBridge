package com.nuvio.app.features.livetv.sports

/**
 * "Channels from": which region's (or language's) channels a game's list shows.
 *
 * Worked out from what is already matched to a game (a dozen channels at most), never by
 * searching the guide again, so changing it is instant and costs no loading time.
 *
 * Ported from the reference `SportsChannelRegion.kt`. What is here is the choice list, the names
 * a choice shows as, and which channel belongs to a choice. The re-ordering (`regionFirst`) needs
 * the matched channel itself, which this branch's [ChannelMatch] does not carry yet, and stays
 * with the channel match.
 */
object LiveTvSportsChannelRegion {
    const val ENGLISH = "EN"

    val ENGLISH_REGIONS = setOf("UK", "US", "IE", "CA", "AU")

    val LANGUAGES: List<Pair<String, String>> = listOf(
        "es" to "Spanish",
        "fr" to "French",
        "de" to "German",
        "it" to "Italian",
        "pt" to "Portuguese",
        "nl" to "Dutch",
        "pl" to "Polish",
        "tr" to "Turkish",
        "ar" to "Arabic",
        "ru" to "Russian",
    )

    /** Every choice, for Sports settings (the game page offers only the ones its channels have). */
    val all: List<Pair<String, String>> =
        listOf(
            "" to "All regions",
            ENGLISH to "English (UK, US, Ireland, Canada, Australia)",
            "UK" to "United Kingdom",
            "US" to "United States",
            "IE" to "Ireland",
            "CA" to "Canada",
            "AU" to "Australia & New Zealand",
        ) + LANGUAGES.map { pair -> "lang:" + pair.first to pair.second }

    fun name(code: String): String = all.firstOrNull { it.first == code }?.second ?: code

    /** The short form, for the button on the game page. */
    fun shortName(code: String): String = when (code) {
        "" -> "All regions"
        ENGLISH -> "English"
        "UK" -> "UK"
        "US" -> "USA"
        "AU" -> "Australia"
        else -> name(code)
    }

    /**
     * Whether a channel from [channelCode] belongs to [choice].
     *
     * An empty choice is every region. A channel whose region is unknown belongs to no choice but
     * the empty one: guessing would put a channel in a region it is not from.
     */
    fun includes(channelCode: String?, choice: String): Boolean = when {
        choice.isBlank() -> true
        channelCode == null -> false
        choice == ENGLISH -> channelCode in ENGLISH_REGIONS
        else -> channelCode == choice
    }
}
