package com.pogoivoverlay

import org.junit.Assert.assertEquals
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
    fun lowAttackHighBulkOnMetaMonWithoutPvpTierIsNotPvp() {
        // Dragonite is not a Great/Ultra League pick; 0/15/15 should not be pushed as PvP.
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        val e = PokemonEvaluator.evaluate(meta, 0, 15, 15)
        assertEquals(RecommendationType.TRANSFER, e.type)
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
}
