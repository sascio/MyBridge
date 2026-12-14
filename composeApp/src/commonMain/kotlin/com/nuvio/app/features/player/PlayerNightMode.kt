package com.nuvio.app.features.player

internal object PlayerNightMode {
    const val MPV_FILTER_LABEL = "@nuvio_night"

    /**
     * mpv filter chain for [mode]. Each level compresses dialogue harder and adds more makeup gain;
     * [NightMode.OFF] is expressed by removing the chain, see [hasFilter].
     */
    fun filter(mode: NightMode): String {
        val settings = level(mode)
        return "$MPV_FILTER_LABEL:lavfi=[" +
            "aresample=ochl=stereo:clev=1.0:slev=0.707," +
            "acompressor=threshold=$settings," +
            "alimiter=limit=0.94:attack=1:release=150:level=0" +
            "]"
    }

    fun hasFilter(mode: NightMode): Boolean = mode != NightMode.OFF

    private fun level(mode: NightMode): String = when (mode) {
        NightMode.OFF -> "threshold=1:ratio=1:attack=5:release=300:makeup=0:detection=rms"
        NightMode.LIGHT -> "threshold=0.125:ratio=3:attack=5:release=300:makeup=1.76:detection=rms"
        NightMode.MEDIUM -> "threshold=0.063:ratio=6:attack=5:release=300:makeup=3.98:detection=rms"
        NightMode.STRONG -> "threshold=0.04:ratio=10:attack=4:release=250:makeup=7.04:detection=rms"
    }

    /** Label used when the platform reports the filter by name. */
    const val MPV_FILTER = "$MPV_FILTER_LABEL:lavfi=[" +
        "aresample=ochl=stereo:clev=1.0:slev=0.707," +
        "acompressor=threshold=0.063:ratio=6:attack=5:release=300:makeup=3.98:detection=rms," +
        "alimiter=limit=0.94:attack=1:release=150:level=0" +
        "]"
}

internal val PlayerSettingsUiState.nightModeActive: Boolean
    get() = nightMode != NightMode.OFF
