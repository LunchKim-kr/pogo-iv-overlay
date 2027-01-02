package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.Random
import kotlin.math.floor

class SpeciesInfererTest {

    private fun species(ko: String) = PokemonDatabase.findByKoreanName(ko)!!

    private class Mon(val meta: PokemonMeta, val atk: Int, val def: Int, val sta: Int, level: Double) {
        val cp = IvRankCalculator.cp(meta, atk, def, sta, level)
        val hp = maxOf(10, floor(IvRankCalculator.cpmForLevel(level) * (meta.baseSta + sta)).toInt())
    }

    private fun cps(vararg texts: String) =
        CpReader.candidates(texts.map { CpReader.Line(it, 60, "top", 0.5f) }, 1000)

    private fun infer(
        mon: Mon,
        lines: List<String>,
        cpText: String = "CP${mon.cp}",
        types: List<String> = emptyList()
    ): SpeciesInferer.Result? = SpeciesInferer.infer(
        SpeciesInferer.Evidence(
            lines = lines, cps = cps(cpText), maxHp = mon.hp, atk = mon.atk, def = mon.def, sta = mon.sta,
            typeIds = types, sizes = ShowcaseCalculator.readSizes(lines.joinToString("\n")),
            nameMatch = PokemonDatabase.findByNameRanked(allLines = lines, typeIds = types, cp = mon.cp)
        )
    )

    @Test
    fun bubbleNameBeatsNickname() {
        val mon = Mon(species("메가자리"), 15, 15, 15, 30.0)
        val lines = listOf("100 교환", "반짝반짝 포켓몬", "175 / 175 HP", "이 메가자리(을)를 잡은 날과 장소는 2021-06-19,", "대한민국")
        val r = infer(mon, lines)!!
        assertEquals("yanmega", r.meta.speciesId)
        assertEquals(SpeciesInferer.Basis.BUBBLE, r.basis)
        assertTrue(r.certain)
        assertEquals(mon.cp, r.cp)
        // 다른 포켓몬 이름을 별명으로 붙여도 말풍선을 따른다.
        assertEquals("yanmega", infer(mon, listOf("피카츄") + lines.drop(1))!!.meta.speciesId)
        // CP를 아예 못 읽어도 이름은 나온다.
        assertEquals("yanmega", SpeciesInferer.infer(SpeciesInferer.Evidence(lines = lines))!!.meta.speciesId)
    }

    @Test
    fun namesStartingWithTheBubbleWordAreNotCutOff() {
        for (ko in listOf("이브이", "이상해씨", "이어롭", "뮤", "뮤츠", "리자드", "리자몽")) {
            val line = "이 $ko(을)를 잡은 날과 장소는 2020-09-14,"
            val r = SpeciesInferer.infer(SpeciesInferer.Evidence(lines = listOf("100%", line)))
            assertEquals(ko, r?.meta?.baseKo)
        }
        // 띄어쓰기가 사라진 경우
        val r = SpeciesInferer.infer(SpeciesInferer.Evidence(lines = listOf("이이어롭(을)를 잡은 날과 장소는")))
        assertEquals("이어롭", r?.meta?.baseKo)
    }

    @Test
    fun candyAndNumbersPickTheEvolutionStage() {
        for (ko in listOf("파이리", "리자드", "리자몽")) {
            val mon = Mon(species(ko), 12, 14, 9, 22.0)
            val r = infer(mon, listOf("우리집 대장", "${mon.hp} / ${mon.hp} HP", "파이리의 사탕", "리자몽의 메가 에너지"))!!
            assertEquals(ko, r.meta.baseKo)
            assertTrue(ko, r.certain)
        }
    }

    @Test
    fun candyPartlyHiddenByTheLeaderStillWorks() {
        val mon = Mon(species("메타그로스"), 15, 15, 15, 40.0)
        assertEquals("metagross", infer(mon, listOf("100%", "메탕의 사"))!!.meta.speciesId)
        val spoink = Mon(species("피그점프"), 4, 8, 7, 18.0)
        assertEquals("spoink", infer(spoink, listOf("교환용", "점프의 사탕XL"))!!.meta.speciesId)
    }

