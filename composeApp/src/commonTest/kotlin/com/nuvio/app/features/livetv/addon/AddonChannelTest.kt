package com.nuvio.app.features.livetv.addon

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Addon-provided Live TV.
 *
 * The contract these guard is that an addon's channels behave like any other channel:
 * same grid, same groups, same favourites, same identity across an outage. A separate
 * channel list with its own rules is exactly what this avoids.
 */
class AddonChannelTest {

    private fun manifest(
        name: String = "IPTV",
        url: String = "https://addon.test/manifest.json",
        catalogs: List<AddonCatalog> = emptyList(),
        resources: List<AddonResource> = emptyList(),
    ) = AddonManifest(
        id = name.lowercase(),
        name = name,
        description = "",
        version = "1.0.0",
        resources = resources,
        types = listOf("movie"),
        catalogs = catalogs,
        transportUrl = url,
    )

    private fun catalog(id: String, type: String = "tv", name: String = "Live") =
        AddonCatalog(type = type, id = id, name = name)

    // --- discovery ----------------------------------------------------------

    @Test
    fun aTvCatalogBecomesASource() {
        val sources = discoverAddonChannelSources(
            listOf(manifest(catalogs = listOf(catalog("channels")))),
        )
        assertEquals(1, sources.size)
        assertEquals("channels", sources.single().catalogId)
        assertEquals("https://addon.test/manifest.json", sources.single().manifestUrl)
    }

    @Test
    fun catalogsThatAreNotLiveTvAreIgnored() {
        val sources = discoverAddonChannelSources(
            listOf(
                manifest(
                    catalogs = listOf(
                        catalog("films", type = "movie"),
                        catalog("series", type = "series"),
                        catalog("live", type = "tv"),
                    ),
                ),
            ),
        )
        assertEquals(listOf("live"), sources.map { it.catalogId })
    }

    @Test
    fun theTypeCheckIgnoresCase() {
        // Addons are inconsistent about this; 'TV' is the same catalogue as 'tv'.
        val sources = discoverAddonChannelSources(
            listOf(manifest(catalogs = listOf(catalog("live", type = "TV")))),
        )
        assertEquals(1, sources.size)
    }

    @Test
    fun anAddonWithNoTvCatalogExposesNoLiveTv() {
        val addon = manifest(catalogs = listOf(catalog("films", type = "movie")))
        assertFalse(addon.exposesLiveTv())
        assertTrue(discoverAddonChannelSources(listOf(addon)).isEmpty())
    }

    @Test
    fun severalAddonsAreAllDiscovered() {
        val sources = discoverAddonChannelSources(
            listOf(
                manifest(name = "One", url = "https://one.test/m.json", catalogs = listOf(catalog("a"))),
                manifest(name = "Two", url = "https://two.test/m.json", catalogs = listOf(catalog("b"))),
            ),
        )
        assertEquals(2, sources.size)
        assertEquals(listOf("One", "Two"), sources.map { it.addonName })
    }

    @Test
    fun sourceIdentityIsStableAcrossManifestReordering() {
        // The id must not depend on list position, or a reordered addon list would
        // orphan every favourite.
        val one = manifest(name = "One", url = "https://one.test/m.json", catalogs = listOf(catalog("a")))
        val two = manifest(name = "Two", url = "https://two.test/m.json", catalogs = listOf(catalog("b")))
        val forward = discoverAddonChannelSources(listOf(one, two)).map { it.id }.toSet()
        val reverse = discoverAddonChannelSources(listOf(two, one)).map { it.id }.toSet()
        assertEquals(forward, reverse)
    }

    @Test
    fun theSameManifestListedTwiceYieldsOneSourcePerCatalog() {
        val addon = manifest(catalogs = listOf(catalog("a")))
        val sources = discoverAddonChannelSources(listOf(addon, addon))
        assertEquals(1, sources.size)
    }

    @Test
    fun twoCatalogsInOneAddonAreTwoSources() {
        val sources = discoverAddonChannelSources(
            listOf(manifest(catalogs = listOf(catalog("a"), catalog("b")))),
        )
        assertEquals(setOf("a", "b"), sources.map { it.catalogId }.toSet())
    }

