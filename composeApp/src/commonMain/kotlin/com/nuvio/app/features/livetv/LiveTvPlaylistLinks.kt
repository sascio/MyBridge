package com.nuvio.app.features.livetv

/**
 * Playlist link handling: everything that turns what a viewer typed or pasted into a link the
 * app can actually use.
 *
 * Ported from the reference `model/LiveTvModels.kt` (`PlaylistSource`'s companion object and
 * derived properties). This is the layer that absorbs the real-world mess: phones and chat apps
 * swap in long dashes that look identical on screen, pasted links carry invisible characters, an
 * Xtream login arrives as a bare `get.php` URL, a provider that gives everyone HLS needs a link
 * rewritten to TS, and Dispatcharr asks for the format through a query parameter rather than the
 * file extension.
 *
 * None of it performs I/O, so all of it is testable.
 */
internal object LiveTvPlaylistLinks {

    /** A live link in Xtream's own shape, ending in `.ts` or `.m3u8`. */
    private val xtreamLiveLink = Regex("""/(?:live/)?[^/]+/[^/]+/\d+\.(ts|m3u8)$""", RegexOption.IGNORE_CASE)

    /** Dispatcharr's stream proxy, which takes its format as a parameter. */
    private val dispatcharrLink = Regex("""/proxy/ts/stream/[^/]+/?$""", RegexOption.IGNORE_CASE)

