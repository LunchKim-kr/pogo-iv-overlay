package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PokemonDatabaseTest {

    @Test
    fun fullPokedexIsLoaded() {
        val all = PokemonDatabase.all
        assertEquals(1754, all.size)
        assertTrue(all.all { it.ko.isNotBlank() && it.en.isNotBlank() && it.baseKo.isNotBlank() })
        val dexSet = all.map { it.dex }.toSet()
        for (dex in 1..1025) {
            assertTrue("missing dex $dex", dex in dexSet)
        }
    }

    @Test
    fun allFormsHaveDistinctSpeciesIdsAndBaseStats() {
        val all = PokemonDatabase.all
        assertEquals(all.size, all.map { it.speciesId }.toSet().size)
        assertTrue(all.all { it.baseAtk > 0 && it.baseDef > 0 && it.baseSta > 0 })
        val mewtwo = all.first { it.speciesId == "mewtwo" }
        assertEquals(300, mewtwo.baseAtk)
        assertEquals(182, mewtwo.baseDef)
        assertEquals(214, mewtwo.baseSta)
    }

    @Test
    fun koreanAndEnglishNamesMatch() {
        assertEquals("dragonite", PokemonDatabase.findByName("망나뇽")?.speciesId)
        assertEquals("dragonite", PokemonDatabase.findByName("Dragonite")?.speciesId)
        assertEquals("dragonite", PokemonDatabase.findByKoreanName("망나뇽")?.speciesId)
        assertEquals("ninetales_alolan", PokemonDatabase.findByName("알로라 나인테일")?.speciesId)
        assertEquals("meowth_galarian", PokemonDatabase.findByName("가라르 나옹")?.speciesId)
        assertEquals("charizard_mega_x", PokemonDatabase.findByName("메가 리자몽 X")?.speciesId)
        assertEquals("giratina_origin", PokemonDatabase.findByName("기라티나 오리진")?.speciesId)
        assertEquals("giratina_altered", PokemonDatabase.findByName("기라티나 어나더")?.speciesId)
        assertEquals("necrozma_dusk_mane", PokemonDatabase.findByName("네크로즈마 황혼의 갈기")?.speciesId)
        assertEquals("darmanitan_galarian_zen", PokemonDatabase.findByName("가라르 불비달마 달마모드")?.speciesId)
        assertEquals("deoxys_defense", PokemonDatabase.findByName("테오키스 디펜스폼")?.speciesId)
    }

    @Test
    fun normalizationStripsSymbolsNoiseAndSpaces() {
        assertEquals("망나뇽", PokemonDatabase.normalizeName("★ 그림자 망나뇽 ♂"))
        assertEquals("pikachu", PokemonDatabase.normalizeName("Shadow Pikachu"))
        assertEquals("리자몽", PokemonDatabase.normalizeName("정화된 리자몽!"))
        assertEquals("dragonite", PokemonDatabase.normalizeName("Dragonite ★"))
    }

    @Test
    fun fuzzyMatchingHandlesOcrTypos() {
        // 망나룡 is a one-character OCR error of 망나뇽.
        assertEquals("dragonite", PokemonDatabase.findByNameLines(listOf("평가하기", "망나룡", "공격"))?.speciesId)
        // English OCR typo (Levenshtein distance 1).
        assertEquals("garchomp", PokemonDatabase.findByNameLines(listOf("Garchomq"))?.speciesId)
        // Random UI text should not match anything.
        assertNull(PokemonDatabase.findByName("알 수 없는 텍스트"))
        assertNull(PokemonDatabase.findByNameLines(listOf("평가하기", "별의모래", "포켓몬을 조사한다")))
    }

    @Test
    fun OCRLinesWithNoiseMatchCorrectSpecies() {
        assertEquals("dragonite", PokemonDatabase.findByNameLines(listOf("CP 3456", "★ 그림자 망나뇽", "체력"))?.speciesId)
        assertEquals("garchomp", PokemonDatabase.findByNameLines(listOf("한카리아스 (수컷)"))?.speciesId)
        assertEquals("zacian_crowned_sword", PokemonDatabase.findByNameLines(listOf("자시안 검왕"))?.speciesId)
        assertEquals("zacian_hero", PokemonDatabase.findByNameLines(listOf("자시안"))?.speciesId)
        assertEquals("azumarill", PokemonDatabase.findByNameLines(listOf("마릴리"))?.speciesId)
    }

    @Test
    fun everySpeciesHasBaseHeightAndWeight() {
        val all = PokemonDatabase.all
        assertTrue("모든 종에 기준 키가 있어야 한다", all.all { it.baseHeightM > 0.0 })
        assertTrue("모든 종에 기준 몸무게가 있어야 한다", all.all { it.baseWeightKg > 0.0 })
        assertEquals(0.7, all.first { it.speciesId == "bulbasaur" }.baseHeightM, 0.0001)
        assertEquals(6.9, all.first { it.speciesId == "bulbasaur" }.baseWeightKg, 0.0001)
        assertEquals(2.1, all.first { it.speciesId == "snorlax" }.baseHeightM, 0.0001)
        assertEquals(460.0, all.first { it.speciesId == "snorlax" }.baseWeightKg, 0.0001)
        assertEquals(0.6, all.first { it.speciesId == "vulpix_alolan" }.baseHeightM, 0.0001)
        assertEquals(9.9, all.first { it.speciesId == "vulpix_alolan" }.baseWeightKg, 0.0001)
        assertEquals(14.5, all.first { it.speciesId == "wailord" }.baseHeightM, 0.0001)
    }

    @Test
    fun formLabelsAreReadFromNames() {
        assertEquals("일반", PokemonDatabase.findByKoreanName("식스테일")!!.formLabel)
        assertEquals("알로라", PokemonDatabase.findByKoreanName("알로라 식스테일")!!.formLabel)
        assertEquals("가라르", PokemonDatabase.findByKoreanName("가라르 나옹")!!.formLabel)
        assertEquals("메가", PokemonDatabase.findByKoreanName("메가 리자몽 X")!!.formLabel)
        val shadow = PokemonDatabase.all.first { it.speciesId == "dragonite_shadow" }
        assertEquals("그림자", shadow.formLabel)
    }

    @Test
    fun formOptionsListRegionalVariantsForSameDex() {
        val vulpix = PokemonDatabase.findByKoreanName("식스테일")!!
        val options = PokemonDatabase.formOptions(vulpix)
        val labels = options.map { it.formLabel }
        assertTrue(labels.contains("일반"))
        assertTrue(labels.contains("알로라"))
        assertTrue(labels.contains("그림자"))
        assertEquals("알로라", PokemonDatabase.formByLabel(vulpix, "알로라")!!.formLabel)
        assertEquals("vulpix_alolan", PokemonDatabase.formByLabel(vulpix, "알로라")!!.speciesId)

        // 지역폼이 없는 종은 하나만 나온다.
        val dragonite = PokemonDatabase.findByKoreanName("망나뇽")!!
        assertTrue(PokemonDatabase.formOptions(dragonite).size <= 2)
    }

    @Test
    fun everySpeciesHasTypes() {
        val valid = setOf(
            "normal", "fire", "water", "electric", "grass", "ice", "fighting", "poison",
            "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy"
        )
        val all = PokemonDatabase.all
        assertTrue("모든 항목에 1~2개 타입이 있어야 한다", all.all { it.types.size in 1..2 })
        assertTrue("알 수 없는 타입이 있으면 안 된다", all.all { m -> m.types.all { it in valid } })
        assertEquals(listOf("grass", "poison"), all.first { it.speciesId == "bulbasaur" }.types)
        assertEquals(listOf("ice"), all.first { it.speciesId == "vulpix_alolan" }.types)
        assertEquals(listOf("steel"), all.first { it.speciesId == "meowth_galarian" }.types)
        assertEquals(listOf("ghost", "dragon"), all.first { it.speciesId == "giratina_origin" }.types)
    }

    @Test
    fun typeBasedFormMatchingPicksRegionalForm() {
        val vulpix = PokemonDatabase.findByKoreanName("식스테일")!!
        assertEquals("vulpix_alolan", PokemonDatabase.matchFormByTypes(vulpix, listOf("ice"))!!.speciesId)
        assertEquals("vulpix", PokemonDatabase.matchFormByTypes(vulpix, listOf("fire"))!!.speciesId)
        assertNull(PokemonDatabase.matchFormByTypes(vulpix, listOf("grass", "poison")))

        val meowth = PokemonDatabase.findByKoreanName("나옹")!!
        assertEquals("meowth_alolan", PokemonDatabase.matchFormByTypes(meowth, listOf("dark"))!!.speciesId)
        assertEquals("meowth_galarian", PokemonDatabase.matchFormByTypes(meowth, listOf("steel"))!!.speciesId)
        assertEquals("meowth", PokemonDatabase.matchFormByTypes(meowth, listOf("normal"))!!.speciesId)

        // 같은 도감번호의 지역폼이 없는 종은 타입이 맞아도 그대로다(바뀔 폼이 없다).
        val dragonite = PokemonDatabase.findByKoreanName("망나뇽")!!
        assertEquals("dragonite", PokemonDatabase.matchFormByTypes(dragonite, listOf("dragon", "flying"))!!.speciesId)
        assertNull(PokemonDatabase.matchFormByTypes(dragonite, listOf("grass", "poison")))
    }

    @Test
    fun nameMatchUsesDetectedTypesToChooseRegionalForm() {
        val lines = listOf("나옹", "CP 421")
        assertEquals("meowth", PokemonDatabase.findByNameLines(lines)!!.speciesId)
        assertEquals("meowth_alolan", PokemonDatabase.findByNameLines(lines, null, listOf("dark"))!!.speciesId)
        assertEquals("meowth_galarian", PokemonDatabase.findByNameLines(lines, null, listOf("steel"))!!.speciesId)

        val vulpixLines = listOf("식스테일", "CP 421")
        assertEquals("vulpix_alolan", PokemonDatabase.findByNameLines(vulpixLines, null, listOf("ice"))!!.speciesId)
        // 타입이 기본폼과 같으면 그대로 기본폼
        assertEquals("vulpix", PokemonDatabase.findByNameLines(vulpixLines, null, listOf("fire"))!!.speciesId)
        // 화면에 '알로라' 단서가 있으면 타입이 없어도 알로라
        assertEquals("vulpix_alolan", PokemonDatabase.findByNameLines(vulpixLines, "알로라")!!.speciesId)
    }

    @Test
    fun shadowFormOfConvertsSameForm() {
        val bulbasaur = PokemonDatabase.findByKoreanName("이상해씨")!!
        assertEquals("bulbasaur_shadow", PokemonDatabase.shadowFormOf(bulbasaur)!!.speciesId)
        val alolanVulpix = PokemonDatabase.findByKoreanName("알로라 식스테일")!!
        assertEquals("vulpix_alolan_shadow", PokemonDatabase.shadowFormOf(alolanVulpix)!!.speciesId)
        val dragonite = PokemonDatabase.findByKoreanName("망나뇽")!!
        assertEquals("dragonite_shadow", PokemonDatabase.shadowFormOf(dragonite)!!.speciesId)
        // 이미 그림자면 그대로, 메가는 그림자 폼이 없다.
        val shadow = PokemonDatabase.all.first { it.speciesId == "bulbasaur_shadow" }
        assertEquals("bulbasaur_shadow", PokemonDatabase.shadowFormOf(shadow)!!.speciesId)
        val mega = PokemonDatabase.findByKoreanName("메가 리자몽 X")!!
        assertNull(PokemonDatabase.shadowFormOf(mega))
    }

    @Test
    fun nameMatchAppliesShadowAndTypesTogether() {
        // 실제 그림자 화면: 이름은 '이상해씨', OCR 타입은 풀/독, 화면은 그림자.
        val bulba = PokemonDatabase.findByNameLines(listOf("이상해씨", "CP 375"), null, listOf("grass", "poison"), true)!!
        assertEquals("bulbasaur_shadow", bulba.speciesId)
        assertEquals("그림자", bulba.formLabel)

        // 지역폼 + 그림자: 이름 '식스테일', 타입 얼음, 그림자 → 그림자 알로라 식스테일.
        val alolanShadow = PokemonDatabase.findByNameLines(listOf("식스테일"), null, listOf("ice"), true)!!
        assertEquals("vulpix_alolan_shadow", alolanShadow.speciesId)
        assertEquals("그림자", alolanShadow.formLabel)

        // 그림자가 아니면 타입 매칭만 적용된다.
        val alolan = PokemonDatabase.findByNameLines(listOf("식스테일"), null, listOf("ice"), false)!!
        assertEquals("vulpix_alolan", alolan.speciesId)
        assertEquals("알로라", alolan.formLabel)
    }

    @Test
    fun formHintUpgradesBaseNameToRegionalForm() {
        // 게임 화면에는 '식스테일'만 보이지만 위쪽에 '알로라' 단서가 있는 경우
        val lines = listOf("식스테일", "CP 421")
        assertEquals("vulpix", PokemonDatabase.findByNameLines(lines)!!.speciesId)
        assertEquals("vulpix_alolan", PokemonDatabase.findByNameLines(lines, "알로라")!!.speciesId)
        assertEquals("vulpix", PokemonDatabase.findByNameLines(lines, "일반")!!.speciesId)
    }

    @Test
    fun searchFindsKoreanAndEnglishNames() {
        val ko = PokemonDatabase.search("망나", 20)
        assertTrue(ko.isNotEmpty())
        assertEquals("dragonite", ko.first().speciesId)

        val en = PokemonDatabase.search("dragon", 20)
        assertTrue(en.any { it.speciesId == "dragonite" })

        val form = PokemonDatabase.search("알로라 나인", 20)
        assertTrue(form.any { it.speciesId == "ninetales_alolan" })

        val defaultList = PokemonDatabase.search("", 20)
        assertEquals(20, defaultList.size)
        assertTrue(defaultList.all { it.defaultForm && !it.shadow })
    }

    @Test
    fun evolutionCandidatesIncludeAllEvolutionsAndMegas() {
        val dratini = PokemonDatabase.findByKoreanName("미뇽")!!
        assertEquals("dratini", dratini.speciesId)
        val dratiniEvolutions = PokemonDatabase.evolutionCandidates(dratini).map { it.speciesId }
        assertTrue(dratiniEvolutions.contains("dragonair"))
        assertTrue(dratiniEvolutions.contains("dragonite"))
        assertEquals("dratini", dratiniEvolutions.first())

        val charizard = PokemonDatabase.findByKoreanName("리자몽")!!
        val charizardEvolutions = PokemonDatabase.evolutionCandidates(charizard).map { it.speciesId }
        assertTrue(charizardEvolutions.contains("charizard_mega_x"))
        assertTrue(charizardEvolutions.contains("charizard_mega_y"))

        val eevee = PokemonDatabase.findByKoreanName("이브이")!!
        val eeveeEvolutions = PokemonDatabase.evolutionCandidates(eevee).map { it.speciesId }
        assertTrue(eeveeEvolutions.containsAll(listOf("vaporeon", "jolteon", "flareon", "espeon", "umbreon", "leafeon", "glaceon", "sylveon")))
    }

    @Test
    fun rankingsAreLoadedFromBundle() {
        val azu = PokemonDatabase.getRanking(PokemonDatabase.LEAGUE_GREAT, "azumarill")
        assertNotNull(azu)
        assertEquals(39, azu!!.rank)
        assertEquals(90.1, azu.score, 0.01)
        assertEquals("S", azu.tier)

        val gira = PokemonDatabase.getRanking(PokemonDatabase.LEAGUE_ULTRA, "giratina_altered")
        assertNotNull(gira)
        assertEquals(12, gira!!.rank)

        val dragoniteMaster = PokemonDatabase.getRanking(PokemonDatabase.LEAGUE_MASTER, "dragonite")
        assertNotNull(dragoniteMaster)
        assertEquals(76, dragoniteMaster!!.rank)
        assertEquals("B", dragoniteMaster.tier)

        assertNotNull(PokemonDatabase.rankingUpdatedAtLabel())
    }

    // ------------------------------------------------------------ 대표색(이로치) 필드 (v2.2.2)

    @Test
    fun shinyDistinctEntriesAlwaysCarryBothRepresentativeColors() {
        val db = PokemonDatabase.all
        val distinct = db.filter { it.shinyDistinct }
        assertTrue("색 차이가 큰 종이 충분히 있어야 한다: ${distinct.size}", distinct.size >= 400)
        for (m in distinct) {
            assertNotNull("${m.speciesId} nRgb", m.normalRgb)
            assertNotNull("${m.speciesId} sRgb", m.shinyRgb)
            assertTrue(m.normalRgb!! in 0..0xFFFFFF)
            assertTrue(m.shinyRgb!! in 0..0xFFFFFF)
            // 그림자 폼은 보라 오라 때문에 색 추정 대상이 아니다.
            assertFalse(m.speciesId, m.shadow)
        }
    }

    @Test
    fun colorsAreOnlyStoredForDistinctSpecies() {
        val db = PokemonDatabase.all
        val withColors = db.filter { it.normalRgb != null || it.shinyRgb != null }
        assertEquals(db.filter { it.shinyDistinct }.map { it.speciesId }, withColors.map { it.speciesId })
        // 파일 크기를 위해 shinyDistinct가 아닌 종에는 색을 저장하지 않는다.
        assertTrue(db.filter { !it.shinyDistinct }.all { it.normalRgb == null && it.shinyRgb == null })
    }

    @Test
    fun knownDistinctAndIndistinctShiniesMatchTheBrief() {
        val db = PokemonDatabase.all.associateBy { it.speciesId }
        // 눈에 띄게 색이 바뀌는 이로치.
        assertTrue(db.getValue("gyarados").shinyDistinct)
        assertTrue(db.getValue("charizard").shinyDistinct)
        assertTrue(db.getValue("kyogre").shinyDistinct)
        assertTrue(db.getValue("magikarp").shinyDistinct)
        // 거의 그대로인 이로치(오인식 방지).
        assertFalse(db.getValue("gengar").shinyDistinct)
        assertFalse(db.getValue("zapdos").shinyDistinct)
        assertFalse(db.getValue("pikachu").shinyDistinct)
        assertFalse(db.getValue("bulbasaur").shinyDistinct)
    }

    @Test
    fun representativeColorsAreFarApartWhereStored() {
        for (m in PokemonDatabase.all.filter { it.shinyDistinct }) {
            val a = m.normalRgb!!
            val b = m.shinyRgb!!
            val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
            val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
            val db = (a and 0xFF) - (b and 0xFF)
            val dist = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
            assertTrue("${m.speciesId} 대표색 거리 $dist", dist >= 50.0)
        }
    }

    // ------------------------------------------------------------ v3.3.0 파이리/리자드/메가 폼 인식

    @Test
    fun charmeleonAndCharmanderAreNotConfusedByCandyOrMegaEnergy() {
        val charmeleonLines = listOf(
            "CP 982",
            "리자드",
            "파이리의 사탕",
            "리자몽의 메가 에너지",
            "진화",
            "이 리자드(을)를 잡은 날과 장소는 2026-12-20, 서울."
        )
        assertEquals(
            "charmeleon",
            PokemonDatabase.findByNameRanked(
                allLines = charmeleonLines,
                nameBandLines = listOf("리자드", "파이리의 사탕"),
                fullText = charmeleonLines.joinToString("\n"),
                typeIds = listOf("fire"),
                cp = 982
            )?.speciesId
        )

        val charmanderLines = listOf(
            "CP 512",
            "파이리",
            "파이리의 사탕",
            "리자몽의 메가 에너지",
            "진화",
            "리자드"
        )
        assertEquals(
            "charmander",
            PokemonDatabase.findByNameRanked(
                allLines = charmanderLines,
                nameBandLines = listOf("파이리"),
                fullText = charmanderLines.joinToString("\n"),
                typeIds = listOf("fire"),
                cp = 512
            )?.speciesId
        )

        // 평가 말풍선 추출기
        assertEquals(
            "리자드",
            PokemonDatabase.extractAppraisalBubbleName("이 리자드(을)를 잡은\n날과 장소는 2026-12-20.")
        )
        assertEquals(
            "Charmeleon",
            PokemonDatabase.extractAppraisalBubbleName("This Charmeleon was caught on Dec 20, 2026.")
        )

        // CP 상한 타당성: CP 1450은 파이리(Lv51 최대 ~1121) 불가 → 리자드 선택
        assertEquals(
            "charmeleon",
            PokemonDatabase.findByNameRanked(
                allLines = listOf("파이리 리자드"),
                nameBandLines = listOf("파이리 리자드"),
                fullText = "파이리 리자드",
                typeIds = listOf("fire"),
                cp = 1450
            )?.speciesId
        )
    }

    @Test
    fun formOptionsIncludeMegaOnlyWhenRequested() {
        val charizard = PokemonDatabase.findByKoreanName("리자몽")!!
        val withMega = PokemonDatabase.formOptions(charizard, includeMega = true)
        assertTrue(withMega.any { it.speciesId == "charizard_mega_x" })
        assertTrue(withMega.any { it.speciesId == "charizard_mega_y" })
        assertEquals("메가 X", PokemonDatabase.formChipLabelOf(withMega.first { it.speciesId == "charizard_mega_x" }))
        assertEquals("메가 Y", PokemonDatabase.formChipLabelOf(withMega.first { it.speciesId == "charizard_mega_y" }))

        val dragonite = PokemonDatabase.findByKoreanName("망나뇽")!!
        assertTrue(PokemonDatabase.formOptions(dragonite).size <= 2)
    }
}
