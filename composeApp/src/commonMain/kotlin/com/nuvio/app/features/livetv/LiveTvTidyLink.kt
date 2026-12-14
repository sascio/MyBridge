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
