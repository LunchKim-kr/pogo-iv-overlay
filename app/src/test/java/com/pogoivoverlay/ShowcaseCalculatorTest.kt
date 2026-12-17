package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowcaseCalculatorTest {

    @Test
    fun standardFormulaMatchesGameValues() {
        // 이상해씨(0.7m / 6.9kg) 기준, 0.85m · 12.34kg · 15/15/15 · XXL
        val b = ShowcaseCalculator.calculate(
            heightM = 0.85,
            weightKg = 12.34,
            sizeTag = "XXL",
            atk = 15,
            def = 15,
            sta = 15,
            baseHeightM = 0.7,
            baseWeightKg = 6.9
        )
        assertEquals(800.0 * (0.85 / 0.7), b.heightScore, 0.001)
        assertEquals(150.0 * (12.34 / 6.9), b.weightScore, 0.001)
        assertEquals(50.0, b.ivScore, 0.001)
        assertEquals(178.0, b.sizeBonus, 0.001)
        assertEquals(971.4286 + 268.2609 + 50.0 + 178.0, b.total, 0.01)
        assertTrue(b.complete)
        assertEquals("약 1,468점 (XXL)", b.label())
        assertEquals(1468, b.roundedTotal)
    }

    @Test
    fun onlyXxlGetsTheSizeBonus() {
        val xl = ShowcaseCalculator.calculate(1.0, 10.0, "XL", 10, 10, 10, 1.0, 10.0)
        assertEquals(0.0, xl.sizeBonus, 0.0001)
        assertEquals("XL", xl.sizeTag)

        val xxl = ShowcaseCalculator.calculate(1.0, 10.0, "XXL", 10, 10, 10, 1.0, 10.0)
        assertEquals(178.0, xxl.sizeBonus, 0.0001)

        val xxs = ShowcaseCalculator.calculate(1.0, 10.0, "xxs", 10, 10, 10, 1.0, 10.0)
        assertEquals("XXS", xxs.sizeTag)
        assertEquals(0.0, xxs.sizeBonus, 0.0001)
    }

    @Test
    fun missingHeightOrWeightIsIncompleteButStillScored() {
        val partial = ShowcaseCalculator.calculate(
            heightM = 1.2, weightKg = null, sizeTag = null,
            atk = 15, def = 14, sta = 13, baseHeightM = 1.0, baseWeightKg = 20.0
        )
        assertFalse(partial.complete)
        assertTrue(partial.hasHeight)
        assertFalse(partial.hasWeight)
        assertEquals(0.0, partial.weightScore, 0.0001)
        assertEquals(800.0 * 1.2, partial.heightScore, 0.001)
        assertTrue(partial.label().startsWith("최소 "))

        val none = ShowcaseCalculator.calculate(null, null, null, 15, 15, 15, 1.0, 10.0)
        assertFalse(none.complete)
        assertEquals(50.0, none.total, 0.001) // 개체값 점수만
    }

    @Test
    fun unknownBaseValuesDoNotCrashOrInflate() {
        val b = ShowcaseCalculator.calculate(1.0, 10.0, null, 15, 15, 15, 0.0, 0.0)
        assertEquals(0.0, b.heightScore, 0.0001)
        assertEquals(0.0, b.weightScore, 0.0001)
        assertFalse(b.complete)
    }

    @Test
    fun statsAreClampedToValidRange() {
        val b = ShowcaseCalculator.calculate(1.0, 10.0, null, 20, -5, 99, 1.0, 10.0)
        assertEquals(15, b.atk)
        assertEquals(0, b.def)
        assertEquals(15, b.sta)
        assertEquals(50.0 * (30 / 45.0), b.ivScore, 0.0001)
    }

    @Test
    fun parsesHeightFromAppraisalText() {
        assertEquals(0.85, ShowcaseCalculator.parseHeight("신장 0.85 m") ?: 0.0, 0.0001)
        assertEquals(0.85, ShowcaseCalculator.parseHeight("0.85m") ?: 0.0, 0.0001)
        assertEquals(0.85, ShowcaseCalculator.parseHeight("0,85M") ?: 0.0, 0.0001)
        assertEquals(14.5, ShowcaseCalculator.parseHeight("14.5 미터") ?: 0.0, 0.0001)
        assertNull(ShowcaseCalculator.parseHeight("CP 3456"))
        assertNull(ShowcaseCalculator.parseHeight("120%"))
        assertNull(ShowcaseCalculator.parseHeight(null))
    }

    @Test
    fun parsesLooseHeightWithoutUnit() {
        assertEquals(0.85, ShowcaseCalculator.parseHeightLoose("0.85") ?: 0.0, 0.0001)
        assertEquals(0.85, ShowcaseCalculator.parseHeightLoose("0.85m") ?: 0.0, 0.0001)
        assertNull(ShowcaseCalculator.parseHeightLoose("3456"))
    }

    @Test
    fun parsesWeightFromAppraisalText() {
        assertEquals(12.34, ShowcaseCalculator.parseWeight("체중 12.34 kg") ?: 0.0, 0.0001)
        assertEquals(12.34, ShowcaseCalculator.parseWeight("12,34kg") ?: 0.0, 0.0001)
        assertEquals(460.0, ShowcaseCalculator.parseWeight("460.0 KG") ?: 0.0, 0.0001)
        assertNull(ShowcaseCalculator.parseWeight("CP 3456"))
    }

    @Test
    fun detectsSizeBadgeFromText() {
        assertEquals("XXL", ShowcaseCalculator.parseSizeTag("XXL"))
        assertEquals("XL", ShowcaseCalculator.parseSizeTag("크기 XL"))
        assertEquals("XS", ShowcaseCalculator.parseSizeTag("xs"))
        assertEquals("XXS", ShowcaseCalculator.parseSizeTag("XXS · 평가하기"))
        assertEquals("XXL", ShowcaseCalculator.parseSizeTag("XXL과 XL가 같이 보임"))
        assertNull(ShowcaseCalculator.parseSizeTag("평가하기"))
        assertNull(ShowcaseCalculator.parseSizeTag(""))
        assertNull(ShowcaseCalculator.parseSizeTag(null))
    }

    @Test
    fun parseFromTextCollectsAllThree() {
        val parsed = ShowcaseCalculator.parseFromText("신장 0.85m\n체중 12.34 kg\nXXL")
        assertEquals(0.85, parsed.heightM ?: 0.0, 0.0001)
        assertEquals(12.34, parsed.weightKg ?: 0.0, 0.0001)
        assertEquals("XXL", parsed.sizeTag)
        assertTrue(parsed.hasAny)

        val empty = ShowcaseCalculator.parseFromText("평가하기\n공격 15")
        assertFalse(empty.hasAny)
    }

    @Test
    fun usesSpeciesBaseValuesFromDatabase() {
        val meta = PokemonDatabase.findByKoreanName("잠만보")
        org.junit.Assert.assertNotNull(meta)
        assertEquals(2.1, meta!!.baseHeightM, 0.0001)
        assertEquals(460.0, meta.baseWeightKg, 0.0001)
        val b = ShowcaseCalculator.calculate(2.5, 500.0, "XL", 15, 15, 15, meta)
        assertEquals(800.0 * (2.5 / 2.1), b.heightScore, 0.01)
        assertEquals(150.0 * (500.0 / 460.0), b.weightScore, 0.01)
    }
}
