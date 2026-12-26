package com.nuvio.app.features.livetv

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Parental controls: a PIN locks chosen groups, and optionally whatever looks
 * adult by name. Two failure modes matter more than the happy path — locking a
 * family channel by accident, and letting a locked one through.
 */
class LiveTvParentalTest {

    @BeforeTest
    fun reset() {
        LiveTvParentalGate.lockAll()
    }

    private val enabled = LiveTvParentalSettings(pin = "1234", lockedGroups = setOf("Movies"))

    @Test
    fun noPinMeansNothingIsLocked() {
        val settings = LiveTvParentalSettings(pin = "", lockedGroups = setOf("Movies"))
        assertFalse(settings.isEnabled)
        assertFalse(liveTvGroupIsLocked("Movies", settings, emptySet()))
    }

    @Test
    fun aShortPinDoesNotEnableLocking() {
        // Three digits is a typo, not a security control.
        assertFalse(LiveTvParentalSettings(pin = "123").isEnabled)
        assertTrue(LiveTvParentalSettings(pin = "1234").isEnabled)
    }

    @Test
    fun aNamedLockedGroupIsLocked() {
        assertTrue(liveTvGroupIsLocked("Movies", enabled, emptySet()))
    }

    @Test
    fun otherGroupsStayOpen() {
        assertFalse(liveTvGroupIsLocked("News", enabled, emptySet()))
    }

    @Test
    fun anUnlockedGroupStopsBeingLocked() {
        assertTrue(liveTvGroupIsLocked("Movies", enabled, emptySet()))
        assertFalse(liveTvGroupIsLocked("Movies", enabled, setOf("Movies")))
    }

    @Test
    fun aChannelWithoutAGroupIsNeverLocked() {
        // There is nothing the user could have locked, so no dialog for it.
        assertFalse(liveTvGroupIsLocked(null, enabled, emptySet()))
        assertFalse(liveTvGroupIsLocked("   ", enabled, emptySet()))
    }

    @Test
    fun adultNamesAreRecognisedOnlyWhenAsked() {
        val adult = setOf("XXX", "Adult", "18+", "Porn HD", "Redlight", "NSFW")
        adult.forEach { name ->
            assertTrue(liveTvLooksAdult(name), "expected $name to look adult")
        }

        val off = enabled.copy(lockAdultContent = false)
        assertFalse(liveTvGroupIsLocked("XXX", off, emptySet()))

        val on = enabled.copy(lockAdultContent = true)
        assertTrue(liveTvGroupIsLocked("XXX", on, emptySet()))
    }

    @Test
    fun ordinaryTitlesAreNotMistakenForAdultNames() {
        // The costly false positive: locking a drama because its name contains a
        // substring that happens to appear in the adult list.
        listOf("Sex Education", "The 18th Century", "Adulting", "Documentary").forEach { name ->
            assertFalse(liveTvLooksAdult(name), "expected $name not to look adult")
        }
    }

    @Test
    fun theCorrectPinUnlocksAndTheWrongOneDoesNot() {
        assertFalse(LiveTvParentalGate.unlock("Movies", "0000", enabled))
        assertFalse(LiveTvParentalGate.isUnlocked("Movies"))

        assertTrue(LiveTvParentalGate.unlock("Movies", " 1234 ", enabled))
        assertTrue(LiveTvParentalGate.isUnlocked("Movies"))
        // Once unlocked, the channel opens without a second prompt.
        assertFalse(liveTvGroupIsLocked("Movies", enabled, LiveTvParentalGate.unlockedGroups.value))
    }

    @Test
    fun anUnlockDoesNotLeakToOtherGroups() {
        LiveTvParentalGate.unlock("Movies", "1234", enabled)
        assertFalse(LiveTvParentalGate.isUnlocked("Sports"))
        assertTrue(liveTvGroupIsLocked("Sports", enabled.copy(lockedGroups = setOf("Movies", "Sports")), LiveTvParentalGate.unlockedGroups.value))
    }

    @Test
    fun noPinMeansNoPinCanMatch() {
        val disabled = LiveTvParentalSettings(pin = "")
        assertFalse(liveTvPinMatches("", disabled))
        assertFalse(liveTvPinMatches("1234", disabled))
        assertEquals(false, LiveTvParentalGate.unlock("Movies", "", disabled))
    }
}
