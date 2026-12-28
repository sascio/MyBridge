package com.nuvio.app.features.livetv.addon

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The viewer's choice to keep one addon's Live TV out of their grid.
 *
 * Two things here are easy to get wrong in a way nobody notices until it matters: a
 * trailing newline becoming a source named "", and a newly installed addon arriving
 * switched off.
 */
class AddonChannelSettingsTest {

    private fun source(id: String) = AddonChannelSource(
        id = id,
        manifestUrl = "https://addon.test/manifest.json",
        addonName = "Addon",
        catalogId = "live",
        catalogName = "Live",
    )

    @Test
    fun aTrailingNewlineIsNotAnId() {
        // Joined lists end with a newline in the ordinary case; treating the remnant as an
        // id would create a source that never matches, hiding a real one instead.
        assertEquals(setOf("a", "b"), AddonChannelSettings.parseDisabledSourceIds("a\nb\n"))
    }

    @Test
    fun anEmptyBlobMeansNothingIsDisabled() {
        assertTrue(AddonChannelSettings.parseDisabledSourceIds(null).isEmpty())
        assertTrue(AddonChannelSettings.parseDisabledSourceIds("").isEmpty())
        assertTrue(AddonChannelSettings.parseDisabledSourceIds("\n\n").isEmpty())
    }

    @Test
    fun surroundingWhitespaceIsIgnored() {
        assertEquals(setOf("a"), AddonChannelSettings.parseDisabledSourceIds("  a  "))
    }

    @Test
    fun idsRoundTrip() {
        val ids = setOf("https://a.test/m.json#live", "https://b.test/m.json#tv")
        assertEquals(ids, AddonChannelSettings.parseDisabledSourceIds(AddonChannelSettings.serializeDisabledSourceIds(ids)))
    }

    @Test
    fun serialisationIsStableRegardlessOfSetOrder() {
        // The stored bytes should not depend on hash iteration order, or every save would
        // rewrite the value and every comparison would look like a change.
        val a = AddonChannelSettings.serializeDisabledSourceIds(setOf("b", "a", "c"))
        val b = AddonChannelSettings.serializeDisabledSourceIds(setOf("c", "a", "b"))
        assertEquals(a, b)
        assertEquals("a\nb\nc", a)
    }

    @Test
    fun aNewSourceDefaultsToEnabled() {
        // A freshly installed addon should show its channels without the viewer having to
        // find a switch first.
        val applied = AddonChannelSettings.applyStoredStates(
            sources = listOf(source("new"), source("old")),
            disabledSourceIds = setOf("old"),
        )
        assertTrue(applied.first { it.id == "new" }.enabled)
        assertFalse(applied.first { it.id == "old" }.enabled)
    }

    @Test
    fun aDisablingChoiceSurvivesTheSourceListChanging() {
        // Re-enabling happens through discovery: the stored id still matches after other
        // addons are added, removed or reordered.
        val applied = AddonChannelSettings.applyStoredStates(
            sources = listOf(source("x"), source("off")),
            disabledSourceIds = setOf("off"),
        )
        assertEquals(listOf(true, false), applied.map { it.enabled })
    }

    @Test
    fun disablingOneSourceLeavesTheOthersAlone() {
        val applied = AddonChannelSettings.applyStoredStates(
            sources = listOf(source("a"), source("b"), source("c")),
            disabledSourceIds = setOf("b"),
        )
        assertEquals(listOf(true, false, true), applied.map { it.enabled })
    }

    @Test
    fun blankIdsAreNeverStored() {
        assertEquals("", AddonChannelSettings.serializeDisabledSourceIds(setOf("", "  ")))
    }
}