    @Test
    fun aSourceIsNamedAfterItsCatalogAndItsAddon() {
        val sources = discoverAddonChannelSources(
            listOf(manifest(name = "IPTV", catalogs = listOf(catalog("live", name = "UK")))),
        )
        assertEquals("IPTV — UK", sources.single().displayName)
    }

    @Test
    fun offlineSourcesAreRecoveredOnlyForStillInstalledManifestUrls() {
        val installed = "https://addon.test/manifest.json"
        val removed = "https://addon.test/manifest.json?different=1"
        val activeSource = AddonChannelSource.idFor(installed, "live#news")
        val removedSource = AddonChannelSource.idFor(removed, "live")
        val rows = addonChannelsToLiveTv(listOf(
            addonChannel("one", sourceId = activeSource), addonChannel("two", sourceId = activeSource),
            addonChannel("removed", sourceId = removedSource),
        )) + LiveTvChannel("playlist", "Playlist", "https://example.test/live", playlistId = activeSource)
        val cached = cachedAddonChannelSources(rows, setOf(installed)).single()
        assertEquals(activeSource, cached.id)
        assertEquals("live#news", cached.catalogId)
        assertEquals(installed, cached.manifestUrl)
        assertTrue(cachedAddonChannelSources(rows, emptySet()).isEmpty())
    }

    // --- channel identity ---------------------------------------------------

    private fun addonChannel(id: String, name: String = id, addon: String = "IPTV", sourceId: String = "s1") =
        AddonChannel(
            id = id,
            name = name,
            logoUrl = null,
            description = null,
            sourceId = sourceId,
            manifestUrl = "https://addon.test/manifest.json",
            addonName = addon,
            catalogId = "live",
        )

    @Test
    fun anAddonChannelIsMarkedByItsId() {
        val channel = addonChannelsToLiveTv(listOf(addonChannel("bbc1"))).single()
        assertTrue(channel.isAddonChannel())
        assertEquals("addon:s1::bbc1", channel.id)
    }