    @Test
    fun nicknameOfAnotherSpeciesIsOnlyAnEstimate() {
        val mon = Mon(species("망나뇽"), 15, 14, 13, 30.0)
        val r = infer(mon, listOf("피카츄", "${mon.hp} / ${mon.hp} HP"))!!
        assertEquals("dragonite", r.meta.speciesId)
        assertFalse(r.certain)
        // 이름이 그대로고 수치도 맞으면 확정이다.
        assertTrue(infer(mon, listOf("망나뇽98", "${mon.hp} / ${mon.hp} HP"))!!.certain)
    }

    @Test
    fun misreadCpIsReplacedOnlyByAnotherNumberThatWasRead() {
        val mon = Mon(species("망나뇽"), 15, 14, 13, 30.0)
        val candidates = cps("CP${mon.cp + 300}", "CP${mon.cp}")
        val r = SpeciesInferer.infer(
            SpeciesInferer.Evidence(
                listOf("이 망나뇽(을)를 잡은 날과 장소는"), candidates, mon.hp, mon.atk, mon.def, mon.sta
            )
        )!!
        assertEquals(mon.cp, r.cp)
    }

    /** 도감 전체에서 이름이 "100%"인 화면을 만들어, 남은 단서만으로 얼마나 맞히는지 잰다. */
    @Test
    fun nicknamedSpecimensAcrossTheWholeDex() {
        val rnd = Random(7)
        val base = PokemonDatabase.all.filter { it.defaultForm && !it.shadow && !it.isMegaOrPrimal }
        val families = base.groupBy { it.familyId ?: it.speciesId }
        var total = 0
        var numbersOnly = 0
        var withTypes = 0
        var withCandy = 0
        var certainWrong = 0
        for (m in base) {
            val mon = Mon(m, rnd.nextInt(16), rnd.nextInt(16), rnd.nextInt(16), 15.0 + rnd.nextInt(50) * 0.5)
            if (mon.cp < 10) continue
            total++
            val r = (1.0 + rnd.nextGaussian() * 0.12).coerceIn(0.6, 1.6)
            val weight = m.baseWeightKg * maxOf(0.2, r * r + rnd.nextGaussian() * 0.12)
            val lines = listOf(
                "100%", "${mon.hp} / ${mon.hp} HP",
                String.format(Locale.US, "%.2fkg", weight), String.format(Locale.US, "%.2fm", m.baseHeightM * r)
            )
            val candyOwner = families.getValue(m.familyId ?: m.speciesId).let { f -> f.firstOrNull { it.parent == null } ?: f.first() }
            val a = infer(mon, lines)
            val b = infer(mon, lines, types = m.types)
            val c = infer(mon, lines + "${candyOwner.baseKo}의 사탕")
            if (a?.meta?.dex == m.dex) numbersOnly++
            if (b?.meta?.dex == m.dex) withTypes++
            if (c?.meta?.dex == m.dex) withCandy++
            for (x in listOf(a, b, c)) if (x != null && x.certain && x.meta.dex != m.dex) certainWrong++
        }
        println("INFER total=$total numbers=$numbersOnly types=$withTypes candy=$withCandy certainWrong=$certainWrong")
        assertTrue("numbers $numbersOnly/$total", numbersOnly >= total * 0.70)
        assertTrue("types $withTypes/$total", withTypes >= total * 0.95)
        assertTrue("candy $withCandy/$total", withCandy >= total * 0.97)
        assertTrue("certain but wrong: $certainWrong", certainWrong <= total * 0.005)
    }

    @Test
    fun partlyHiddenHeightIsCompletedOnlyWhenClear() {
        val lopunny = species("이어롭") // 기준 1.2m / 33.3kg
        // "0.9m"의 점이 빠진 것인지 "1.09m"의 앞이 가려진 것인지 알 수 없으면 비워 둔다.
        val r = ShowcaseCalculator.resolve(ShowcaseCalculator.readSizes("23.15kg\n09m"), lopunny, null)
        assertEquals(null, r.heightM)
        assertEquals(23.15, r.weightKg!!, 0.001)
        // 세 자리면 소수점 자리가 하나로 정해진다.
        val squirtle = ShowcaseCalculator.resolve(ShowcaseCalculator.readSizes("1025kg\n052m"), species("꼬부기"), null)
        assertEquals(0.52, squirtle.heightM!!, 0.001)
        assertEquals(10.25, squirtle.weightKg!!, 0.001)
        assertTrue(squirtle.heightEstimated)
        // 아주 큰 포켓몬은 앞자리 후보가 여럿이라 채우지 않는다.
        val big = PokemonDatabase.all.first { it.defaultForm && it.baseHeightM > 9 }
        assertEquals(null, ShowcaseCalculator.resolve(ShowcaseCalculator.readSizes("09m"), big, null).heightM)
    }

