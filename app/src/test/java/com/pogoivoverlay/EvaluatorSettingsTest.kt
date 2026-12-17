package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluatorSettingsTest {

    @Test
    fun defaultsAreTheAgreedBaseline() {
        val cfg = EvaluatorConfig()
        assertEquals(82, cfg.minHighIvPercent)
        assertEquals(100, cfg.maxPvpRank)
        assertEquals("B", cfg.minPvpMetaTier)
        assertEquals("B", cfg.minRaidTier)
        assertTrue(cfg.protectShinyAndBackground)
        assertTrue(EvaluatorSettings.isDefault(cfg))
        assertEquals(cfg, EvaluatorSettings.fromMap(emptyMap()))
    }

    @Test
    fun highIvLineUsesPercent() {
        val cfg = EvaluatorConfig(minHighIvPercent = 82)
        assertFalse(cfg.isHighIv(0.8111))
        assertTrue(cfg.isHighIv(0.82))
        assertTrue(cfg.isHighIv(1.0))
        val strict = EvaluatorConfig(minHighIvPercent = 96)
        assertFalse(strict.isHighIv(0.9333))
        assertTrue(strict.isHighIv(0.9778)) // 44/45 = 97.8%
    }

    @Test
    fun tierPassesMatchesThreshold() {
        val b = EvaluatorConfig(minPvpMetaTier = "B")
        assertTrue(b.allowsPvpTier("S"))
        assertTrue(b.allowsPvpTier("A"))
        assertTrue(b.allowsPvpTier("B"))
        assertFalse(b.allowsPvpTier("C"))
        assertFalse(b.allowsPvpTier(null))
        assertFalse(b.allowsPvpTier("D"))

        val all = EvaluatorConfig(minPvpMetaTier = EvaluatorSettings.TIER_ALL)
        assertTrue(all.allowsPvpTier("C"))
        assertFalse(all.allowsPvpTier("D"))

        val s = EvaluatorConfig(minRaidTier = "S")
        assertTrue(s.allowsRaidTier("S"))
        assertFalse(s.allowsRaidTier("A"))
    }

    @Test
    fun pvpRankGateLeavesUnknownRankOpen() {
        val cfg = EvaluatorConfig(maxPvpRank = 100)
        assertTrue(cfg.allowsPvpRank(1))
        assertTrue(cfg.allowsPvpRank(100))
        assertFalse(cfg.allowsPvpRank(101))
        assertTrue(cfg.allowsPvpRank(null))
    }

    @Test
    fun sanitizeClampsOutOfRangeValues() {
        val c = EvaluatorSettings.sanitize(
            EvaluatorConfig(
                minHighIvPercent = 40,
                maxPvpRank = 9999,
                minPvpMetaTier = "z",
                minRaidTier = "a",
                protectShinyAndBackground = false
            )
        )
        assertEquals(70, c.minHighIvPercent)
        assertEquals(500, c.maxPvpRank)
        assertEquals(EvaluatorConfig.DEFAULT_MIN_PVP_META_TIER, c.minPvpMetaTier)
        assertEquals("A", c.minRaidTier)
        assertFalse(c.protectShinyAndBackground)

        assertEquals(100, EvaluatorSettings.clampPercent(120))
        assertEquals(70, EvaluatorSettings.clampPercent(-3))
        assertEquals(20, EvaluatorSettings.clampPvpRank(0))
        assertEquals(100, EvaluatorSettings.clampPvpRank(130))
        assertEquals("ALL", EvaluatorSettings.normalizeTier("all", "B"))
    }

    @Test
    fun mapRoundTripAndGarbageValues() {
        val cfg = EvaluatorConfig(
            minHighIvPercent = 91,
            maxPvpRank = 200,
            minPvpMetaTier = "A",
            minRaidTier = EvaluatorSettings.TIER_ALL,
            protectShinyAndBackground = false
        )
        assertEquals(cfg, EvaluatorSettings.fromMap(EvaluatorSettings.toMap(cfg)))
        // 전체 티어(ALL)도 그대로 보존돼야 한다.
        assertEquals(EvaluatorSettings.TIER_ALL, EvaluatorSettings.fromMap(EvaluatorSettings.toMap(cfg)).minRaidTier)

        val garbage = EvaluatorSettings.fromMap(
            mapOf(
                EvaluatorSettings.KEY_MIN_HIGH_IV to "abc",
                EvaluatorSettings.KEY_MAX_PVP_RANK to "",
                EvaluatorSettings.KEY_MIN_PVP_TIER to "?",
                EvaluatorSettings.KEY_PROTECT to "maybe"
            )
        )
        assertTrue(EvaluatorSettings.isDefault(garbage))
    }

    @Test
    fun describeExplainsActiveRulesInKorean() {
        val text = EvaluatorSettings.describe(EvaluatorConfig())
        assertTrue(text.contains("고개체 기준: 개체값 82%"))
        assertTrue(text.contains("B티어 이상"))
        assertTrue(text.contains("#100"))
        assertTrue(text.contains("이로치"))

        val off = EvaluatorSettings.describe(EvaluatorConfig(protectShinyAndBackground = false))
        assertTrue(off.contains("보호 꺼짐"))

        val all = EvaluatorSettings.describe(EvaluatorConfig(minRaidTier = EvaluatorSettings.TIER_ALL))
        assertTrue(all.contains("모든 티어"))
    }

    @Test
    fun summaryLineIsCompact() {
        assertEquals(
            "기준: 고개체 82% · 배틀 B/#100 · 레이드 B",
            EvaluatorSettings.summaryLine(EvaluatorConfig())
        )
    }

    @Test
    fun useForNowUpdatesCurrentWithoutTouchingStorage() {
        val prev = EvaluatorSettings.current()
        try {
            EvaluatorSettings.useForNow(EvaluatorConfig(minHighIvPercent = 96, maxPvpRank = 20))
            assertEquals(96, EvaluatorSettings.current().minHighIvPercent)
            assertEquals(20, EvaluatorSettings.current().maxPvpRank)
        } finally {
            EvaluatorSettings.useForNow(prev)
        }
    }
}
