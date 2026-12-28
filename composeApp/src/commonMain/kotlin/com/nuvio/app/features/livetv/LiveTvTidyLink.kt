package com.nuvio.app.features.livetv

private val TIDY_DASHES = Regex("[\\u2010-\\u2015\\u2212\\uFE58\\uFE63\\uFF0D]")
private val TIDY_INVISIBLE = Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\u00A0\\s]")

/**
 * A typed or pasted link made safe.
 *
 * A link copied from a browser page, a chat app or a phone keyboard is rarely just the
 * characters you see. The longer dashes those keyboards swap in ("‑" instead of "-", the
 * non-breaking hyphen), and the invisible characters a copy picks up (zero-width spaces,
 * a byte-order mark, a non-breaking space) all travel with it. Left in place a zero-width
 * space in the middle of a host name means the request goes to a host that does not
 * exist, and the failure looks like "the site is down" rather than "the link has a
 * hidden character in it".
 *
 * So the same tidying the reference does happens before a link is stored or requested:
 * look-alike dashes become a real hyphen, invisible characters and spaces are dropped.
 * Nothing visible is changed - a valid link comes back exactly as it was.
 */
internal fun tidyLiveTvLink(raw: String): String = raw
    .replace(TIDY_DASHES, "-")
    .replace(TIDY_INVISIBLE, "")

private val LIVE_TV_ADDRESS_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

/** Complete a typed playlist address while preserving an explicit protocol and the query. */
internal fun completeLiveTvPlaylistAddress(raw: String): String {
    val address = tidyLiveTvLink(raw)
    return when {
        address.isEmpty() -> ""
        address.startsWith("//") -> "http:$address"
        LIVE_TV_ADDRESS_SCHEME.containsMatchIn(address) -> address
        else -> "http://$address"
    }
}


/** Resolve a playlist reference against the final URL after redirects, preserving encoded bytes. */
internal fun resolveLiveTvPlaylistReference(baseUrl: String?, reference: String): String {
    val ref = reference.trim()
    if (ref.isEmpty() || baseUrl.isNullOrBlank()) return ref
    // Any explicitly schemed URL belongs to its own scheme, including non-HTTP streams.
    if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(ref)) return ref
    val match = Regex("^(https?)://([^/?#]+)([^?#]*)(\\?[^#]*)?(?:#.*)?$", RegexOption.IGNORE_CASE)
        .matchEntire(baseUrl) ?: return ref
    val scheme = match.groupValues[1]
    val origin = "$scheme://${match.groupValues[2]}"
    val basePath = match.groupValues[3].ifEmpty { "/" }
    val baseQuery = match.groupValues[4]
    if (ref.startsWith("//")) return "$scheme:$ref"
    if (ref.startsWith("#")) return origin + basePath + baseQuery + ref
    if (ref.startsWith("?")) return origin + basePath + ref

    val cut = ref.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) ref.length else it }
    val refPath = ref.substring(0, cut)
    val suffix = ref.substring(cut)
    val merged = if (refPath.startsWith('/')) refPath else basePath.substringBeforeLast('/', "") + "/" + refPath
    val pieces = merged.split('/').drop(1)
    val segments = mutableListOf<String>()
    pieces.forEachIndexed { index, segment ->
        val last = index == pieces.lastIndex
        when (segment) {
            "." -> if (last) segments.add("")
            ".." -> {
                if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                if (last) segments.add("")
            }
            else -> segments.add(segment)
        }
    }
    val normalized = "/" + segments.joinToString("/")
    return origin + normalized + suffix
}
