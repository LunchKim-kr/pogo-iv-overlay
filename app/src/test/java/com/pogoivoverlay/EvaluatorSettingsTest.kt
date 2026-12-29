package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluatorSettingsTest {

    @Test
    fun defaultsAreTheAgreedV3Baseline() {
        val cfg = EvaluatorConfig()
        assertEquals(91, cfg.minHighIvPercent)
        assertEquals(100, cfg.maxPvpRank)
        assertEquals("B", cfg.minPvpMetaTier)
        assertEquals("B", cfg.minRaidTier)
        assertTrue(cfg.protectShinyAndBackground)
        assertEquals(97.0, cfg.minPvpStatProductPercent, 0.001)
        assertTrue(cfg.enableColorShinyDetection)
        assertFalse(cfg.miniCardMode)
        assertFalse(cfg.longPressStopsOverlay)
        assertTrue(cfg.autoRecognizeSaved)
        assertEquals(2020, cfg.oldCatchMaxYear)
        assertTrue(EvaluatorSettings.isDefault(cfg))
        assertEquals(cfg, EvaluatorSettings.fromMap(emptyMap()))
    }

    @Test
    fun highIvLineUsesPercent() {
        val cfg = EvaluatorConfig(minHighIvPercent = 91)
        assertFalse(cfg.isHighIv(0.8889)) // 40/45 = 88.9%
        assertTrue(cfg.isHighIv(0.9111))  // 41/45 = 91.1%
        assertTrue(cfg.isHighIv(1.0))
        val strict = EvaluatorConfig(minHighIvPercent = 96)
        assertFalse(strict.isHighIv(0.9333))
        assertTrue(strict.isHighIv(0.9778))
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
    fun pvpRankAndStatPctGatesWork() {
        val cfg = EvaluatorConfig(maxPvpRank = 100, minPvpStatProductPercent = 97.0)
        assertTrue(cfg.allowsPvpRank(1))
        assertTrue(cfg.allowsPvpRank(100))
        assertFalse(cfg.allowsPvpRank(101))
        assertTrue(cfg.allowsPvpRank(null))

        assertTrue(cfg.allowsPvpStatPct(97.0))
        assertTrue(cfg.allowsPvpStatPct(99.2))
        assertFalse(cfg.allowsPvpStatPct(96.4))
        assertTrue(cfg.allowsPvpStatPct(null))
    }

    @Test
    fun sanitizeClampsOutOfRangeValues() {
        val c = EvaluatorSettings.sanitize(
            EvaluatorConfig(
                minHighIvPercent = 40,
                maxPvpRank = 9999,
                minPvpMetaTier = "z",
                minRaidTier = "a",
                protectShinyAndBackground = false,
                minPvpStatProductPercent = 80.0
            )
        )
        assertEquals(70, c.minHighIvPercent)
        assertEquals(500, c.maxPvpRank)
        assertEquals(EvaluatorConfig.DEFAULT_MIN_PVP_META_TIER, c.minPvpMetaTier)
        assertEquals("A", c.minRaidTier)
        assertFalse(c.protectShinyAndBackground)
        assertEquals(95.0, c.minPvpStatProductPercent, 0.001)
    }

    @Test
    fun mapRoundTripPreservesAllV3Fields() {
        val cfg = EvaluatorConfig(
            minHighIvPercent = 96,
            maxPvpRank = 200,
            minPvpMetaTier = "A",
            minRaidTier = EvaluatorSettings.TIER_ALL,
            protectShinyAndBackground = false,
            minPvpStatProductPercent = 98.0,
            enableColorShinyDetection = false,
            miniCardMode = true,
            longPressStopsOverlay = true,
            autoRecognizeSaved = false,
            oldCatchMaxYear = 2019
        )
        assertEquals(cfg, EvaluatorSettings.fromMap(EvaluatorSettings.toMap(cfg)))
    }

    @Test
    fun describeAndSummaryAreCompact() {
        val text = EvaluatorSettings.describe(EvaluatorConfig())
        assertTrue(text.contains("91%"))
        assertTrue(text.contains("97.0%"))
        assertTrue(text.contains("반짝"))
        assertTrue(text.contains("맥스"))

        assertEquals(
            "기준: 91%+ · 배틀 B/#100 · 레이드 B",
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
