package com.nuvio.app.features.livetv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Parental controls for Live TV: a PIN that locks chosen groups, and optionally
 * anything whose name looks adult.
 *
 * The rule is deliberately small and entirely in common code so that Android and
 * iOS behave identically: the playlist decides what is grouped together, a PIN
 * decides who may open a locked group, and an unlock lasts for the session only.
 */
data class LiveTvParentalSettings(
    /** Four or more digits enables the feature; empty disables it entirely. */
    val pin: String = "",
    /** Lock groups whose name matches the adult-name heuristic. */
    val lockAdultContent: Boolean = false,
    /** Group names the user locked by hand. */
    val lockedGroups: Set<String> = emptySet(),
) {
    val isEnabled: Boolean get() = pin.length >= MinPinLength

    companion object {
        const val MinPinLength = 4
    }
}

/**
 * Names that almost always denote adult content in a playlist.
 *
 * Word-bounded on purpose: "Sex Education" must not match "sexy", and a plain
 * substring test would lock half a drama catalogue. Case-insensitive.
 */
private val adultGroupPattern = Regex(
    """(?i)(\bxxx\b|\badults?\b|\bporn|\b18\s*\+|\+\s*18\b|\berotic|\bplayboy\b|\bhustler\b|\bbrazzers\b|\bredlight\b|\bnsfw\b)""",
)

/** True when [groupName] looks like adult content by name alone. */
internal fun liveTvLooksAdult(groupName: String): Boolean = adultGroupPattern.containsMatchIn(groupName)

/**
 * Whether the channel's group must be unlocked before it can be watched.
 *
 * A group is locked when [LiveTvParentalSettings.lockedGroups] names it, or when
 * adult locking is on and the name looks adult. The channel's own group is what
 * counts; a channel with no group is never locked by name, because there is
 * nothing for the user to have locked.
 */
internal fun liveTvGroupIsLocked(
    group: String?,
    settings: LiveTvParentalSettings,
    unlockedGroups: Set<String>,
): Boolean {
    if (!settings.isEnabled) return false
    val name = group?.trim().orEmpty()
    if (name.isEmpty()) return false
    if (name in unlockedGroups) return false
    return name in settings.lockedGroups || (settings.lockAdultContent && liveTvLooksAdult(name))
}

/** Compares a typed PIN against the stored one, ignoring surrounding spaces. */
internal fun liveTvPinMatches(typed: String, settings: LiveTvParentalSettings): Boolean =
    settings.isEnabled && typed.trim() == settings.pin

/**
 * Session-scoped unlock state.
 *
 * Kept in memory only: re-entering the app re-locks everything, which is the
 * behaviour a parent expects and means no extra on-disk secret is introduced.
 */
object LiveTvParentalGate {
    private val _unlockedGroups = MutableStateFlow<Set<String>>(emptySet())
    val unlockedGroups: StateFlow<Set<String>> = _unlockedGroups.asStateFlow()

    fun isUnlocked(group: String?): Boolean = group?.trim() in _unlockedGroups.value

    /** Unlocks [group] when [typedPin] is correct. Returns whether it did. */
    fun unlock(group: String, typedPin: String, settings: LiveTvParentalSettings): Boolean {
        if (!liveTvPinMatches(typedPin, settings)) return false
        _unlockedGroups.value = _unlockedGroups.value + group.trim()
        return true
    }

    fun lockAll() {
        _unlockedGroups.value = emptySet()
    }
}