    @Test
    fun sizesAreReadAsTheGamePrintsThem() {
        // 게임은 끝의 0을 지운다(실제 화면: 2.1m, 0.6m). 1을 l로 읽는 일도 잦다.
        assertEquals(listOf(2.1), ShowcaseCalculator.readSizes("2.lm").heights)
        assertEquals(listOf(0.6), ShowcaseCalculator.readSizes("0.6m").heights)
        assertEquals(listOf(1.29), ShowcaseCalculator.readSizes("l.29m").heights)
        assertEquals(listOf(1012.34), ShowcaseCalculator.readSizes("1,012.34kg").weights)
        assertTrue(ShowcaseCalculator.readSizes("1.38m").rawHeights.isEmpty())
        assertTrue(ShowcaseCalculator.readSizes("48kg").weights.isEmpty())
    }

    @Test
    fun candyXlIsNotASizeBadge() {
        assertEquals(null, ShowcaseCalculator.parseSizeTag("파이리의 사탕XL"))
        val venusaur = species("이상해꽃")
        assertEquals("XS", ShowcaseCalculator.sizeTagFor("XS", 1.29, false, venusaur))
        assertEquals("XS", ShowcaseCalculator.sizeTagFor(null, 1.29, false, venusaur))
        // 팀 리더 옆에 남은 "XL"만 읽혀도 키가 보통이면 배지로 보지 않는다.
        assertEquals(null, ShowcaseCalculator.sizeTagFor("XL", 2.1, false, venusaur))
        assertEquals("XXL", ShowcaseCalculator.sizeTagFor("XL", 3.4, false, venusaur))
    }

    /** 사용자가 보내 준 실제 화면 네 개의 값. 종·IV·HP만으로 CP가 하나로 정해진다. */
    @Test
    fun hiddenCpIsComputedFromTheRestOfTheScreen() {
        class Shot(val ko: String, val atk: Int, val def: Int, val sta: Int, val hp: Int, val cp: Int)
        for (s in listOf(
            Shot("이상해꽃", 14, 10, 11, 134, 1891), Shot("이상해꽃", 14, 13, 13, 148, 2298),
            Shot("파이리", 15, 11, 14, 68, 410), Shot("리자몽", 11, 12, 11, 117, 1594)
        )) {
            val possible = CpReader.possibleCps(species(s.ko), s.atk, s.def, s.sta, s.hp)
            assertEquals(s.cp, CpReader.complete(emptyList(), possible))
        }
        val zard = CpReader.possibleCps(species("리자몽"), 11, 12, 11, 117)
        // 날개 사이로 "59"만 보이거나 "CP159"까지만 보인 장면
        assertEquals(1594, CpReader.complete(cps("59"), zard))
        assertEquals(1594, CpReader.complete(cps("CP159"), zard))
        // 또렷하게 읽은 다른 CP를 계산값으로 덮어쓰지 않는다.
        assertEquals(null, CpReader.complete(cps("CP2011"), zard))
        // 둘 이상 가능하면 보인 조각으로 고르고, 조각도 없으면 정하지 않는다.
        assertEquals(1594, CpReader.complete(cps("59"), listOf(1554, 1594)))
        assertEquals(null, CpReader.complete(emptyList(), listOf(1554, 1594)))
    }

    /** 실제 화면에서 읽히는 줄 그대로. 별명 "쇼케이상해꽃", 가려진 글자까지 포함한다. */
    @Test
    fun linesFromRealScreenshots() {
        val venu = infer(
            Mon(species("이상해꽃"), 14, 10, 11, 25.0),
            listOf("CP1891", "쇼케이상해꽃", "134 / 134 HP", "2026", "12-19", "2.lm", "98.63kg", "303,892", "의 사탕X",
                "이 이상해꽃(을)를 잡은 날과 장소는 2026-12-", "19, 대한민국")
        )!!
        assertEquals("venusaur", venu.meta.speciesId)
        assertEquals(1891, venu.cp)
        assertTrue(venu.certain)
        // CP가 날개에 가려 안 읽혀도 종은 확정된다.
        val zard = SpeciesInferer.infer(
            SpeciesInferer.Evidence(
                lines = listOf("9", "리자몽", "117/117 HP", "불꽃 / 비행", "파이리의 사탕", "몽 메가 에", "이 리자몽(을)를 잡은 날과 장소는 2026-12-"),
                maxHp = 117, atk = 11, def = 12, sta = 11
            )
        )!!
        assertEquals("charizard", zard.meta.speciesId)
        assertTrue(zard.certain)
        assertTrue(VisualFeatureDetector.dynamaxKeywordIn("다이맥"))
    }

