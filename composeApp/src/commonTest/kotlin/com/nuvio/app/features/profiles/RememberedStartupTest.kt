package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * What a relaunch does with the remembered profile.
 *
 * The defect this guards is specific: a PIN-protected profile that was not the
 * first one was dropped to the profile grid on every relaunch, because the
 * biometric path was hardcoded to profile index 1. The user had asked to be
 * remembered and was not.
 */
class RememberedStartupTest {

    private fun profile(index: Int, pin: Boolean = false) = NuvioProfile(
        profileIndex = index,
        userId = "user-$index",
        name = "Profile $index",
        pinEnabled = pin,
    )

    private val profiles = listOf(profile(1), profile(2), profile(3, pin = true))

    @Test
    fun aRememberedUnlockedProfileIsEnteredDirectly() {
        val startup = rememberedStartup(profiles, true, true, activeProfileIndex = 2)
        val entered = assertIs<RememberedStartup.Enter>(startup)
        assertEquals(2, entered.profile.profileIndex)
    }

    @Test
    fun aRememberedLockedProfileIsOfferedAnUnlock() {
        val startup = rememberedStartup(profiles, true, true, activeProfileIndex = 3)
        val unlock = assertIs<RememberedStartup.Unlock>(startup)
        assertEquals(3, unlock.profile.profileIndex)
    }

    @Test
    fun aLockedProfileOtherThanTheFirstStillUnlocks() {
        // The exact regression: only index 1 used to reach the biometric path.
        val startup = rememberedStartup(profiles, true, true, activeProfileIndex = 3)
        assertIs<RememberedStartup.Unlock>(startup)
    }

    @Test
    fun rememberingTurnedOffMeansNoStartupProfile() {
        assertEquals(
            RememberedStartup.None,
            rememberedStartup(profiles, rememberLastProfileEnabled = false, true, 2),
        )
    }

    @Test
    fun neverHavingSelectedAProfileMeansNoStartupProfile() {
        assertEquals(
            RememberedStartup.None,
            rememberedStartup(profiles, true, hasEverSelectedProfile = false, 2),
        )
    }

    @Test
    fun aRememberedProfileThatNoLongerExistsIsIgnored() {
        // The profile could have been deleted on another device between launches.
        assertEquals(RememberedStartup.None, rememberedStartup(profiles, true, true, 9))
    }

    @Test
    fun noRememberedProfileAtAllIsIgnored() {
        assertEquals(RememberedStartup.None, rememberedStartup(profiles, true, true, null))
    }

    @Test
    fun anEmptyProfileListIsIgnored() {
        assertEquals(RememberedStartup.None, rememberedStartup(emptyList(), true, true, 1))
    }

    @Test
    fun theUnlockedPathStillSkipsAPinProfile() {
        // Guards the caller: only Enter resolves to a profile to open directly, so
        // a locked profile cannot slip past its PIN through this route.
        fun directProfile(index: Int): NuvioProfile? =
            when (val startup = rememberedStartup(profiles, true, true, index)) {
                is RememberedStartup.Enter -> startup.profile
                else -> null
            }

        assertEquals(2, directProfile(2)?.profileIndex)
        assertNull(directProfile(3))
    }
}
