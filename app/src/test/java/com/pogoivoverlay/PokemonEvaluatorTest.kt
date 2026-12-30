package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PokemonEvaluatorTest {

    @Test
    fun databaseContainsRequiredMetaPokemon() {
        assertTrue("database should contain 100+ entries", PokemonDatabase.all.size >= 100)
        val required = listOf(
            "망나뇽", "마기라스", "보만다", "메타그로스", "한카리아스", "뮤츠", "레쿠쟈",
            "그란돈", "가이오가", "디아루가", "펄기아", "기라티나", "네크로즈마", "마릴리"
        )
        for (name in required) {
            assertNotNull("missing $name", PokemonDatabase.findByKoreanName(name))
        }
    }

    @Test
    fun nameMatchingHandlesKoreanEnglishAndOcrSpacing() {
        assertEquals("Dragonite", PokemonDatabase.findByName("CP 3456\n망 나 뇽\n평가하기")?.en)
        assertEquals("Dragonite", PokemonDatabase.findByName("CP 3456 Dragonite")?.en)
        assertEquals("Garchomp", PokemonDatabase.findByName("한카리아스 (수컷)")?.en)
        assertEquals("Giratina (Origin)", PokemonDatabase.findByName("기라티나")?.en)
        assertNull(PokemonDatabase.findByName("알 수 없는 텍스트"))
    }

    @Test
    fun perfectPokemonGetsPerfectHeadline() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 15, 15, 15)
        assertEquals(45, e.ivTotal)
        assertEquals(100.0, e.ivPercent, 0.001)
        assertEquals(PokemonEvaluator.HEADLINE_PERFECT, e.headline)
        assertEquals(RecommendationType.PERFECT, e.type)
        assertTrue(e.isTopPriorityRaid)
    }

    @Test
    fun attack15With96To100IsTopPriorityRaid() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 15, 14, 14) // 43/45 = 95.6% (96% 구간)
        assertEquals(RecommendationType.RAID_MASTER, e.type)
        assertEquals(PokemonEvaluator.HEADLINE_RAID_TOP, e.headline)
        assertTrue(e.isTopPriorityRaid)
        assertTrue(e.reason.contains("공15"))
    }

    @Test
    fun normalPokemonAt89OrBelowGoesToTransfer() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 14, 13, 13) // 40/45 = 88.9% (89% 이하)
        assertEquals(RecommendationType.TRANSFER, e.type)
        assertTrue(e.reason.contains("89% 이하"))
    }

    @Test
    fun lowAttackHighBulkGetsPvpRecommendation() {
        val meta = PokemonDatabase.findByKoreanName("마릴리")
        val e = PokemonEvaluator.evaluate(meta, 2, 15, 15)
        assertEquals(32, e.ivTotal)
        assertEquals(PokemonEvaluator.HEADLINE_PVP, e.headline)
        assertEquals(RecommendationType.PVP, e.type)
        assertTrue(e.reason.contains("슈퍼리그"))
    }

    @Test
    fun shadowGivesPurifyWarningsAndNoPurifyTip() {
        val shadow = PokemonDatabase.all.first { it.speciesId == "dragonite_shadow" || it.speciesId == "bulbasaur_shadow" }
        val nonPurifiableHundo = PokemonEvaluator.evaluate(shadow, 12, 12, 12)
        assertNotNull(nonPurifiableHundo.shadowAdvice)
        assertTrue(nonPurifiableHundo.shadowAdvice!!.contains("100% 불가"))

        val purifiableHundo = PokemonEvaluator.evaluate(shadow, 13, 13, 13)
        assertNotNull(purifiableHundo.shadowAdvice)
        assertTrue(purifiableHundo.shadowAdvice!!.contains("정화 시 100% 가능"))
    }

    @Test
    fun shadowRaidBonusKeepsMidIvShadowRaidMon() {
        val shadowDragonite = PokemonDatabase.all.firstOrNull { it.speciesId == "dragonite_shadow" }
        if (shadowDragonite != null) {
            val e = PokemonEvaluator.evaluate(shadowDragonite, 13, 12, 12) // 37/45 = 82.2%
            assertEquals(RecommendationType.RAID_MASTER, e.type)
            assertEquals(PokemonEvaluator.HEADLINE_SHADOW_RAID, e.headline)
            assertTrue(e.shadowAdvice!!.contains("정화 금지"))
        }
    }

    @Test
    fun specialFormsAreProtectedFromTransfer() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val dmax = PokemonEvaluator.evaluate(meta, 5, 5, 5, isDynamax = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, dmax.type)
        assertTrue(dmax.headline.contains("다이맥스"))

        val gmax = PokemonEvaluator.evaluate(meta, 5, 5, 5, isGigantamax = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, gmax.type)
        assertTrue(gmax.headline.contains("거다이맥스"))

        val bg = PokemonEvaluator.evaluate(meta, 5, 5, 5, hasBackground = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, bg.type)
        assertTrue(bg.headline.contains("배경"))

        val shiny = PokemonEvaluator.evaluate(meta, 5, 5, 5, isShiny = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, shiny.type)
        assertTrue(shiny.headline.contains("이로치"))
    }

    @Test
    fun protectionCanBeTurnedOff() {
        val e = PokemonEvaluator.evaluate(
            null, 3, 4, 5,
            EvaluatorConfig(protectShinyAndBackground = false),
            isShiny = true,
            isDynamax = true
        )
        assertEquals(RecommendationType.TRANSFER, e.type)
    }

    @Test
    fun legacyAdviceShowsOnPreEvolution() {
        val beldum = PokemonDatabase.findByKoreanName("메탕") ?: PokemonDatabase.findByKoreanName("메타그로스")
        assertNotNull(beldum)
        val e = PokemonEvaluator.evaluate(beldum, 15, 15, 14)
        assertNotNull(e.legacyAdvice)
        assertTrue(e.legacyAdvice!!.contains("코멧펀치"))
    }

    @Test
    fun unknownPokemonUsesV3Thresholds() {
        assertEquals(RecommendationType.PERFECT, PokemonEvaluator.evaluate(null, 15, 15, 15).type)
        assertEquals(RecommendationType.RAID_MASTER, PokemonEvaluator.evaluate(null, 15, 14, 14).type)
        assertEquals(RecommendationType.PVP, PokemonEvaluator.evaluate(null, 2, 15, 14).type)
        assertEquals(RecommendationType.TRANSFER, PokemonEvaluator.evaluate(null, 12, 12, 12).type)
    }

    @Test
    fun luckyAndOldCatchAreProtectedFromTransfer() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val lucky = PokemonEvaluator.evaluate(meta, 12, 12, 12, isLucky = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, lucky.type)
        assertTrue(lucky.headline.contains("반짝반짝"))
        assertTrue(lucky.rareBadge!!.contains("반짝"))

        val oldCatch = PokemonEvaluator.evaluate(meta, 5, 5, 5, catchYear = 2019, isOldCatch = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, oldCatch.type)
        assertTrue(oldCatch.headline.contains("2019년"))
        assertNotNull(oldCatch.oldCatchAdvice)
        assertTrue(oldCatch.oldCatchAdvice!!.contains("반짝반짝 교환용"))
    }

    @Test
    fun costumeAndMegaEvolvedAreProtectedFromTransfer() {
        val meta = PokemonDatabase.findByKoreanName("피카츄")
        val costume = PokemonEvaluator.evaluate(meta, 5, 5, 5, isCostume = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, costume.type)
        assertTrue(costume.headline.contains("의상"))
        assertTrue(costume.rareBadge!!.contains("🎀 의상"))

        val charizard = PokemonDatabase.findByKoreanName("리자몽")
        val mega = PokemonEvaluator.evaluate(charizard, 10, 10, 10, isMegaEvolved = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, mega.type)
        assertTrue(mega.headline.contains("메가진화 보유"))
        assertTrue(mega.rareBadge!!.contains("🧬 메가"))
    }
}
