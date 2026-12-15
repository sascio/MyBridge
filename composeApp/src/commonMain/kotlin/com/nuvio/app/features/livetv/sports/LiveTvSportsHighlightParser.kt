package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.sports.Feeds.arr
import com.nuvio.app.features.livetv.sports.Feeds.obj
import com.nuvio.app.features.livetv.sports.Feeds.str
import kotlinx.serialization.json.JsonObject

/** Official post-game videos, with NHL clips resolved only when opened. */
data class LiveTvSportsHighlight(
    val id: String,
    val title: String,
    val kind: Kind,
    val source: String,
    val seconds: Int?,
    val url: String,
) {
    enum class Kind { CONDENSED, RECAP, HIGHLIGHTS, PLAY }
    internal val nhlClipId get() = url.removePrefix("nhlvideo:").takeIf { url.startsWith("nhlvideo:") && it.all { char -> char in '0'..'9' } }
}

internal object LiveTvSportsHighlightParser {
    internal fun fromEspn(root: JsonObject?): List<LiveTvSportsHighlight> = arr(root, "videos").orEmpty().mapNotNull { video ->
        val title = str(video, "headline") ?: return@mapNotNull null
        val source = obj(obj(video, "links"), "source")
        val url = listOf(str(obj(source, "HLS"), "href"), str(obj(source, "HD"), "href"), str(source, "href"))
            .firstNotNullOfOrNull(::sportsHighlightHttpsUrl) ?: return@mapNotNull null
        val coverage = str(obj(video, "tracking"), "coverageType").orEmpty()
        val kind = when {
            title.contains("condensed", true) -> LiveTvSportsHighlight.Kind.CONDENSED
            title.contains("recap", true) -> LiveTvSportsHighlight.Kind.RECAP
            title.contains("game highlights", true) || coverage.contains("game highlight", true) -> LiveTvSportsHighlight.Kind.HIGHLIGHTS
            else -> LiveTvSportsHighlight.Kind.PLAY
        }
        LiveTvSportsHighlight("espn:${str(video, "id") ?: url}", title, kind, "ESPN",
            str(video, "duration")?.toIntOrNull()?.takeIf { it > 0 }, url)
    }

    internal fun fromMlbContent(root: JsonObject?): List<LiveTvSportsHighlight> =
        arr(obj(obj(root, "highlights"), "highlights"), "items").orEmpty().mapNotNull { item ->
            val title = str(item, "title") ?: str(item, "headline") ?: return@mapNotNull null
            val urls = arr(item, "playbacks").orEmpty().mapNotNull { playback ->
                sportsHighlightHttpsUrl(str(playback, "url"))?.let { str(playback, "name").orEmpty() to it }
            }
            val url = urls.firstOrNull { it.second.contains(".m3u8", true) }?.second
                ?: urls.firstOrNull { it.first.equals("mp4Avc", true) }?.second
                ?: urls.firstOrNull { it.second.contains(".mp4", true) }?.second ?: return@mapNotNull null
            val keywords = arr(item, "keywordsAll").orEmpty().mapNotNull { str(it, "value")?.lowercase() }
            val kind = when {
                title.contains("condensed", true) || keywords.any { "condensed" in it } -> LiveTvSportsHighlight.Kind.CONDENSED
                keywords.any { it == "game-recap" || it == "mlbcom_game_recap" } || title.contains("recap", true) -> LiveTvSportsHighlight.Kind.RECAP
                else -> LiveTvSportsHighlight.Kind.PLAY
            }
            val parts = str(item, "duration")?.split(':')?.map { it.toIntOrNull() }?.takeIf { it.size in 2..3 && it.all { n -> n != null && n in 0..59 } }
            val seconds = parts?.fold(0) { total, part -> total * 60 + (part ?: 0) }
            LiveTvSportsHighlight("mlb:${str(item, "id") ?: url}", title, kind, "MLB", seconds, url)
        }

}

internal fun sportsHighlightHttpsUrl(value: String?): String? = value?.takeIf {
    it.startsWith("https://", true) && it.substring(8).substringBefore('/').isNotBlank() && !it.any(Char::isWhitespace)
}
