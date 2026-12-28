package com.nuvio.app.features.livetv.filter

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Removing provider decoration from names without corrupting the ones that merely look
 * decorated.
 *
 * Every case here is a name that a naive "strip these words" filter gets wrong. The pattern
 * is always the same: the filter looks reasonable, the channel list is just slightly wrong,
 * and nothing says why.
 */
class ChannelNameEditorTest {

    private fun clean(name: String, terms: String = "USA, US, UK, HD, FHD, 4K, 24/7"): String =
        ChannelNameEditor.clean(name, ChannelNameEditor.terms(terms))

    @Test
    fun aPrefixBeforeASeparatorIsRemoved() {
        assertEquals("ESPN", clean("USA: ESPN"))
        assertEquals("ESPN", clean("USA - ESPN"))
        assertEquals("ESPN", clean("[USA] ESPN"))
        assertEquals("ESPN", clean("|US| ESPN"))
    }

    @Test
    fun aSuffixIsRemoved() {
        assertEquals("ESPN", clean("ESPN HD"))
        assertEquals("ESPN", clean("ESPN (US)"))
        assertEquals("ESPN", clean("ESPN | FHD"))
        assertEquals("ESPN", clean("ESPN 24/7"))
    }

    @Test
    fun bothEndsAreRemovedInOnePass() {
        assertEquals("ESPN", clean("UK | ESPN HD"))
    }

    @Test
    fun aTermIsNeverRemovedFromTheMiddle() {
        // "HD" sits inside these words. Removing it anywhere is the classic corruption.
        assertEquals("Discovery", clean("Discovery"))
        assertEquals("XHD Movie", clean("XHD Movie"))
        assertEquals("Music", clean("Music"))
    }

    @Test
    fun aPlainWordMustStandAlone() {
        // "4K" must not eat the start of "4KIDS", and "HD" must not be the end of "XHD".
        assertEquals("4KIDS", clean("4KIDS", terms = "4K"))
        assertEquals("XHD", clean("XHD", terms = "HD"))
        // Both terms at once: the trailing "HD" goes, leaving "4KIDS |" and then "4KIDS".
        // The "4K" survives because a prefix term must be followed by a *separator* ("4K |",
        // "4K: ", "[4K] ") and "4KIDS" has a letter there instead. That is the same rule that
        // keeps "4KIDS" whole with the term "4K" alone, and it is what makes the result
        // "4KIDS" rather than the "IDS" a naive left-to-right strip would give.
        assertEquals("4KIDS", clean("4KIDS | HD", terms = "4K, HD"))
        // Without "4K" in the term list nothing changes for it either way.
        assertEquals("4KIDS", clean("4KIDS | HD", terms = "HD"))
    }

    @Test
    fun aPrefixWordDoesNotEatARealWord() {
        // "USA" as a prefix needs a separator after it, so "USA Network" survives.
        assertEquals("USA Network", clean("USA Network", terms = "USA"))
    }

    @Test
    fun namesAreNeverCleanedToNothing() {
        // If every part of a name is a removable term, the original must survive rather than
        // becoming an empty label.
        assertEquals("HD", clean("HD"))
        assertEquals("USA", clean("USA", terms = "USA"))
    }

    @Test
    fun aSymbolWrappedPrefixIsStillAPrefix() {
        // Providers decorate with arrows and stars, not just brackets.
        assertEquals("ESPN", clean("★ UK | ESPN"))
        assertEquals("ESPN", clean("US ➤ ESPN"))
    }

    @Test
    fun specialLetterTagsAreStrippedWhenStuckOn() {
        // ᴴᴰ is glued to the name without a space, which the ASCII word rule would refuse.
        assertEquals("ESPN", clean("ESPNᴴᴰ", terms = "ᴴᴰ"))
    }

    @Test
    fun aSpacePrefixNeedsEvidence() {
        // A lone "USA Network" keeps its name...
        assertEquals(emptySet(), ChannelNameEditor.spacePrefixes(listOf("USA Network"), ChannelNameEditor.terms("USA")))
        // ...but a playlist where five channels start "USA " is using it as a prefix.
        val names = listOf("USA ESPN", "USA CNN", "USA Fox", "USA NBC", "USA ABC")
        val spaced = ChannelNameEditor.spacePrefixes(names, ChannelNameEditor.terms("USA"))
        assertEquals(setOf("usa"), spaced)
        assertEquals("ESPN", ChannelNameEditor.clean("USA ESPN", ChannelNameEditor.terms("USA"), spaced))
    }

    @Test
    fun aSpacePrefixIsRemovedOnlyOnce() {
        // "USA USA Network" must become "USA Network", not "Network".
        val spaced = setOf("usa")
        assertEquals(
            "USA Network",
            ChannelNameEditor.clean("USA USA Network", ChannelNameEditor.terms("USA"), spaced),
        )
    }

    @Test
    fun noTermsMeansNoChange() {
        assertEquals("USA: ESPN HD", ChannelNameEditor.clean("USA: ESPN HD", emptyList()))
    }

    @Test
    fun termsAreDedupedTrimmedAndLongestFirst() {
        assertEquals(listOf("24/7", "USA", "UK"), ChannelNameEditor.terms(" USA , UK,24/7 , USA ,, "))
    }

    @Test
    fun theCommonListIsUsableAsIs() {
        val terms = ChannelNameEditor.terms(ChannelNameEditor.COMMON)
        assertTrue(terms.isNotEmpty())
        assertEquals("ESPN", ChannelNameEditor.clean("USA: ESPN FHD", terms))
    }

    @Test
    fun cleaningIsIdempotent() {
        // A name already cleaned must not change again - the guide re-applies overrides on
        // every refresh.
        val terms = ChannelNameEditor.terms("USA, HD")
        val once = ChannelNameEditor.clean("USA: ESPN HD", terms)
        assertEquals(once, ChannelNameEditor.clean(once, terms))
    }
}
