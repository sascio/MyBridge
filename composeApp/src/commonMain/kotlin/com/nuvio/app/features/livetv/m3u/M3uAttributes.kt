package com.nuvio.app.features.livetv.m3u

/**
 * Attribute scanning for `#EXTINF` / `#EXTM3U` lines, written to survive the input
 * real providers actually serve rather than the tidy input the specification implies.
 *
 * The previous reader searched for `key="` with `indexOf`, which fails in ways that
 * stay invisible until a specific playlist hits them:
 *
 * - **Unquoted values** (`tvg-id=abc`) were never found, because the search required
 *   the opening quote. Many providers emit attributes unquoted.
 * - **Spaces around `=`** (`tvg-logo = "x"`) were never found, since the search
 *   wanted those characters adjacent.
 * - **A `key=` appearing inside another value** matched: looking for `group-title="`
 *   finds the text inside a channel *name* that happens to contain it.
 * - **Single-quoted values** were not recognised at all.
 * - **A missing closing quote swallowed the rest of the line**, taking every later
 *   attribute with it.
 *
 * This scanner reads left to right in a single pass, so a name is only read where an
 * attribute name can genuinely start, and a malformed value stops at the next
 * plausible boundary instead of consuming the line.
 */
internal object M3uAttributes {

    /**
     * Every `name=value` pair on [line], with lower-cased names.
     *
     * A quoted value wins over an unquoted one for the same name, because a quoted
     * value is unambiguous; among several unquoted values the first wins. `extinf`
     * itself is never recorded, so a line starting `#EXTINF:-1` does not look like it
     * carries an attribute called `extinf`.
     */
    fun scan(line: String): Map<String, String> = scan(line, stopAtName = false)

    /**
     * Every `name=value` pair, optionally stopping where the display name begins.
     *
     * [stopAtName] must be set for `#EXTINF` lines and only those. A channel called
     * `A show about group-title="Fake"` would otherwise contribute a bogus attribute,
     * because a quoted value cannot tell a channel name from an attribute.
     *
     * It must *not* be set for `#EXTM3U`, where `x-tvg-url="a.xml,b.xml"` is a legal
     * comma-separated list inside one quoted value - stopping at that comma would
     * silently drop every guide address after the first.
     */
    fun scan(line: String, stopAtName: Boolean): Map<String, String> {
        val out = HashMap<String, String>(16)
        val n = if (stopAtName) attributeRegionEnd(line) else line.length
        var i = 0
        while (i < n) {
            if (!isNameStart(line[i])) {
                i++
                continue
            }
            val nameStart = i
            while (i < n && isNameChar(line[i])) i++
            val name = lower(line, nameStart, i)
            var j = i
            while (j < n && isSpace(line[j])) j++
            if (j >= n || line[j] != '=') continue
            j++
            while (j < n && isSpace(line[j])) j++
            if (j >= n) break
            when (line[j]) {
                '"' -> {
                    // A missing closing quote must not eat the rest of the line.
                    val close = line.indexOf('"', j + 1)
                    if (close < 0) {
                        i = j + 1
                        continue
                    }
                    // A quoted value is authoritative: it replaces an unquoted one.
                    if (name != EXTINF) out[name] = line.substring(j + 1, close)
                    i = close + 1
                }
                '\'' -> {
                    val close = line.indexOf('\'', j + 1)
                    if (close < 0) {
                        i = j + 1
                        continue
                    }
                    if (name != EXTINF && name !in out) out[name] = line.substring(j + 1, close)
                    i = close + 1
                }
                else -> {
                    var k = j
                    while (k < n && !isSpace(line[k]) && line[k] != '"' && line[k] != ',' && line[k] != '\'') k++
                    // An empty value is not a value; carry on from where it started so the
                    // rest of the line is still read.
                    if (k == j) {
                        i = j
                        continue
                    }
                    if (name != EXTINF && name !in out) out[name] = line.substring(j, k)
                    i = k
                }
            }
        }
        return out
    }

    /** The value for [name] on [line], trimmed, or null when absent or blank. */
    fun value(line: String, name: String): String? =
        scan(line)[name.lowercase()]?.trim()?.ifEmpty { null }

    /**
     * The display name: everything after the first comma that is not inside a quoted
     * attribute value.
     *
     * Taking the *last* comma would truncate any channel whose name contains one
     * ("News, Weather & Sport"); taking the first unquoted one is what other IPTV
     * clients do, and what the reference implementation does.
     */
    fun displayName(line: String): String {
        var inDouble = false
        var inSingle = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inDouble = !inDouble
                '\'' -> if (!inDouble) inSingle = !inSingle
                ',' -> if (!inDouble && !inSingle) return line.substring(i + 1).trim()
            }
        }
        return ""
    }

    private const val EXTINF = "extinf"

    /**
     * Where the attribute region ends: the first comma outside a quoted value.
     *
     * When the line has no such comma the whole line is attribute space, which is what
     * a header line (`#EXTM3U ...`) and a nameless `#EXTINF` both look like.
     */
    private fun attributeRegionEnd(line: String): Int {
        var inDouble = false
        var inSingle = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inDouble = !inDouble
                '\'' -> if (!inDouble) inSingle = !inSingle
                ',' -> if (!inDouble && !inSingle) return i
            }
        }
        return line.length
    }

    private fun isNameStart(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c == '_'

    private fun isNameChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-'

    private fun isSpace(c: Char): Boolean =
        c == ' ' || c == '\t' || c == '\u000B' || c == '\u000C' || c == '\r'

    /** Lower-cased only when it has capitals, since almost every name is already lower. */
    private fun lower(line: String, from: Int, to: Int): String {
        for (i in from until to) if (line[i] in 'A'..'Z') return line.substring(from, to).lowercase()
        return line.substring(from, to)
    }
}
