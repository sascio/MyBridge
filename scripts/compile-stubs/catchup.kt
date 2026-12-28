// Minimal stand-in for the playlist catch-up model, for scripts/kotlin-compile.sh only.
// LiveTvModels names it; the real declaration lives in LiveTvCatchup.kt, which pulls in
// kotlinx-datetime and so cannot be compiled here.
package com.nuvio.app.features.livetv

data class LiveTvCatchup(
    val type: String,
    val source: String? = null,
    val days: Int = 1,
    val correctionHours: Double = 0.0,
)