    @Test
    fun twoAddonsOfferingTheSameChannelStayDistinct() {
        // They are different sources with different playback paths; merging them would
        // hide one behind the other.
        val merged = addonChannelsToLiveTv(
            listOf(
                addonChannel("bbc1", addon = "One", sourceId = "one"),
                addonChannel("bbc1", addon = "Two", sourceId = "two"),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals(2, merged.map { it.id }.toSet().size)
    }

    @Test
    fun anAddonChannelCarriesNoStreamUntilTunedIn() {
        // A live link resolved at load time would be expired by the time it is opened.
        assertEquals("", addonChannelsToLiveTv(listOf(addonChannel("bbc1"))).single().streamUrl)
    }

    @Test
    fun anAddonChannelsGroupIsItsAddonSoExistingFiltersApply() {
        val channel = addonChannelsToLiveTv(listOf(addonChannel("bbc1", addon = "My IPTV"))).single()
        assertEquals("My IPTV", channel.group)
    }

    @Test
    fun anUnnamedAddonStillGetsAGroup() {
        val channel = addonChannelsToLiveTv(listOf(addonChannel("bbc1", addon = "  "))).single()
        assertEquals("Add-ons", channel.group)
    }

    // --- merging ------------------------------------------------------------

    private fun playlistChannel(id: String) = LiveTvChannel(id = id, name = id, streamUrl = "http://x/$id.ts")

    @Test
    fun mergingKeepsEveryPlaylistChannelUntouched() {
        val existing = listOf(playlistChannel("p1"), playlistChannel("p2"))
        val merged = mergeAddonChannels(existing, addonChannelsToLiveTv(listOf(addonChannel("a1"))))
        assertEquals(listOf("p1", "p2"), merged.take(2).map { it.id })
        assertEquals("http://x/p1.ts", merged[0].streamUrl)
        assertEquals(3, merged.size)
    }

    @Test
    fun aFailedAddonLoadLeavesPlaylistChannelsAlone() {
        // addonChannels is what a failed load produces: nothing.
        val existing = listOf(playlistChannel("p1"))
        val merged = mergeAddonChannels(existing, emptyList())
        assertEquals(listOf("p1"), merged.map { it.id })
    }

    @Test
    fun oneFailingAddonKeepsItsChannelsWhileSuccessfulSourcesRefresh() {
        val before = addonChannelsToLiveTv(listOf(
            addonChannel("old-a", sourceId = "a"),
            addonChannel("old-b", sourceId = "b"),
            addonChannel("disabled", sourceId = "c"),
        ))
        val fresh = addonChannelsToLiveTv(listOf(addonChannel("new-b", sourceId = "b")))
        val after = mergeAddonChannels(before, fresh, failedSourceIds = setOf("a"))
        assertEquals(setOf("addon:a::old-a", "addon:b::new-b"), after.map { it.id }.toSet())
        assertEquals(setOf("addon:b::old-b", "addon:c::disabled"), vanishedAddonChannels(before, after).map { it.id }.toSet())
    }

    @Test
    fun retryDoesNotDuplicateRetainedAddonChannels() {
        val before = addonChannelsToLiveTv(listOf(addonChannel("one", sourceId = "a")))
        val after = mergeAddonChannels(before, before, failedSourceIds = setOf("a"))
        assertEquals(1, after.size)
    }

    @Test
    fun refreshingAddonChannelsReplacesRatherThanAccumulates() {
        val first = addonChannelsToLiveTv(listOf(addonChannel("gone")))
        val after = mergeAddonChannels(first, addonChannelsToLiveTv(listOf(addonChannel("new"))))
        assertEquals(listOf("addon:s1::new"), after.map { it.id })
    }

    @Test
    fun aChannelThatReturnsKeepsItsIdentity() {
        // The id is what favourites and history are stored against, so it has to survive
        // an addon going away and coming back.
        val before = addonChannelsToLiveTv(listOf(addonChannel("bbc1")))
        val idBefore = before.single().id
        val during = mergeAddonChannels(before, emptyList())
        val after = mergeAddonChannels(during, addonChannelsToLiveTv(listOf(addonChannel("bbc1"))))
        assertEquals(idBefore, after.single().id)
    }

    @Test
    fun vanishedAddonChannelsAreReportedNotDeleted() {
        val before = addonChannelsToLiveTv(listOf(addonChannel("a"), addonChannel("b")))
        val after = addonChannelsToLiveTv(listOf(addonChannel("a")))
        val vanished = vanishedAddonChannels(before, after)
        assertEquals(listOf("addon:s1::b"), vanished.map { it.id })
    }

    @Test
    fun vanishedNeverReportsAPlaylistChannel() {
        // A playlist refresh is not an addon event; playlist channels must never be
        // reported as vanished by this path.
        val before = listOf(playlistChannel("p1"))
        assertTrue(vanishedAddonChannels(before, emptyList()).isEmpty())
    }

    @Test
    fun mergingAnEmptyGridYieldsOnlyTheAddonChannels() {
        val merged = mergeAddonChannels(emptyList(), addonChannelsToLiveTv(listOf(addonChannel("a"))))
        assertEquals(1, merged.size)
        assertTrue(merged.single().isAddonChannel())
    }

    // --- failure messages ---------------------------------------------------

    @Test
    fun failuresAreDescribedInTermsTheViewerCanActOn() {
        val cases = mapOf(
            "This addon's server could not be found. Check your connection." to
                IllegalStateException("Unable to resolve host \"addon.test\""),
            "This addon did not respond in time." to
                IllegalStateException("SocketTimeoutException: timed out"),
            "This Live TV catalogue is no longer in the addon." to
                IllegalStateException("HTTP 404 Not Found"),
        )
        cases.forEach { (expected, error) ->
            assertEquals(expected, describeAddonFailure(error))
        }
    }

    @Test
    fun anUnrecognisedFailureStillSaysSomethingUseful() {
        val message = describeAddonFailure(IllegalStateException("kaboom"))
        assertTrue(message.isNotBlank())
        assertFalse(message.contains("kaboom"), "a raw exception message is not help")
    }
}
