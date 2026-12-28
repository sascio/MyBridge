package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveTvSportsHighlightsTest {
    @Test
    fun espnPrefersHlsAndIgnoresLinksThatAreNotPlayableHttps() {
        val root = Feeds.root("""
            {"videos":[
              {"id":"123","headline":"Quarterfinal highlights","duration":125,
                "tracking":{"coverageType":"Game Highlight"},"links":{"source":{
                    "HLS":{"href":"https://official.example.test/event.m3u8"},
                    "HD":{"href":"https://official.example.test/event.mp4"}}}},
              {"headline":"Unsafe","links":{"source":{"href":"javascript:alert(1)"}}},
              {"headline":"No video link"}
            ]}
        """.trimIndent())
        val video = LiveTvSportsHighlightParser.fromEspn(root).single()
        assertEquals("espn:123", video.id)
        assertEquals("https://official.example.test/event.m3u8", video.url)
        assertEquals(LiveTvSportsHighlight.Kind.HIGHLIGHTS, video.kind)
        assertEquals(125, video.seconds)
        assertNull(video.nhlClipId)
    }

    @Test
    fun mlbRecognizesRecapsAndIgnoresInsecureVideoSources() {
        val root = Feeds.root("""
            {"highlights":{"highlights":{"items":[
                {"id":"clip1","headline":"The game","duration":"00:03:14",
                 "keywordsAll":[{"value":"mlbcom_game_recap"}],"playbacks":[
                    {"url":"http://official.example.test/preferred.m3u8"},
                    {"name":"mp4Avc","url":"https://official.example.test/recap.mp4"}]},
                {"title":"No playable version","playbacks":[{"url":"https://official.example.test/event"}]}
            ]}}}
        """.trimIndent())
        val video = LiveTvSportsHighlightParser.fromMlbContent(root).single()
        assertEquals("mlb:clip1", video.id)
        assertEquals(LiveTvSportsHighlight.Kind.RECAP, video.kind)
        assertEquals(194, video.seconds)
        assertEquals("https://official.example.test/recap.mp4", video.url)
    }
}
