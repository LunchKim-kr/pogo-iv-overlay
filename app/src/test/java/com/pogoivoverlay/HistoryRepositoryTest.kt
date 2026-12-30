package com.pogoivoverlay

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HistoryRepositoryTest {

    @After
    fun tearDown() {
        HistoryRepository.resetForTest()
    }

    private fun sampleEntry(id: Long, name: String, ivPercent: Double) = HistoryEntry(
        id = id,
        timestamp = 1000L + id,
        speciesId = "dragonite",
        name = name,
        enName = "Dragonite",
        cp = 3456,
        atk = 15,
        def = 14,
        sta = 13,
        ivPercent = ivPercent,
        greatRank = 2931,
        greatPercent = 93.86,
        greatLevel = 14.5,
        greatCp = 1500,
        greatMetaRank = 416,
        greatTier = "B",
        greatSpecies = "망나뇽",
        ultraRank = 727,
        ultraPercent = 96.79,
        ultraLevel = 24.5,
        ultraCp = 2499,
        ultraMetaRank = 389,
        ultraTier = "B",
        ultraSpecies = "망나뇽",
        masterMetaRank = 76,
        masterTier = "B",
        masterSpecies = "망나뇽",
        raidTier = "A"
    )

    @Test
    fun jsonRoundTripKeepsNullableFields() {
        val list = listOf(
            sampleEntry(1L, "망나뇽", 93.3),
            HistoryEntry(
                id = 2L, timestamp = 2000L, speciesId = null, name = "이름 미인식", enName = null,
                cp = null, atk = 3, def = 4, sta = 5, ivPercent = 26.7
            )
        )
        val json = HistoryRepository.toJson(list)
        val parsed = HistoryRepository.parseJson(json)
        assertEquals(2, parsed.size)
        assertEquals(list[0], parsed[0])
        assertEquals(list[1], parsed[1])
        assertNull(parsed[1].cp)
        assertNull(parsed[1].greatRank)
    }

    @Test
    fun addUpdateDeletePersistToFile() {
        val tmp = File.createTempFile("history_test", ".json")
        try {
            HistoryRepository.replaceAllForTest(emptyList(), tmp)
            HistoryRepository.add(sampleEntry(1L, "망나뇽", 93.3))
            HistoryRepository.add(sampleEntry(2L, "리자몽", 80.0))
            assertEquals(2, HistoryRepository.all().size)
            assertEquals("리자몽", HistoryRepository.all().first().name)

            val updated = sampleEntry(1L, "망나뇽", 95.5).copy(atk = 15, def = 15, sta = 15)
            assertTrue(HistoryRepository.update(updated))
            assertEquals(95.5, HistoryRepository.all().first { it.id == 1L }.ivPercent, 0.001)

            // Reload from disk through the same repository init path.
            HistoryRepository.resetForTest()
            HistoryRepository.replaceAllForTest(HistoryRepository.parseJson(tmp.readText()), tmp)
            assertEquals(2, HistoryRepository.all().size)

            assertTrue(HistoryRepository.delete(2L))
            assertEquals(1, HistoryRepository.all().size)
            assertNotNull(HistoryRepository.all().firstOrNull { it.id == 1L })
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun buildEntryCopiesEvaluationLeagueRanks() {
        val meta = PokemonDatabase.findByKoreanName("망나뇽")
        assertNotNull(meta)
        val eval = PokemonEvaluator.evaluate(meta, 15, 14, 13)
        val entry = HistoryRepository.buildEntry(10L, 5000L, meta, 3456, eval)
        assertEquals("dragonite", entry.speciesId)
        assertEquals("망나뇽", entry.name)
        assertEquals(3456, entry.cp)
        assertEquals(eval.great?.ivRank?.rank, entry.greatRank)
        assertEquals(eval.ultra?.ivRank?.rank, entry.ultraRank)
        assertEquals(eval.master?.metaRank?.rank, entry.masterMetaRank)
        assertEquals(93.333, entry.ivPercent, 0.01)
        assertEquals("일반", entry.formLabel)
    }

    @Test
    fun shinyBackgroundFormAndShowcaseSurviveJson() {
        val entry = HistoryEntry(
            id = 7L, timestamp = 9000L, speciesId = "ninetales_alolan", name = "알로라 나인테일",
            enName = "Ninetales (Alolan)", cp = 1480, atk = 2, def = 15, sta = 15,
            ivPercent = 71.1, raidTier = "D",
            isShiny = true, hasBackground = true, formLabel = "알로라", showcaseScore = 964
        )
        val parsed = HistoryRepository.parseJson(HistoryRepository.toJson(listOf(entry)))
        assertEquals(1, parsed.size)
        assertEquals(entry, parsed[0])
        assertTrue(parsed[0].isShiny)
        assertTrue(parsed[0].hasBackground)
        assertEquals("알로라", parsed[0].formLabel)
        assertEquals(964, parsed[0].showcaseScore)
        assertTrue(parsed[0].tagLine!!.contains("알로라"))
        assertTrue(parsed[0].tagLine!!.contains("✨ 이로치"))
        assertTrue(parsed[0].tagLine!!.contains("🏆 964점"))
    }

    @Test
    fun buildEntryStoresFormAndFlags() {
        val alolan = PokemonDatabase.findByKoreanName("알로라 나인테일")
        assertNotNull(alolan)
        val eval = PokemonEvaluator.evaluate(alolan, 2, 15, 15, EvaluatorConfig(), isShiny = true)
        val entry = HistoryRepository.buildEntry(
            11L, 6000L, alolan, 1480, eval, showcaseScore = 964
        )
        assertEquals("알로라", entry.formLabel)
        assertTrue(entry.isShiny)
        assertEquals(964, entry.showcaseScore)
        assertNull(entry.tagLine!!.let { if (it.contains("배경")) it else null })
    }

    @Test
    fun addOrMergeDeduplicatesIdenticalSpecimenAndPersistsNewFlags() {
        val tmp = File.createTempFile("history_merge_test", ".json")
        try {
            HistoryRepository.replaceAllForTest(emptyList(), tmp)
            val a = sampleEntry(1L, "망나뇽", 93.3).copy(isDynamax = true, familyKey = "FAMILY_DRATINI")
            val (saved1, merged1) = HistoryRepository.addOrMerge(a)
            assertTrue(!merged1)
            assertEquals(1, HistoryRepository.all().size)

            val b = sampleEntry(2L, "망나뇽", 93.3).copy(isDynamax = true, familyKey = "FAMILY_DRATINI", showcaseScore = 950)
            val (saved2, merged2) = HistoryRepository.addOrMerge(b)
            assertTrue(merged2)
            assertEquals(saved1.id, saved2.id)
            assertEquals(1, HistoryRepository.all().size)
            assertEquals(950, HistoryRepository.all().first().showcaseScore)

            val roundTrip = HistoryRepository.parseJson(HistoryRepository.toJson(HistoryRepository.all()))
            assertTrue(roundTrip.first().isDynamax)
            assertEquals("FAMILY_DRATINI", roundTrip.first().familyKey)

            val luckyOld = sampleEntry(3L, "미뇽", 50.0).copy(isLucky = true, catchYear = 2018, isOldCatch = true)
            val parsedLucky = HistoryRepository.parseJson(HistoryRepository.toJson(listOf(luckyOld))).first()
            assertTrue(parsedLucky.isLucky)
            assertEquals(2018, parsedLucky.catchYear)
            assertTrue(parsedLucky.isOldCatch)
            assertTrue(parsedLucky.tagLine!!.contains("🌟 반짝"))
            assertTrue(parsedLucky.tagLine!!.contains("2018년"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun costumeMegaAndManualEditArePersistedAndPreservedOnRescan() {
        val tmp = File.createTempFile("history_manual_edit_test", ".json")
        try {
            HistoryRepository.replaceAllForTest(emptyList(), tmp)
            val edited = sampleEntry(1L, "리자드", 75.0).copy(
                speciesId = "charmeleon",
                cp = 982,
                atk = 10,
                def = 12,
                sta = 12,
                familyKey = "FAMILY_CHARMANDER",
                isCostume = true,
                isMegaEvolved = true,
                manuallyEdited = true
            )
            HistoryRepository.addOrMerge(edited)

            // JSON 왕복 확인
            val parsed = HistoryRepository.parseJson(HistoryRepository.toJson(HistoryRepository.all())).first()
            assertTrue(parsed.isCostume)
            assertTrue(parsed.isMegaEvolved)
            assertTrue(parsed.manuallyEdited)
            assertTrue(parsed.tagLine!!.contains("🧬 메가"))
            assertTrue(parsed.tagLine!!.contains("🎀 의상"))

            // 동일 물리 개체(CP·IV·계열 동일)를 잘못된 종('파이리')으로 재스캔해도 사용자 수정값 유지
            val autoRescan = sampleEntry(2L, "파이리", 75.0).copy(
                speciesId = "charmander",
                cp = 982,
                atk = 10,
                def = 12,
                sta = 12,
                familyKey = "FAMILY_CHARMANDER",
                isCostume = false,
                isMegaEvolved = false,
                manuallyEdited = false
            )
            val (result, merged) = HistoryRepository.addOrMerge(autoRescan)
            assertTrue(merged)
            assertEquals(1L, result.id)
            assertEquals("charmeleon", result.speciesId)
            assertEquals("리자드", result.name)
            assertTrue(result.isCostume)
            assertTrue(result.isMegaEvolved)
            assertTrue(result.manuallyEdited)
            assertEquals(1, HistoryRepository.all().size)
        } finally {
            tmp.delete()
        }
    }
}
