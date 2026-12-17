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
            "그란돈", "가이오가", "디아루가", "펄기아", "기라티나", "네크로즈마", "라티오스",
            "테라키온", "맘모꾸리", "거대코뿌리", "삼삼드래", "팬텀", "괴력몬", "갸라도스",
            "잠만보", "해피너스", "픽시", "마릴리", "파비코리", "무장조", "메가니움", "블래키",
            "에브이", "이브이", "리자몽", "이상해꽃", "거북왕", "로즈레이드", "램펄드", "몰드류",
            "불비달마", "루카리오", "토게키스", "가디안", "엘레이드", "님피아", "글라이온",
            "파르셀", "전룡", "질뻐기", "트리토돈", "랜드로스", "볼트로스", "제크로무", "레시라무",
            "큐레무", "이벨타르", "제르네아스", "자시안", "무한다이노", "크레세리아", "레지스틸",
            "데오키시스", "메깅", "대짱이", "어흥염", "누리레느", "모크나이퍼"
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
        assertEquals("Giratina (Altered)", PokemonDatabase.findByName("기라티나(어나더)")?.en)
        assertEquals("Zacian (Crowned Sword)", PokemonDatabase.findByName("자시안 검왕")?.en)
        assertEquals("Zacian (Hero)", PokemonDatabase.findByName("자시안")?.en)
        assertEquals("Necrozma", PokemonDatabase.findByName("네크로즈마")?.en)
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
        assertTrue(e.reason.contains("100%"))
        assertTrue(e.tierLine!!.contains("레이드"))
    }

    @Test
    fun highIvRaidPokemonGetsRaidRecommendation() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 15, 14, 13)
        assertEquals(42, e.ivTotal)
        assertEquals(PokemonEvaluator.HEADLINE_RAID, e.headline)
        assertEquals(RecommendationType.RAID_MASTER, e.type)
        assertTrue(e.reason.contains("레이드"))
        assertTrue(e.reason.contains("공15"))
    }

    @Test
    fun lowAttackHighBulkGetsPvpRecommendation() {
        val meta = PokemonDatabase.findByKoreanName("마릴리")
        val e = PokemonEvaluator.evaluate(meta, 2, 15, 15)
        assertEquals(32, e.ivTotal)
        assertEquals(PokemonEvaluator.HEADLINE_PVP, e.headline)
        assertEquals(RecommendationType.PVP, e.type)
        assertTrue(e.reason.contains("슈퍼리그"))
        assertTrue(e.reason.contains("저공고방체"))
    }

    @Test
    fun lowAttackHighBulkOnWeakMetaMonIsNotPvpWhenTierThresholdIsStrict() {
        // 망나뇽은 슈퍼리그 B티어(메타 #416)라 기본 기준(B)에서는 PvP 후보지만,
        // 기준을 A티어로 올리면 더 이상 PvP로 추천하지 않는다.
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val strict = PokemonEvaluator.evaluate(meta, 0, 15, 15, EvaluatorConfig(minPvpMetaTier = "A"))
        assertEquals(RecommendationType.TRANSFER, strict.type)
    }

    @Test
    fun unknownPokemonUsesGenericHeuristics() {
        val perfect = PokemonEvaluator.evaluate(null, 15, 15, 15)
        assertEquals(RecommendationType.PERFECT, perfect.type)

        val raid = PokemonEvaluator.evaluate(null, 14, 13, 12)
        assertEquals(RecommendationType.RAID_MASTER, raid.type)

        val pvp = PokemonEvaluator.evaluate(null, 4, 15, 14)
        assertEquals(RecommendationType.PVP, pvp.type)

        val trash = PokemonEvaluator.evaluate(null, 3, 4, 5)
        assertEquals(RecommendationType.TRANSFER, trash.type)
        assertEquals(PokemonEvaluator.HEADLINE_TRANSFER, trash.headline)
        assertEquals(12, trash.ivTotal)
    }

    @Test
    fun ivPercentCalculation() {
        val e = PokemonEvaluator.evaluate(null, 10, 10, 10)
        assertEquals(66.7, e.ivPercent, 0.05)
        assertEquals("66.7%", e.ivPercentText)
    }

    @Test
    fun outOfRangeStatsAreClamped() {
        val e = PokemonEvaluator.evaluate(null, 20, -3, 100)
        assertEquals(15, e.atk)
        assertEquals(0, e.def)
        assertEquals(15, e.sta)
        assertEquals(30, e.ivTotal)
    }

    // ------------------------------------------------ v2.2.0: 이로치·배경·폼·기준선

    @Test
    fun shinyNeverGetsTransferRecommendationWhenProtectionOn() {
        // 약한 개체(3/4/5)지만 이로치면 박사행 대신 보관 추천.
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val plain = PokemonEvaluator.evaluate(meta, 3, 4, 5, EvaluatorConfig())
        assertEquals(RecommendationType.TRANSFER, plain.type)

        val shiny = PokemonEvaluator.evaluate(meta, 3, 4, 5, EvaluatorConfig(), isShiny = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, shiny.type)
        assertEquals(PokemonEvaluator.HEADLINE_SHINY_KEEP, shiny.headline)
        assertTrue(shiny.reason.contains("박사행 대신 보관"))
        assertTrue(shiny.reason.contains("✨ 이로치"))
        assertTrue(shiny.isShiny)
        assertEquals("✨ 이로치", shiny.rareBadge)
    }

    @Test
    fun specialBackgroundAlsoBlocksTransfer() {
        val e = PokemonEvaluator.evaluate(null, 3, 4, 5, EvaluatorConfig(), hasBackground = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, e.type)
        assertTrue(e.reason.contains("특별배경"))
    }

    @Test
    fun protectionCanBeTurnedOff() {
        val e = PokemonEvaluator.evaluate(
            null, 3, 4, 5,
            EvaluatorConfig(protectShinyAndBackground = false),
            isShiny = true
        )
        assertEquals(RecommendationType.TRANSFER, e.type)
        assertEquals(PokemonEvaluator.HEADLINE_TRANSFER, e.headline)
        assertTrue(e.isShiny)
    }

    @Test
    fun shinyOnAlreadyGoodPokemonKeepsItsRecommendation() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 15, 14, 13, EvaluatorConfig(), isShiny = true)
        assertEquals(RecommendationType.RAID_MASTER, e.type)
        assertEquals(PokemonEvaluator.HEADLINE_RAID, e.headline)
        assertEquals("✨ 이로치", e.rareBadge)
    }

    @Test
    fun stricterPvpTierThresholdChangesVerdict() {
        // 망나뇽은 슈퍼리그 B티어. 기본 기준(B)에서는 저공고방체가 PvP 후보가 되고,
        // 기준을 S로 올리면 후보에서 제외된다.
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val lenient = PokemonEvaluator.evaluate(meta, 0, 15, 15, EvaluatorConfig())
        val strict = PokemonEvaluator.evaluate(
            meta, 0, 15, 15,
            EvaluatorConfig(minPvpMetaTier = "S")
        )
        assertEquals(RecommendationType.PVP, lenient.type)
        assertTrue(lenient.reason.contains("슈퍼리그"))
        assertTrue(lenient.reason.contains("#100"))
        assertEquals(RecommendationType.TRANSFER, strict.type)
        assertTrue(strict.reason.contains("B티어 이상") || strict.reason.contains("기준"))
    }

    @Test
    fun highIvThresholdDecidesRaidKeep() {
        // 망나뇽 9/12/12 = 33/45(73.3%) · 레이드 A티어
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val strict = PokemonEvaluator.evaluate(meta, 9, 12, 12, EvaluatorConfig())
        assertEquals(RecommendationType.TRANSFER, strict.type)
        assertTrue(strict.reason.contains("82%"))

        val loose = PokemonEvaluator.evaluate(
            meta, 9, 12, 12,
            EvaluatorConfig(minHighIvPercent = 70)
        )
        assertEquals(RecommendationType.RAID_MASTER, loose.type)
    }

    @Test
    fun pvpRankThresholdLimitsWeakPvpSpreads() {
        // 마릴리 2/15/15는 슈퍼리그 개체값 순위 #31 → #50 기준은 통과, #20 기준은 탈락.
        val azu = PokemonDatabase.findByKoreanName("마릴리")
        val viaRank50 = PokemonEvaluator.evaluate(azu, 2, 15, 15, EvaluatorConfig(maxPvpRank = 50))
        assertEquals(RecommendationType.PVP, viaRank50.type)
        val viaRank20 = PokemonEvaluator.evaluate(azu, 2, 15, 15, EvaluatorConfig(maxPvpRank = 20))
        assertEquals(RecommendationType.TRANSFER, viaRank20.type)

        // 3/14/14는 순위 #164 → 기본(#100)에서는 박사행, 기준을 #200으로 넓히면 보관 추천.
        val midDefault = PokemonEvaluator.evaluate(azu, 3, 14, 14, EvaluatorConfig())
        val midLoose = PokemonEvaluator.evaluate(azu, 3, 14, 14, EvaluatorConfig(maxPvpRank = 200))
        assertEquals(RecommendationType.TRANSFER, midDefault.type)
        assertEquals(RecommendationType.PVP, midLoose.type)
    }

    @Test
    fun evaluationCarriesFormLabel() {
        val alolan = PokemonDatabase.findByKoreanName("알로라 나인테일")
        val e = PokemonEvaluator.evaluate(alolan, 2, 15, 15, EvaluatorConfig())
        assertEquals("알로라", e.formLabel)
    }

    @Test
    fun shadowFormCarriesShadowLabelIntoEvaluation() {
        val shadow = PokemonDatabase.all.first { it.speciesId == "bulbasaur_shadow" }
        assertEquals("그림자", shadow.formLabel)
        val e = PokemonEvaluator.evaluate(shadow, 10, 10, 10, EvaluatorConfig())
        assertEquals("그림자", e.formLabel)
    }

    @Test
    fun unknownPokemonStillRespectsShinyProtection() {
        val e = PokemonEvaluator.evaluate(null, 3, 4, 5, EvaluatorConfig(), isShiny = true)
        assertEquals(RecommendationType.SHINY_BACKGROUND, e.type)
        assertFalse(e.metaFound)
    }
}
