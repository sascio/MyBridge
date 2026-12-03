package com.nuvio.app.features.player

import androidx.compose.ui.text.AnnotatedString

/**
 * The bottom block a presenter published, joined the way the overlay draws it.
 *
 * commonTest already has this accessor, but androidHostTest cannot see that source
 * set, so the Android host tests need their own copy rather than a production member
 * that would shadow the shared one.
 */
internal val StyledSubtitleCues.bottomText: AnnotatedString
    get() = blocks
        .filter { it.vertical == SubtitleVerticalPosition.BOTTOM }
        .map { it.text }
        .joinLines()
