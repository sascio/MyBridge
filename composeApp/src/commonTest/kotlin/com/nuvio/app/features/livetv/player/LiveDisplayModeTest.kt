package com.nuvio.app.features.livetv.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Deciding whether the panel should be renegotiated for a stream.
 *
 * A refresh-rate change blanks the screen while the link renegotiates, and on some TVs it is
 * refused outright. So the bar for switching is high: being briefly wrong about the rate is
 * cheaper than a black flash, and the cases where switching is *not* worth it are the ones
 * that matter most here.
 */
class LiveDisplayModeTest {

    private fun panel(vararg rates: Float, current: Float? = null): List<LiveDisplayMode> =
        rates.mapIndexed { index, rate ->
            LiveDisplayMode(
                modeId = 100 + index,
                refreshRate = rate,
                isCurrent = current != null && rate == current,
            )
        }

    @Test
    fun aTwentyFiveFrameChannelSwitchesAUSPanel() {
        // The European broadcast rate; a 60 Hz panel showing it judders on every pan.
        val modes = panel(60f, 50f, 25f, 24f, current = 60f)
        assertEquals(102, chooseDisplayMode(25f, modes))
    }

    @Test
    fun aPanelAlreadyAtTheRightRateIsLeftAlone() {
        // Switching here would blank the screen and change nothing.
        val modes = panel(60f, 50f, 25f, current = 25f)
        assertNull(chooseDisplayMode(25f, modes))
    }

    @Test
    fun aRateThePanelCannotShowIsNotForced() {
        // 23.976 on a panel offering only 25/50/60: a 25 Hz match is outside the band, and
        // showing 24 fps content at 25 is a visible stutter every second.
        val modes = panel(60f, 50f, 25f, current = 60f)
        assertEquals(102, chooseDisplayMode(24f, modes))
    }

    @Test
    fun anUnknownRateNeverTouchesTheScreen() {
        // `liveFrameRateForSession` reports a negative rate when it has no opinion.
        val modes = panel(60f, 50f, current = 60f)
        assertNull(chooseDisplayMode(-1f, modes))
        assertNull(chooseDisplayMode(Float.NaN, modes))
        assertNull(chooseDisplayMode(0f, modes))
    }

    @Test
    fun aDisplayThatOffersOneModeIsLeftAlone() {
        // Phones expose the panel's one mode; there is nothing to choose between.
        assertNull(chooseDisplayMode(25f, panel(60f, current = 60f)))
        assertNull(chooseDisplayMode(25f, emptyList()))
    }

    @Test
    fun aPanelAlreadyDrivingTheRightRateIsLeftAloneEvenIfFasterModesExist() {
        // 60 fps content on a 120 Hz panel that is currently at 60: the panel is already
        // showing the stream correctly, and switching to 120 would blank the screen to
        // achieve nothing the eye can see.
        assertNull(chooseDisplayMode(60f, panel(120f, 60f, current = 60f)))
    }

    @Test
    fun aFasterModeIsChosenWhenThePanelIsNotAlreadyThere() {
        // Same panel starting at 120 for 24 fps film: the native 24 mode is the match, not
        // the nearest multiple of it.
        val modes = panel(120f, 60f, 24f, current = 120f)
        assertEquals(102, chooseDisplayMode(24f, modes))
    }

    @Test
    fun aPanelAtHalfTheContentRateIsSwitchedUp() {
        // 60 fps content on a 30 Hz panel: the closest mode wins, and a switch is worthwhile
        // because every other frame is being dropped.
        val modes = panel(60f, 30f, current = 30f)
        assertEquals(100, chooseDisplayMode(60f, modes))
    }

    @Test
    fun aNearMissInsideTheToleranceIsNotWorthASwitch() {
        // 59.94 content against a 60 Hz panel: indistinguishable to the eye, and a switch
        // would cost a blank screen for nothing.
        val modes = panel(50f, 60f, current = 60f)
        assertNull(chooseDisplayMode(59.94f, modes))
    }

    @Test
    fun theChoiceIsStableWhenTwoModesTie() {
        // Equal rates from two modes must not alternate between launches.
        val modes = listOf(
            LiveDisplayMode(modeId = 7, refreshRate = 24f, isCurrent = false),
            LiveDisplayMode(modeId = 9, refreshRate = 24f, isCurrent = false),
            LiveDisplayMode(modeId = 3, refreshRate = 60f, isCurrent = true),
        )
        assertEquals(9, chooseDisplayMode(24f, modes))
    }

    @Test
    fun aMeasurementIsSnappedBeforeItIsMatched() {
        // The estimator reports 29.98 for a 30 fps stream; it must be treated as 30, not as
        // an unusual rate that matches no mode.
        assertEquals(30f, LiveFrameRateStabilizer.standardRate(30.01f))
        assertEquals(59.94f, LiveFrameRateStabilizer.standardRate(59.93f))
        // 29.98 is nearer 29.97 than 30 - a real measurement of 29.97 content, not a
        // rounded 30. Snapping it to 30 would hide that.
        assertEquals(29.97f, LiveFrameRateStabilizer.standardRate(29.98f))
    }
}
