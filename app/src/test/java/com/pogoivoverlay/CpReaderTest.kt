package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

class CpReaderTest {

    private val dragonite = PokemonDatabase.findByKoreanName("망나뇽")!!
    private val level = 30.0
    private val cp = IvRankCalculator.cp(dragonite, 15, 14, 13, level)
    private val hp = floor(IvRankCalculator.cpmForLevel(level) * (dragonite.baseSta + 13)).toInt()

    private fun line(text: String, top: Int, source: String = "top") = CpReader.Line(text, top, source)

    @Test
    fun labelledCpBeatsEarlierBareNumber() {
        val c = CpReader.candidates(listOf(line("1234", 60), line("CP 2890", 90, "full")), 1000)
        assertEquals(2890, c.first().value)
        assertEquals(setOf(1234, 2890), c.map { it.value }.toSet())
    }

    @Test
    fun clocksDatesHpAndLowerScreenNumbersAreNotCp() {
        val lines = listOf(line("14:25", 20), line("2019-07-14", 80), line("94 / 94 HP", 120), line("161,729", 130), line("7.53kg", 100))
        assertTrue(CpReader.candidates(lines, 1000).isEmpty())
        val lower = CpReader.candidates(listOf(line("CP 3000", 700, "full"), line("CP 1500", 90)), 1000)
        assertEquals(1500, lower.first().value)
    }

    @Test
    fun bareHeaderNumberBeatsLabelledNumberLowOnScreen() {
        val c = CpReader.candidates(listOf(line("CP 1500", 700, "full"), line("2890", 90)), 1000)
        assertEquals(2890, c.first().value)
        // 아래쪽 CP가 두 패스에서 읽히고 정합성까지 맞아도 순서가 뒤집히지 않는다.
        val repeated = CpReader.candidates(
            listOf(line("CP $cp", 550, "band"), line("CP $cp", 550, "full"), line("2890", 90)), 1000
        )
        assertEquals(2890, CpReader.choose(repeated, dragonite, 15, 14, 13, hp)?.value)
    }

    @Test
    fun onlyPureCpLinesMayStayReadableInDiagnostics() {
        assertFalse(CpReader.isCpOnly("CP BOSS"))
        assertTrue(CpReader.isCpOnly(" CP 2,890 "))
        assertFalse(CpReader.isCpOnly("CP2890 철수"))
        assertFalse(CpReader.isCpOnly("2890"))
    }

    @Test
    fun consistencyBreaksTiesOnlyBetweenNumbersActuallyRead() {
        val misread = cp + 300
        val lines = listOf(line("CP$misread", 90), line("CP$cp", 90, "contrast"))
        val c = CpReader.candidates(lines, 1000)
        assertEquals(cp, CpReader.choose(c, dragonite, 15, 14, 13, hp)?.value)
        // IV를 믿을 수 없으면 정합성을 쓰지 않는다.
        assertEquals(c.first().value, CpReader.choose(c, dragonite, null, null, null, hp)?.value)
        // 읽힌 후보가 하나뿐이면 맞지 않아도 계산으로 바꾸지 않는다.
        val only = CpReader.candidates(listOf(line("CP$misread", 90)), 1000)
        assertEquals(misread, CpReader.choose(only, dragonite, 15, 14, 13, hp)?.value)
        assertNull(CpReader.choose(emptyList(), dragonite, 15, 14, 13, hp))
    }

    @Test
    fun checkAcceptsRealCombinationAndFlagsMisreads() {
        assertEquals(CpReader.Consistency.MATCH, CpReader.check(dragonite, 15, 14, 13, cp, hp))
        assertEquals(CpReader.Consistency.MATCH, CpReader.check(dragonite, 15, 14, 13, cp, null))
        assertEquals(CpReader.Consistency.MISMATCH, CpReader.check(dragonite, 15, 14, 13, cp, hp + 20))
        assertEquals(CpReader.Consistency.MISMATCH, CpReader.check(dragonite, 15, 14, 13, cp / 10, hp))
        assertEquals(CpReader.Consistency.UNKNOWN, CpReader.check(null, 15, 14, 13, cp, hp))
    }

    @Test
    fun maxHpIsReadFromHpLineOnly() {
        assertEquals(94, CpReader.parseMaxHp(listOf("CP486", "94 / 94 HP")))
        assertEquals(168, CpReader.parseMaxHp(listOf("12/168 HP")))
        assertNull(CpReader.parseMaxHp(listOf("풀 / 독", "3 / 20")))
    }

    @Test
    fun turningMegaOffReturnsBaseForm() {
        val mega = PokemonDatabase.all.first { it.speciesId == "charizard_mega_x" }
        val base = PokemonDatabase.nonShadowFormOf(mega)
        assertNotNull(base)
        assertEquals("charizard", base!!.speciesId)
        assertFalse(base.isMegaOrPrimal)
        for (m in PokemonDatabase.all.filter { it.isMegaOrPrimal }) {
            assertFalse(m.speciesId, PokemonDatabase.nonShadowFormOf(m)?.isMegaOrPrimal == true)
        }
    }

    @Test
    fun singleWindowIsRecognizedByContentCrossingTheMiddle() {
        assertTrue(ScreenRegionDetector.spansWholeScreen(0.2f, 0.7f, null, null))
        assertTrue(ScreenRegionDetector.spansWholeScreen(0.1f, 0.4f, 0.42f, 0.58f))
        assertFalse(ScreenRegionDetector.spansWholeScreen(0.1f, 0.35f, 0.18f, 0.32f))
        assertFalse(ScreenRegionDetector.spansWholeScreen(0.1f, 0.35f, 0.70f, 0.80f))
    }
}