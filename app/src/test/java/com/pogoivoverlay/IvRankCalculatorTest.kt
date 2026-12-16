package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IvRankCalculatorTest {

    private fun meta(speciesId: String): PokemonMeta =
        PokemonDatabase.all.first { it.speciesId == speciesId }

    @Test
    fun cpmTableMatchesGameMasterValues() {
        assertEquals(101, IvRankCalculator.CPM.size)
        assertEquals(0.093999996781349, IvRankCalculator.cpmForLevel(1.0), 1e-12)
        assertEquals(0.790300011634826, IvRankCalculator.cpmForLevel(40.0), 1e-12)
        assertEquals(0.840300023555755, IvRankCalculator.cpmForLevel(50.0), 1e-12)
        assertEquals(0.845300018787384, IvRankCalculator.cpmForLevel(51.0), 1e-12)
        assertEquals(1.0, IvRankCalculator.levelForIndex(0), 0.0)
        assertEquals(40.0, IvRankCalculator.levelForIndex(78), 0.0)
        assertEquals(50.0, IvRankCalculator.levelForIndex(98), 0.0)
    }

    @Test
    fun cpFormulaMatchesKnownPokemonGoValues() {
        val dragonite = meta("dragonite")
        assertEquals(3792, IvRankCalculator.cp(dragonite, 15, 15, 15, 40.0))
        assertEquals(4287, IvRankCalculator.cp(dragonite, 15, 15, 15, 50.0))
        assertEquals(4338, IvRankCalculator.cp(dragonite, 15, 15, 15, 51.0))
        assertEquals(10, IvRankCalculator.cp(10, 10, 10, 0, 0, 0, 1.0))
    }

    @Test
    fun azumarillGreatLeagueRankMatchesPublishedPvpIvTable() {
        val azumarill = meta("azumarill")
        val rank1 = IvRankCalculator.rankForCap(azumarill, 0, 15, 15, 1500)
        assertEquals(1, rank1.rank)
        assertEquals(100.0, rank1.percentOfBest, 0.01)
        assertEquals(45.5, rank1.level, 0.001)
        assertEquals(1499, rank1.cp)
        assertEquals(4096, rank1.totalCount)

        val rank2 = IvRankCalculator.rankForCap(azumarill, 0, 14, 11, 1500)
        assertEquals(2, rank2.rank)
        assertEquals(99.59, rank2.percentOfBest, 0.05)
        assertEquals(46.5, rank2.level, 0.001)
        assertEquals(1500, rank2.cp)

        val hundo = IvRankCalculator.rankForCap(azumarill, 15, 15, 15, 1500)
        assertEquals(2550, hundo.rank)
        assertEquals(93.73, hundo.percentOfBest, 0.05)
        assertEquals(36.0, hundo.level, 0.001)
        assertEquals(1497, hundo.cp)
    }

    @Test
    fun azumarillUltraLeagueUsesLevel50Cap() {
        val azumarill = meta("azumarill")
        val hundo = IvRankCalculator.rankForCap(azumarill, 15, 15, 15, 2500)
        assertEquals(1, hundo.rank)
        assertEquals(100.0, hundo.percentOfBest, 0.01)
        assertEquals(50.0, hundo.level, 0.001)
        assertEquals(1795, hundo.cp)
    }

    @Test
    fun medichamGreatLeagueRankOneIsFiveFifteenFourteenAtLevel50() {
        val medicham = meta("medicham")
        val best = IvRankCalculator.rankForCap(medicham, 5, 15, 14, 1500)
        assertEquals(1, best.rank)
        assertEquals(100.0, best.percentOfBest, 0.01)
        assertEquals(50.0, best.level, 0.001)
        assertEquals(1494, best.cp)
        val rankOne = IvRankCalculator.rankOneForCap(medicham, 1500)
        assertEquals(1, rankOne.rank)
    }

    @Test
    fun ranksStayWithinRangeAndPercentDropsWithRank() {
        val dragonite = meta("dragonite")
        val r1 = IvRankCalculator.rankForCap(dragonite, 3, 15, 14, 1500)
        val r2 = IvRankCalculator.rankForCap(dragonite, 15, 15, 15, 1500)
        assertTrue(r1.rank in 1..4096)
        assertTrue(r2.rank in 1..4096)
        assertEquals(1, r1.rank)
        assertTrue(r1.percentOfBest >= r2.percentOfBest)
        assertTrue(r2.rank > r1.rank)
    }
}
