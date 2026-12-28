package com.nuvio.app.features.livetv

/**
 * Episode labels exactly as the guide parses them ("S2 E14", "Ep. 12", "1x05").
 *
 * Ported from the reference `XmltvParser.formatEpisode()` / `cleanEpisode()`. The reference
 * treats the XMLTV episode number as something to be *rejected* far more often than shown:
 * many guides put database ids and year-based numbers there, which used to fill the end of
 * every listing with digits. So the cleaning rules are as important as the formatting.
 */
internal object LiveTvEpisodeLabel {

    /** Digits run of 5+ anywhere: an id with a prefix, e.g. "EP012345678". */
    private val idDigits = Regex("""\d{5,}""")

    /** A season number written as a word, e.g. "S2026" or "Season 2026". */
    private val seasonToken = Regex("""(?i)\bS(?:eason)?\s*(\d+)""")

    /**
     * Renders one `<episode-num>` the way the reference does.
     *
     * [system] is the tag's `system` attribute (null when absent) and [raw] its text.
     *
     * `xmltv_ns` is zero-based and may carry a total after a slash ("2.4/12" → "S3 E5").
     * Every other numbered system (`dd_progid`, `thetvdb`, `imdb`, `crid`…) is a database id
     * and is hidden outright, because those are not something a viewer can read. Only the
     * on-screen form — or one with no system at all — is passed to [clean].
     */
    fun fromXmltv(system: String?, raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (system == "xmltv_ns") {
            val parts = text.split('.')
            val season = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()
            val episode = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()
            return when {
                // A year used as the season (news: "S2026 E609") is not a real episode number.
                season != null && season >= 100 -> null
                season != null && episode != null -> "S${season + 1} E${episode + 1}"
                episode != null -> "E${episode + 1}"
                else -> null
            }
        }
        if (system != null && system != "onscreen") return null
        return clean(text)
    }

    /**
     * An episode label worth showing, or null for the ids some guides put there instead.
     *
     * Digit-free labels ("Part One", "Finale") always survive: they carry no id risk, and
     * dropping them would lose real information.
     */
    fun clean(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 24) return null
        val letters = text.count { it.isLetter() }
        val digits = text.count { it.isDigit() }
        if (digits == 0) return text
        if (letters == 0 && digits > 4) return null // a plain id
        if (idDigits.containsMatchIn(text)) return null // ids with a prefix
        // Season numbers that are actually years.
        seasonToken.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it >= 100) return null }
        return text
    }
}
