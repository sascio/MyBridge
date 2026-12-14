package com.nuvio.app.features.livetv.filter

/**
 * Strips provider decoration from channel and group names: "USA: ESPN HD" → "ESPN".
 *
 * Providers decorate names with region prefixes and quality suffixes that carry no
 * information for the viewer, and the decorations change independently of the channel —
 * which is also why a favourite can look like it disappeared. The user supplies the terms
 * ("USA", "HD", "24/7"); this removes them only from the edges of a name.
 *
 * Three rules do most of the work, and each exists because the naive version was wrong:
 *
 * - **Only at the edges.** A term is removable from the start or the end, never the middle.
 *   "us" occurs inside "Music" and "Discovery"; "HD" inside "XHD". Matching anywhere sends
 *   nearly every name through every pattern and corrupts names that contain the letters by
 *   coincidence.
 * - **A plain ASCII word must stand alone.** "HD" is not the end of "XHD" and "4K" is not
 *   the start of "4KIDS". Tags written in special letters (ᴴᴰ) are deliberately exempt,
 *   because providers glue those on.
 * - **A space alone is not a prefix** unless the playlist itself uses it that way, which is
 *   measured rather than guessed: five or more of its channels starting "USA " means "USA "
 *   is a prefix, otherwise a lone "USA Network" keeps its name.
 *
 * Ported from the reference implementation, including its compiled-pattern cache: cleaning
 * a large playlist name-by-name is fast enough only because the patterns are built once per
 * term list rather than per name.
 */
internal object ChannelNameEditor {