    /** Dashes that only look like a hyphen, plus the invisible characters a paste brings along. */
    private val oddDashes = Regex("[\\u2010-\\u2015\\u2212\\uFE58\\uFE63\\uFF0D]")
    private val invisible = Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\u00A0\\s]")
    private val scheme = Regex("^[a-zA-Z]+://")
    private val nonAscii = Regex("[^\\x00-\\x7F]")

    /**
     * A typed or pasted link made safe.
     *
     * A phone keyboard or a chat app will happily substitute a non-breaking hyphen or an en
     * dash, which look identical on screen and make the link fail in a way the viewer cannot
     * see. Invisible characters from a paste are dropped for the same reason.
     */
    fun tidyLink(raw: String): String =
        raw.replace(oddDashes, "-").replace(invisible, "")

    /**
     * A live link switched to TS ("ts") or HLS ("m3u8").
     *
     * Dispatcharr (and any link that already carries `output_format=`) takes the format as a
     * parameter, so the parameter is replaced rather than appended twice. Xtream-style links get
     * the matching ending. Anything else is returned untouched, because guessing at an unknown
     * provider's URL shape would break a link that worked.
     */
    fun streamLinkAs(link: String, format: String): String {
        val hls = format == "m3u8"
        val base = link.substringBefore('?')
        val query = link.substringAfter('?', "")
        val params = query.split('&').filter { it.isNotEmpty() }
        val hasFormat = params.any { it.substringBefore('=').equals("output_format", true) }
        if (hasFormat || dispatcharrLink.containsMatchIn(base)) {
            val kept = params.filterNot { it.substringBefore('=').equals("output_format", true) }
            val wanted = "output_format=" + if (hls) "hls" else "mpegts"
            return base + "?" + (kept + wanted).joinToString("&")
        }
        val match = xtreamLiveLink.find(base) ?: return link
        val extension = match.groups[1] ?: return link
        val rewritten = base.replaceRange(extension.range, if (hls) "m3u8" else "ts")
        return rewritten + link.substring(base.length)
    }

    /** A link that asks a server for HLS through a setting rather than its ending. */
    fun asksForHls(link: String): Boolean {
        val query = link.substringAfter('?', "").lowercase()
        return query.split('&').any { it == "output_format=hls" || it == "output_format=m3u8" }
    }

    /**
     * Just `scheme://host:port`, even when a full link was pasted into the server box.
     *
     * Xtream panels are usually shown to users as `host:port`, and users paste whatever the
     * provider's website displayed — often a full `player_api.php` or `get.php` URL. Keeping only
     * the origin makes every derived URL (`get.php`, `xmltv.php`, `player_api.php`) correct.
     */
    fun cleanXtreamServer(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val schemeLength = scheme.find(trimmed)?.value?.length ?: 0
        val hostEnd = trimmed.indexOf('/', schemeLength).let { if (it < 0) trimmed.length else it }
        // A dash-like character the keyboard produced becomes a real hyphen. Some show as a
        // blank space on screen, so this is not a cosmetic fix: the hostname itself is wrong.
        val hostPart = trimmed.substring(schemeLength, hostEnd)
            .replace(invisible, "")
            .replace(nonAscii, "-")
        val fixed = trimmed.substring(0, schemeLength) + hostPart + trimmed.substring(hostEnd)
        var value = tidyLink(fixed)
        if (value.isEmpty()) return value
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) {
            value = "http://$value"
        }
        return parseOrigin(value) ?: value.trimEnd('/')
    }

    /**
     * `scheme://host:port` from a URL, or null when there is no usable host.
     *
     * Written directly rather than through a URL parser: commonMain has no java.net, and the
     * shape needed here is small and strict.
     */
    private fun parseOrigin(value: String): String? {
        val schemeEnd = value.indexOf("://")
        if (schemeEnd <= 0) return null
        val schemeName = value.substring(0, schemeEnd).lowercase()
        val rest = value.substring(schemeEnd + 3)
        // Strip any user info, which some providers put in pasted links.
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        if (hostPort.isEmpty()) return null
        val host = if (hostPort.startsWith("[")) {
            // An IPv6 literal keeps its brackets.
            hostPort.substringBefore(']') + "]"
        } else {
            hostPort.substringBefore(':')
        }
        if (host.isEmpty() || host == "]") return null
        val portPart = if (hostPort.startsWith("[")) {
            hostPort.substringAfter("]", "")
        } else {
            hostPort.substringAfter(':', "")
        }
        val port = portPart.toIntOrNull()
        return if (port != null && port > 0) "$schemeName://$host:$port" else "$schemeName://$host"
    }

    /**
     * Username and password from a pasted link such as `.../get.php?username=a&password=b`.
     *
     * A login found in the link is how an M3U playlist that is really an Xtream account is
     * recognised, which is what makes its movies and series importable.
     */
    fun credentialsFromLink(raw: String): Pair<String, String>? {
        val query = raw.substringAfter('?', "")
        if (query.isEmpty()) return null
        val params = query.split('&')
            .filter { '=' in it }
            .associate { it.substringBefore('=').lowercase() to decodeUrlComponent(it.substringAfter('=', "")) }
        val user = params["username"].orEmpty()
        val pass = params["password"].orEmpty()
        return if (user.isNotBlank() && pass.isNotBlank()) user to pass else null
    }

    /** The login in the playlist link itself (`get.php?username=a&password=b`), if any. */
    fun loginInLink(url: String): Triple<String, String, String>? {
        val link = tidyLink(url)
        val path = link.substringBefore('?').trimEnd('/')
        if (!path.endsWith("get.php", ignoreCase = true)) return null
        val login = credentialsFromLink(link) ?: return null
        val server = cleanXtreamServer(link)
        return if (server.isNotBlank()) Triple(server, login.first, login.second) else null
    }

    /** The URL an Xtream account is fetched from as an M3U playlist. */
    fun xtreamPlaylistUrl(server: String, username: String, password: String): String =
        "${cleanXtreamServer(server)}/get.php?username=${encodeUrlComponent(username.trim())}" +
            "&password=${encodeUrlComponent(password.trim())}&type=m3u_plus&output=ts"

    fun xtreamEpgUrl(server: String, username: String, password: String): String =
        "${cleanXtreamServer(server)}/xmltv.php?username=${encodeUrlComponent(username.trim())}" +
            "&password=${encodeUrlComponent(password.trim())}"

    fun xtreamApiUrl(server: String, username: String, password: String): String =
        "${cleanXtreamServer(server)}/player_api.php?username=${encodeUrlComponent(username.trim())}" +
            "&password=${encodeUrlComponent(password.trim())}"

    /**
     * Percent-encodes a URL component.
     *
     * Xtream usernames and passwords routinely contain characters that would otherwise break
     * the query string, and a provider will simply reject the login rather than explain why.
     */
    fun encodeUrlComponent(value: String): String = buildString {
        for (byte in value.encodeToByteArray()) {
            val ascii = byte.toInt() and 0xFF
            val char = ascii.toChar()
            if (char.isLetterOrDigit() || char == '-' || char == '_' || char == '.' || char == '~') {
                append(char)
            } else {
                append('%')
                append(hexDigits[(ascii shr 4) and 0xF])
                append(hexDigits[ascii and 0xF])
            }
        }
    }

    /**
     * Decodes percent-encoding, and `+` as a space.
     *
     * Deliberately lenient: a link from a chat app may have a stray `%` that is not an escape,
     * and refusing to parse the whole login over it would be worse than passing it through.
     */
    fun decodeUrlComponent(value: String): String {
        if ('%' !in value && '+' !in value) return value
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            when (val char = value[index]) {
                '+' -> { out.append(' '); index++ }
                '%' -> {
                    val high = value.getOrNull(index + 1)?.digitToIntOrNull(16)
                    val low = value.getOrNull(index + 2)?.digitToIntOrNull(16)
                    if (high != null && low != null) {
                        // One escape is one byte, and this builds a char from it - the same
                        // thing percentDecode in m3u/M3uDrm does, and enough here because the
                        // values being decoded are usernames and passwords from a playlist URL.
                        out.append(((high shl 4) or low).toChar())
                        index += 3
                    } else {
                        out.append(char)
                        index++
                    }
                }
                else -> { out.append(char); index++ }
            }
        }
        return out.toString()
    }

    private const val hexDigits = "0123456789ABCDEF"

    /** How another playlist's built-in guide is named in a playlist's switched-off guide set. */
    fun builtInGuideKey(playlistId: String): String = "playlist:$playlistId"
}
