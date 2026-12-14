package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvSportsChannelRegionTest {

    // ---- choices

    @Test
    fun `every choice has a code and a name`() {
        val all = LiveTvSportsChannelRegion.all
        assertTrue(all.isNotEmpty())
        assertTrue(all.all { it.first.isNotEmpty() || it.second == "All regions" })
        assertTrue(all.all { it.second.isNotBlank() })
    }

    @Test
    fun `all regions comes first and English second`() {
        val all = LiveTvSportsChannelRegion.all
        assertEquals("", all[0].first)
        assertEquals("EN", all[1].first)
    }

    @Test
    fun `each language choice is named`() {
        val all = LiveTvSportsChannelRegion.all.associate { it.first to it.second }
        assertEquals("Spanish", all["lang:es"])
        assertEquals("French", all["lang:fr"])
        assertEquals("Russian", all["lang:ru"])
    }

    @Test
    fun `the regions a viewer may pick from are there`() {
        val codes = LiveTvSportsChannelRegion.all.map { it.first }
        for (code in listOf("UK", "US", "IE", "CA", "AU")) assertTrue(code in codes, "missing $code")
    }

    @Test
    fun `a choice's name is its label, or its code when unknown`() {
        assertEquals("United Kingdom", LiveTvSportsChannelRegion.name("UK"))
        assertEquals("Spanish", LiveTvSportsChannelRegion.name("lang:es"))
        assertEquals("XX", LiveTvSportsChannelRegion.name("XX"))
    }

    @Test
    fun `a choice's short name is the form the game page shows`() {
        assertEquals("All regions", LiveTvSportsChannelRegion.shortName(""))
        assertEquals("English", LiveTvSportsChannelRegion.shortName("EN"))
        assertEquals("UK", LiveTvSportsChannelRegion.shortName("UK"))
        assertEquals("USA", LiveTvSportsChannelRegion.shortName("US"))
        assertEquals("Australia", LiveTvSportsChannelRegion.shortName("AU"))
    }

    @Test
    fun `a short name for a region without one is its full name`() {
        assertEquals("Ireland", LiveTvSportsChannelRegion.shortName("IE"))
        assertEquals("Spanish", LiveTvSportsChannelRegion.shortName("lang:es"))
    }

    // ---- includes

    @Test
    fun `an empty choice includes every channel`() {
        assertTrue(LiveTvSportsChannelRegion.includes("UK", ""))
        assertTrue(LiveTvSportsChannelRegion.includes("US", ""))
        assertTrue(LiveTvSportsChannelRegion.includes(null, ""))
    }

    @Test
    fun `a channel whose region is unknown belongs to no region`() {
        assertFalse(LiveTvSportsChannelRegion.includes(null, "UK"))
        assertFalse(LiveTvSportsChannelRegion.includes(null, "EN"))
    }

    @Test
    fun `a region choice includes only its own region`() {
        assertTrue(LiveTvSportsChannelRegion.includes("UK", "UK"))
        assertFalse(LiveTvSportsChannelRegion.includes("US", "UK"))
    }

    @Test
    fun `English includes each English-speaking region`() {
        for (code in listOf("UK", "US", "IE", "CA", "AU")) {
            assertTrue(LiveTvSportsChannelRegion.includes(code, "EN"), code)
        }
    }

    @Test
    fun `English does not include a region that does not speak it`() {
        assertFalse(LiveTvSportsChannelRegion.includes("ES", "EN"))
        assertFalse(LiveTvSportsChannelRegion.includes("FR", "EN"))
    }

    @Test
    fun `a language choice matches a language's code, not a region's`() {
        // Channel codes are regions (UK, US); a language choice is by its own prefix when the
        // matcher supplies one.
        assertFalse(LiveTvSportsChannelRegion.includes("UK", "lang:es"))
    }

    @Test
    fun `the English regions are the five the label names`() {
        assertEquals(setOf("UK", "US", "IE", "CA", "AU"), LiveTvSportsChannelRegion.ENGLISH_REGIONS)
    }
}
