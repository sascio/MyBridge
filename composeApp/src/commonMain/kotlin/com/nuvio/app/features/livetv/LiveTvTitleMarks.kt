package com.nuvio.app.features.livetv

/**
 * What a show's title says about it: whether it's on live, and whether it's new.
 *
 * Many guides never fill in `<new/>` and have no live flag at all — they signal both inside the
 * title instead ("LIVE: Arsenal v Spurs", "Eastenders (New)", or tiny raised "ᴸᴵⱽᴱ" letters).
 * The reference reads those out of the title, strips them, and shows them as proper tags.
 *
 * Ported from the reference `titleMarks()` / `programDisplayTitle()`.
 */
internal data class LiveTvTitleMarks(val title: String, val live: Boolean, val isNew: Boolean)

/** "LIVE:" / "LIVE -" / "LIVE |" at the start. */
private val liveMark = Regex("""^\s*live\s*[:\-–|]\s*""", RegexOption.IGNORE_CASE)

/** "NEW:" at the start, or "(New)" / "[New]" anywhere. */
private val newMark = Regex("""^\s*new\s*[:\-–|]\s*|\s*[(\[]\s*new\s*[)\]]\s*""", RegexOption.IGNORE_CASE)

/**
 * The small raised letters guides use in place of tags. Two parallel strings: a character at
 * index *i* in [SMALL_LETTERS] is the raised form of the character at the same index in
 * [PLAIN_LETTERS].
 */
private const val SMALL_LETTERS = "ᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᶦᶫᶰᶸᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢ⁰¹²³⁴⁵⁶⁷⁸⁹⁺"
private const val PLAIN_LETTERS = "abdeghijklmnoprtuvwabcdefghijklmnoprstuvwxyzilnuabcdefghijklmnoprstuvwyz0123456789+"

private val smallRun = Regex("[$SMALL_LETTERS]+(?:\\s*[$SMALL_LETTERS]+)*")

private fun plainOf(run: String): String = buildString {
    run.forEach { ch -> val index = SMALL_LETTERS.indexOf(ch); if (index >= 0) append(PLAIN_LETTERS[index]) }
}

/** The small raised words in [raw], as plain lower-case words ("ᴸᴵⱽᴱ" → "live"). */
internal fun liveTvSmallWords(raw: String): List<String> {
    if (raw.none { it in SMALL_LETTERS }) return emptyList()
    return smallRun.findAll(raw).map { plainOf(it.value) }.toList()
}

/** [raw] without the small raised words in [words]. */
internal fun liveTvWithoutSmallWords(raw: String, words: Set<String>): String {
    if (raw.none { it in SMALL_LETTERS }) return raw
    return raw.replace(smallRun) { match -> if (plainOf(match.value) in words) " " else match.value }
        .replace(Regex("\\s+"), " ")
        .trim()
}

/**
 * Splits a raw programme title into the text to show plus the LIVE / NEW flags it carried.
 *
 * Dashes and brackets are dropped along with the tag, and a title that was nothing but a tag
 * falls back to the original so a programme never renders blank.
 */
internal fun liveTvTitleMarks(title: String): LiveTvTitleMarks {
    var text = title
    // Raised "ᴸᴵⱽᴱ" / "ᴺᴱᵂ" mean the same as "LIVE:" / "(NEW)".
    val small = liveTvSmallWords(text)
    val smallLive = "live" in small
    val smallNew = "new" in small
    if (smallLive || smallNew) text = liveTvWithoutSmallWords(text, setOf("live", "new"))
    val live = liveMark.containsMatchIn(text) || smallLive
    if (live) text = text.replace(liveMark, "")
    val isNew = newMark.containsMatchIn(text) || smallNew
    if (isNew) text = text.replace(newMark, " ").trim()
    return LiveTvTitleMarks(text.ifBlank { title }, live, isNew)
}

/** True when a title already carries a new marker, so `<new/>` must not add a second one. */
internal fun liveTvTitleSaysNew(title: String): Boolean =
    newMark.containsMatchIn(title) || "new" in liveTvSmallWords(title)

/**
 * The show's title with its sub-title appended the way the reference shows it in headings:
 * "College Football : Texas at LSU". Guides often put the match-up in `<sub-title>`, and
 * showing only the first half loses who is actually playing.
 */
internal fun liveTvProgramDisplayTitle(program: LiveTvEpgProgram): String {
    val title = liveTvTitleMarks(program.title).title
    val sub = program.subTitle?.trim().orEmpty()
    return if (sub.isEmpty() || title.contains(sub, ignoreCase = true)) title else "$title : $sub"
}
