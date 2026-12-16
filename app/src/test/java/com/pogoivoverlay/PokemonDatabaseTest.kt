package com.pogoivoverlay

import org.junit.Assert.assertEquals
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
}