    @Test
    fun dynamaxIconIsFoundWithoutItsLabel() {
        val w = 480
        val h = 1075
        fun screen(cx: Int, cy: Int, radius: Int) = IntArray(w * h) { i ->
            val dx = i % w - cx
            val dy = i / w - cy
            val d = dx * dx + dy * dy
            val cross = kotlin.math.abs(kotlin.math.abs(dx) - kotlin.math.abs(dy)) <= 3
            if (d <= radius * radius && !cross) (0xFF shl 24) or (205 shl 16) or (108 shl 8) or 117 else 0xFFF2EABC.toInt()
        }
        assertTrue(VisualFeatureDetector.detectMaxIcon(screen(177, 613, 22), w, h))
        assertFalse(VisualFeatureDetector.detectMaxIcon(screen(177, 613, 9), w, h))
        // 가운데의 타입 아이콘
        assertFalse(VisualFeatureDetector.detectMaxIcon(screen(222, 519, 15), w, h))
        assertFalse(VisualFeatureDetector.detectMaxIcon(screen(0, 0, 1), w, h))
    }

    @Test
    fun hpAndCpSurviveTypicalOcrDamage() {
        assertEquals(94, CpReader.parseMaxHp(listOf("94 94 HP")))
        assertEquals(149, CpReader.parseMaxHp(listOf("149 149")))
        assertEquals(172, CpReader.parseMaxHp(listOf("172/ 172十鬱")))
        assertEquals(null, CpReader.parseMaxHp(listOf("3 / 20", "20 30", "100%")))
        fun top(vararg l: CpReader.Line) = CpReader.candidates(l.toList(), 1000).firstOrNull()?.value
        assertEquals(4286, top(CpReader.Line("04286", 60, "top", 0.5f)))
        assertEquals(4286, top(CpReader.Line("CP", 62, "top", 0.42f), CpReader.Line("4286", 55, "top", 0.52f)))
        // 구석의 배터리 숫자보다 가운데 숫자
        assertEquals(812, top(CpReader.Line("87", 10, "top", 0.9f), CpReader.Line("812", 60, "top", 0.5f)))
    }

    @Test
    fun whiteTextIsSeparatedFromBrightGoldenSky() {
        val w = 200
        val h = 90
        fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        // 왼쪽에서 오른쪽으로 150 → 215까지 밝아지는 하늘 위의 흰 획
        fun isStroke(x: Int, y: Int) = y in 30..60 && x in 40..160 && x % 20 in 0..4
        val px = IntArray(w * h) { i -> if (isStroke(i % w, i / w)) gray(252) else gray(150 + (i % w) * 65 / w) }
        val out = CpReader.localContrastText(px, w, h)
        val black = 0xFF000000.toInt()
        for (y in 0 until h) for (x in 0 until w) {
            assertEquals("$x,$y", isStroke(x, y), out[y * w + x] == black)
        }
    }

    @Test
    fun estimatedNamesWaitForConfirmation() {
        val e = HistoryEntry(
            id = 1, timestamp = 1, name = "망나뇽", enName = "Dragonite", speciesId = "dragonite", cp = 2890, atk = 15, def = 14, sta = 13,
            ivPercent = 93.3, ivVerified = true, nameEstimated = true
        )
        assertTrue(e.needsCheck)
        val back = HistoryRepository.parseJson(HistoryRepository.toJson(listOf(e))).single()
        assertNotNull(back)
        assertTrue(back.nameEstimated)
        assertFalse(HistoryRepository.withReviewState(e, e, confirmed = true).needsCheck)
        assertFalse(HistoryRepository.withReviewState(e, e.copy(speciesId = "dragonair"), confirmed = false).needsCheck)
    }
}
