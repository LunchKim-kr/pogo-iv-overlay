package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerUpCalculatorTest {

    @Test
    fun level40To50XlCostMatchesOfficialValues() {
        val normal = PowerUpCalculator.costBetween(40.0, 50.0, isShadow = false, isPurified = false)
        assertEquals(296, normal.candyXl)
        assertEquals(0, normal.candy)
        assertTrue(normal.stardust >= 240000)

        val shadow = PowerUpCalculator.costBetween(40.0, 50.0, isShadow = true, isPurified = false)
        assertEquals(360, shadow.candyXl)
        assertTrue(shadow.stardust > normal.stardust)

        val purified = PowerUpCalculator.costBetween(40.0, 50.0, isShadow = false, isPurified = true)
        assertEquals(272, purified.candyXl)
        assertTrue(purified.stardust < normal.stardust)
    }

    @Test
    fun estimateLevelFindsExactCpMatch() {
        val dragonite = PokemonDatabase.findByKoreanName("망나뇽")
        assertNotNull(dragonite)
        val cpAt30 = IvRankCalculator.cp(dragonite!!, 15, 14, 15, 30.0)
        val estimated = PowerUpCalculator.estimateLevel(dragonite, 15, 14, 15, cpAt30)
        assertNotNull(estimated)
        assertEquals(30.0, estimated!!, 0.001)
    }

    @Test
    fun formatCostCompactOutputsReadableKorean() {
        val cost = PowerUpCalculator.Cost(stardust = 125000, candy = 118, candyXl = 40)
        val text = PowerUpCalculator.formatCostCompact(cost)
        assertTrue(text.contains("12.5만"))
        assertTrue(text.contains("사탕 118"))
        assertTrue(text.contains("XL 40"))
    }

    @Test
    fun buildNicknameRespects12CharLimitAndFormatsCorrectly() {
        val raid = PowerUpCalculator.buildNickname("망나뇽", 15, 14, 15)
        assertEquals("망나뇽98⑮⑭⑮", raid)
        assertTrue(raid.length <= 12)

        val pvp = PowerUpCalculator.buildNickname("마릴리", 2, 15, 15, pvpRank = 31, pvpLeagueShort = "슈")
        assertEquals("마릴리#31슈", pvp)
        assertTrue(pvp.length <= 12)

        val longName = PowerUpCalculator.buildNickname("아주긴이름의포켓몬", 15, 15, 15, isShiny = true, isGigantamax = true)
        assertTrue(longName.length <= 12)
        assertTrue(longName.endsWith("G★"))
    }

    @Test
    fun luckyDiscountHalvesStardustCost() {
        val normal = PowerUpCalculator.costBetween(20.0, 40.0, isLucky = false)
        val lucky = PowerUpCalculator.costBetween(20.0, 40.0, isLucky = true)
        assertEquals(normal.stardust / 2, lucky.stardust)
        assertEquals(normal.candy, lucky.candy)
    }
}
