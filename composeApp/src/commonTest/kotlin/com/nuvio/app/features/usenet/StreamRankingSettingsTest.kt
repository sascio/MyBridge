package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamRankingSettingsTest {

    private val condition = StreamRankingCondition(StreamRankingField.QUALITY, StreamRankingOperator.IS, "REMUX")

    @Test
    fun originalPresetMeansNoProfileAtAll() {
        assertNull(StreamRankingSettings(preset = StreamRankingPreset.ORIGINAL).profile())
    }

    @Test
    fun aCustomPresetWithoutAProfileIsRejected() {
        // The settings screen must not be able to select "custom" with nothing saved.
        assertFailsWith<IllegalArgumentException> {
            StreamRankingSettings(preset = StreamRankingPreset.CUSTOM, custom = null).validate()
        }
    }

    @Test
    fun everyBuiltInPresetBuildsAValidProfile() {
        StreamRankingPreset.entries
            .filter { it != StreamRankingPreset.ORIGINAL && it != StreamRankingPreset.CUSTOM }
            .forEach { preset ->
                val settings = StreamRankingSettings(preset = preset)
                settings.validate()
                val profile = assertNotNull(settings.profile(), "$preset must produce a profile")
                profile.validate()
            }
    }

    @Test
    fun aPreferredLanguageLeadsTheSortOrder() {
        val settings = StreamRankingSettings(
            preset = StreamRankingPreset.BALANCED,
            preferredLanguage = "ja",
        )
        settings.validate()

        val profile = assertNotNull(settings.profile())
        assertEquals(StreamRankingKey.LANGUAGE, profile.sort.first().key)
        assertEquals(listOf("ja"), profile.preferredLanguages)
        assertEquals(
            1,
            profile.sort.count { it.key == StreamRankingKey.LANGUAGE },
            "the language must appear once, at the front",
        )
        profile.validate()
    }

    @Test
    fun anUnsupportedLanguageIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            StreamRankingSettings(preset = StreamRankingPreset.BALANCED, preferredLanguage = "klingon").validate()
        }
    }

    @Test
    fun noPresetExcludesAReleaseForHavingAnUnlistedGroup() {
        // The presets boost groups by name. A release from a group nobody listed must
        // stay eligible, or sorting would quietly hide playable results.
        StreamRankingPreset.entries
            .filter { it != StreamRankingPreset.ORIGINAL && it != StreamRankingPreset.CUSTOM }
            .forEach { preset ->
                val profile = assertNotNull(StreamRankingSettings(preset = preset).profile())
                val groupExclusions = profile.rules.filter { rule ->
                    rule.action == StreamRankingAction.EXCLUDE &&
                        rule.conditions.any { it.field == StreamRankingField.GROUP }
                }
                // Any group exclusion must be conditional: it may only apply when
                // enough results would remain, so it is never an absolute filter.
                groupExclusions.forEach { rule ->
                    assertTrue(
                        rule.minimumRemaining > 0,
                        "$preset excludes groups unconditionally, which can empty the list",
                    )
                }
            }
    }

    @Test
    fun aTierIsBoundedToRealResolutionsAndDistinctQualities() {
        // A tier has no validate() of its own; the profile checks it.
        StreamRankingProfile(
            tiers = listOf(StreamRankingTier(name = "Remux", resolutions = listOf(1080, 2160))),
        ).validate()

        assertFailsWith<IllegalArgumentException> {
            StreamRankingProfile(tiers = listOf(StreamRankingTier(name = "", resolutions = listOf(1080)))).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingProfile(tiers = listOf(StreamRankingTier(name = "x", resolutions = listOf(1234)))).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingProfile(
                tiers = listOf(
                    StreamRankingTier(
                        name = "x",
                        qualities = listOf(StreamReleaseQuality.REMUX, StreamReleaseQuality.REMUX),
                    )
                )
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingProfile(tiers = List(25) { StreamRankingTier(name = "t$it") }).validate()
        }
    }

    @Test
    fun sortPrioritiesMustBePresentAndDistinct() {
        assertFailsWith<IllegalArgumentException> { StreamRankingProfile(sort = emptyList()).validate() }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingProfile(
                sort = listOf(StreamRankingSort(StreamRankingKey.SCORE), StreamRankingSort(StreamRankingKey.SCORE))
            ).validate()
        }
    }

    @Test
    fun aProfileIsVersionedAndNamed() {
        val profile = StreamRankingProfile()
        assertEquals(1, profile.version)
        profile.validate()

        assertFailsWith<IllegalArgumentException> { StreamRankingProfile(version = 2).validate() }
        assertFailsWith<IllegalArgumentException> { StreamRankingProfile(name = "   ").validate() }
        assertFailsWith<IllegalArgumentException> { StreamRankingProfile(name = "x".repeat(81)).validate() }
    }

    @Test
    fun aRuleIsBoundedInScoreConditionsAndMinimumRemaining() {
        StreamRankingRule(name = "r", score = 100, conditions = listOf(condition)).validate()

        // The edges are accepted.
        StreamRankingRule(name = "r", score = -10_000, conditions = listOf(condition), minimumRemaining = 0).validate()
        StreamRankingRule(name = "r", score = 10_000, conditions = listOf(condition), minimumRemaining = 200).validate()

        assertFailsWith<IllegalArgumentException> {
            StreamRankingRule(name = "r", score = 20_000, conditions = listOf(condition)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingRule(name = "r", score = 1, conditions = emptyList()).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingRule(name = "r", score = 1, conditions = List(9) { condition }).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingRule(name = "r", score = 1, conditions = listOf(condition), minimumRemaining = 201).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingRule(name = "   ", score = 1, conditions = listOf(condition)).validate()
        }
    }

    @Test
    fun aNumericConditionNeedsANumberAndANumericOperator() {
        StreamRankingCondition(StreamRankingField.SIZE_GB, StreamRankingOperator.AT_LEAST, "10").validate()

        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.SIZE_GB, StreamRankingOperator.CONTAINS, "10").validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.SIZE_GB, StreamRankingOperator.AT_LEAST, "big").validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.SIZE_GB, StreamRankingOperator.AT_LEAST, "-1").validate()
        }
        // A text field must not take a comparison operator meant for numbers.
        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.TITLE, StreamRankingOperator.AT_MOST, "10").validate()
        }
        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.TITLE, StreamRankingOperator.CONTAINS, "").validate()
        }
    }

    @Test
    fun aPatternRuleIsRejectedWhenItCannotCompile() {
        StreamRankingCondition(StreamRankingField.GROUP, StreamRankingOperator.MATCHES, "^(NTb|TEPES)$").validate()

        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.GROUP, StreamRankingOperator.MATCHES, "(unclosed").validate()
        }
        // Patterns are capped so a rule cannot carry an unbounded expression.
        assertFailsWith<IllegalArgumentException> {
            StreamRankingCondition(StreamRankingField.GROUP, StreamRankingOperator.MATCHES, "a".repeat(257)).validate()
        }
    }
}