    fun terms(raw: String): List<String> =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }

    private class Compiled(val prefix: Regex, val suffix: Regex, val suffixCheck: Regex)

    private var compiledFor: List<String> = emptyList()
    private var compiled: List<Compiled> = emptyList()
    private var lowerFor: List<String> = emptyList()
    private var lowerTerms: List<String> = emptyList()

    private fun lowered(terms: List<String>): List<String> {
        if (terms == lowerFor) return lowerTerms
        val lowered = terms.map { it.lowercase() }
        lowerTerms = lowered
        lowerFor = terms
        return lowered
    }

    /**
     * Whether any term sits at the very start or end of the name (ignoring brackets and
     * spaces), the only places it can be removed from.
     */
    private fun atEdge(lower: String, terms: List<String>): Boolean {
        // Providers wrap names in all sorts of symbols ("US ➤ ESPN", "★ UK | Sky", "|US| ESPN"),
        // so look past any leading or trailing symbols, not just brackets.
        val start = lower.trimStart { !it.isLetterOrDigit() }
        val end = lower.trimEnd { !it.isLetterOrDigit() }
        val rawStart = lower.trimStart()
        val rawEnd = lower.trimEnd()
        return terms.any { term ->
            start.startsWith(term) || end.endsWith(term) ||
                rawStart.startsWith(term) || rawEnd.endsWith(term)
        }
    }

    private fun compile(terms: List<String>): List<Compiled> {
        if (terms == compiledFor) return compiled
        val list = terms.map { term ->
            val quoted = Regex.escape(term)
            val options = setOf(RegexOption.IGNORE_CASE)
            // A plain ASCII word or number must stand alone ("HD" is not the end of "XHD", "4K"
            // is not the start of "4KIDS"). Tags written in special letters (ᴴᴰ) can be stuck on.
            val ascii = term.all { it.code < 128 && it.isLetterOrDigit() }
            val before = if (ascii) """(?<![\p{L}\p{N}])""" else ""
            val after = if (ascii) """(?![\p{L}\p{N}])""" else ""
            // Prefix: "USA: ESPN", "[USA] ESPN", "|US| ESPN", "USA - ESPN", "US ➤ ESPN". A plain
            // word needs a symbol after it (closing bracket, colon, bar, arrow...), so "USA"
            // never eats "USA Network".
            val prefix = if (term.all { it.isLetter() }) {
                Regex(
                    """^[^\p{L}\p{N}]*$quoted\s*[^\p{L}\p{N}\s(\[{<][^\p{L}\p{N}(\[{<]*""",
                    options,
                )
            } else {
                Regex("""^[^\p{L}\p{N}]*$quoted$after[^\p{L}\p{N}(\[{<]*""", options)
            }
            // Suffix: "ESPN HD", "ESPN (US)", "ESPN | FHD", "ESPN 24/7", "ESPN ➤ US"
            Compiled(
                prefix,
                // The leading class deliberately includes spaces: "ESPN | FHD" must lose
                // both the bar and the space before the term, not just the term.
                Regex("""[^\p{L}\p{N}+&)\]}]*$before$quoted[^\p{L}\p{N}]*$""", options),
                Regex("""$before$quoted[^\p{L}\p{N}]*$""", options),
            )
        }
        compiled = list
        compiledFor = terms
        return list
    }

    /**
     * Terms a playlist uses as a prefix with just a space after it ("USA ESPN", "USA CNN"):
     * five or more of its channels start that way. Then the space alone counts as the
     * separator. Otherwise it does not, so a lone "USA Network" keeps its name.
     */
    fun spacePrefixes(names: Collection<String>, terms: List<String>): Set<String> {
        val words = terms.filter { term -> term.all { it.isLetter() } }.map { it.lowercase() }
        if (words.isEmpty()) return emptySet()
        val counts = HashMap<String, Int>()
        for (name in names) {
            val lower = name.trimStart { !it.isLetterOrDigit() }.lowercase()
            for (word in words) {
                if (lower.startsWith("$word ") && lower.length > word.length + 1) {
                    counts[word] = (counts[word] ?: 0) + 1
                }
            }
        }
        return counts.filterValues { it >= SPACE_PREFIX_THRESHOLD }.keys
    }

    fun clean(
        name: String,
        terms: List<String>,
        spacePrefixes: Set<String> = emptySet(),
    ): String {
        if (terms.isEmpty()) return name
        var start = name.trim()
        // A playlist-wide "USA " prefix: off once ("USA USA Network" keeps "USA Network").
        if (spacePrefixes.isNotEmpty()) {
            val body = start.trimStart { !it.isLetterOrDigit() }
            val lower = body.lowercase()
            spacePrefixes.firstOrNull { lower.startsWith("$it ") }?.let { word ->
                val rest = body.substring(word.length).trim()
                if (rest.isNotBlank()) start = rest
            }
        }
        // Fast path: most names have none of the terms at either end, so skip the patterns.
        val loweredTerms = lowered(terms)
        if (!atEdge(start.lowercase(), loweredTerms)) return start
        val patterns = compile(terms)
        var out = start
        var changed = true
        var guard = 0
        while (changed && guard++ < MAX_PASSES) {
            // Nothing left at either end to remove: done.
            if (guard > 1 && !atEdge(out.lowercase(), loweredTerms)) break
            changed = false
            for (pattern in patterns) {
                val prefixed = pattern.prefix.replace(out, "").trim()
                if (prefixed != out && prefixed.isNotBlank()) {
                    out = prefixed
                    changed = true
                }
                if (pattern.suffixCheck.containsMatchIn(out)) {
                    val suffixed = pattern.suffix.replace(out, "").trim()
                    if (suffixed != out && suffixed.isNotBlank()) {
                        out = suffixed
                        changed = true
                    }
                }
            }
        }
        return out
    }

    /** Common ones, for "Add common prefixes and suffixes". */
    const val COMMON = "USA, US, UK, CA, AU, 24/7, FHD, HD, SD, UHD, 4K, HEVC, RAW, VIP, ᴴᴰ, ᵁᴴᴰ, ᶠᴴᴰ"

    private const val SPACE_PREFIX_THRESHOLD = 5
    private const val MAX_PASSES = 6
}
