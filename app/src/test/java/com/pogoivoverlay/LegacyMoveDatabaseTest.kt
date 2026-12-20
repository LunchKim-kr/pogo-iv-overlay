package com.pogoivoverlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyMoveDatabaseTest {

    @Test
    fun databaseContainsCoreLegacyEntries() {
        assertTrue(LegacyMoveDatabase.size() >= 60)
        assertNotNull(LegacyMoveDatabase.infoForSpeciesId("metagross"))
        assertNotNull(LegacyMoveDatabase.infoForSpeciesId("swampert"))
        assertNotNull(LegacyMoveDatabase.infoForSpeciesId("charizard"))
        assertNotNull(LegacyMoveDatabase.infoForSpeciesId("tyranitar_shadow"))
    }

    @Test
    fun preEvolutionShowsHoldAdviceWithMoveAndTiming() {
        val beldum = PokemonDatabase.findByKoreanName("메탕")
        assertNotNull(beldum)
        val advice = LegacyMoveDatabase.findAdvice(beldum)
        assertNotNull(advice)
        assertTrue(advice!!.isPreEvolution)
        assertTrue(advice.headline.contains("진화 보류"))
        assertTrue(advice.headline.contains("코멧펀치"))
        assertTrue(advice.detail.contains("커뮤니티데이"))
    }

    @Test
    fun finalEvolutionShowsCheckAdviceNotHold() {
        val metagross = PokemonDatabase.findByKoreanName("메타그로스")
        assertNotNull(metagross)
        val advice = LegacyMoveDatabase.findAdvice(metagross)
        assertNotNull(advice)
        assertFalse(advice!!.isPreEvolution)
        assertTrue(advice.headline.contains("코멧펀치"))
    }

    @Test
    fun nonLegacyPokemonReturnsNull() {
        val bidoof = PokemonDatabase.findByKoreanName("비버니")
        assertNotNull(bidoof)
        assertNull(LegacyMoveDatabase.findAdvice(bidoof))
    }
}
