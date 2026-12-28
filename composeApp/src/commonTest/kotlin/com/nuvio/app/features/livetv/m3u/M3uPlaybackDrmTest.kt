package com.nuvio.app.features.livetv.m3u

import com.nuvio.app.features.player.PlaybackDrmScheme
import com.nuvio.app.features.player.clearKeyLicenseJson
import com.nuvio.app.features.player.isUnsupportedByMpv
import com.nuvio.app.features.player.mpvDemuxerLavfOptions
import com.nuvio.app.features.player.parseKodiDrm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class M3uPlaybackDrmTest {
    private val kid = "0123456789abcdef0123456789abcdef"
    private val key = "fedcba9876543210fedcba9876543210"

    @Test
    fun legacyAndLocalKeysProduceTheAuthorizedClearKeyResponse() {
        val entry = M3uParser.parse("#KODIPROP:inputstream.adaptive.drm_legacy=org.w3.clearkey|$kid:$key\n" +
            "#EXTINF:-1,Channel\nhttps://example.test/channel.mp4").channels.single()
        val metadata = assertNotNull(entry.drm)
        val playback = assertNotNull(parseKodiDrm(metadata.scheme, metadata.license))
        assertEquals(mapOf(kid to key), playback.clearKeys)
        assertEquals("{\"keys\":[{\"kty\":\"oct\",\"kid\":\"ASNFZ4mrze8BI0VniavN7w\",\"k\":\"_ty6mHZUMhD-3LqYdlQyEA\"}],\"type\":\"temporary\"}", playback.clearKeyLicenseJson())
        assertTrue(playback.mpvDemuxerLavfOptions().endsWith(",cenc_decryption_key=$key"))
        assertFalse(playback.toString().contains(key))
        assertNull(parseKodiDrm("clearkey", "hello:world"))
    }

    @Test
    fun licenseHeadersStaySeparateAndPlainDashRetainsItsManifestType() {
        val playlist = """
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://license.example.test/|X-Test=one%20two|R{SSM}|
            #KODIPROP:inputstream.adaptive.manifest_type=mpd
            #EXTINF:-1,Protected
            https://stream.example.test/extensionless
            #KODIPROP:inputstream.adaptive.manifest_type=mpd
            #EXTINF:-1,Clear
            https://stream.example.test/another
        """.trimIndent()
        val (protected, clear) = M3uParser.parse(playlist).channels
        val drm = assertNotNull(protected.drm)
        assertEquals(mapOf("X-Test" to "one two"), drm.licenseHeaders)
        assertFalse("X-Test" in protected.headers)
        val playback = assertNotNull(parseKodiDrm(drm.scheme, drm.license))
        assertEquals(PlaybackDrmScheme.Widevine, playback.scheme)
        assertTrue(playback.isUnsupportedByMpv())
        assertNull(clear.drm)
        assertEquals("mpd", clear.streamType)
    }

    @Test
    fun kodiJsonClearKeyKeyIdsNormalizeToPairs() {
        val playlist = """
            #KODIPROP:inputstream.adaptive.drm={"org.w3.clearkey":{"license":{"keyids":{"$kid":"$key"}}}}
            #EXTINF:-1,ClearKey JSON
            https://stream.example.test/clearkey.mpd
        """.trimIndent()
        val entry = M3uParser.parse(playlist).channels.single()
        val drm = assertNotNull(entry.drm)
        assertEquals("clearkey", drm.scheme)
        assertEquals("$kid:$key", drm.license)
        val playback = assertNotNull(parseKodiDrm(drm.scheme, drm.license))
        assertEquals(mapOf(kid to key), playback.clearKeys)
    }
}
