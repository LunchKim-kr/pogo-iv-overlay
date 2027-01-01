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

    private fun scan(id: Long, cp: Int, atk: Int, species: String = "dragonite") =
        sampleEntry(id, "망나뇽", 90.0).copy(
            speciesId = species, cp = cp, atk = atk, familyKey = "FAMILY_DRATINI", ivVerified = true,
            rawSpeciesId = species, rawCp = cp, rawAtk = atk, rawDef = 14, rawSta = 13
        )

    @Test
    fun correctedCpAndIvSurviveRescanWithTheSameMisread() {
        HistoryRepository.replaceAllForTest(emptyList())
        HistoryRepository.addOrMerge(scan(1L, 346, 14))
        val stored = HistoryRepository.all().first()
        assertTrue(HistoryRepository.updateIfUnchanged(stored, stored.copy(cp = 3456, atk = 15, manuallyEdited = true)))

        // 같은 오독(CP 346, 공격 14)이 다시 나와도 고친 값이 남고 기록이 늘지 않는다.
        val (again, merged) = HistoryRepository.addOrMerge(scan(2L, 346, 14))
        assertTrue(merged)
        assertEquals(1L, again.id)
        assertEquals(3456, again.cp)
        assertEquals(15, again.atk)
        assertEquals(1, HistoryRepository.all().size)

        // 이번에는 제대로 읽혀도 같은 기록으로 이어진다.
        assertEquals(1L, HistoryRepository.addOrMerge(scan(3L, 3456, 15)).first.id)
        // 공격이 다른 개체는 합치지 않는다.
        assertTrue(!HistoryRepository.addOrMerge(scan(4L, 346, 12)).second)
        assertEquals(2, HistoryRepository.all().size)
    }

    @Test
    fun ambiguousCorrectedRecordsAreNotMergedAutomatically() {
        val a = scan(1L, 346, 14).copy(cp = 3456, manuallyEdited = true)
        val b = scan(2L, 346, 14).copy(cp = 3460, manuallyEdited = true)
        HistoryRepository.replaceAllForTest(listOf(a, b))
        assertTrue(!HistoryRepository.addOrMerge(scan(3L, 346, 14)).second)
        // 새로 생긴 기록이 다음 스캔을 받으므로 기록이 계속 늘지는 않는다.
        assertEquals(3L, HistoryRepository.addOrMerge(scan(4L, 346, 14)).first.id)
        assertEquals(3, HistoryRepository.all().size)
    }

    @Test
    fun recordSplitByUserKeepsReceivingItsExactScanWithoutGrowth() {
        // A: 346을 3456으로 고친 기록, B: 같은 오독을 사용자가 '다른 개체'로 따로 저장한 기록.
        val a = scan(1L, 346, 14).copy(cp = 3456, manuallyEdited = true)
        val b = scan(2L, 346, 14).copy(manuallyEdited = true)
        HistoryRepository.replaceAllForTest(listOf(a, b))
        repeat(3) { assertEquals(2L, HistoryRepository.addOrMerge(scan(10L + it, 346, 14)).first.id) }
        assertEquals(2, HistoryRepository.all().size)
        assertEquals(a, HistoryRepository.all().first { it.id == 1L })
        assertEquals(b, HistoryRepository.all().first { it.id == 2L })
    }

    @Test
    fun mergingKeepsFingerprintAndOnlyProvenFormClearsUncertainty() {
        val corrected = scan(1L, 346, 14).copy(cp = 3456, manuallyEdited = true)
        HistoryRepository.replaceAllForTest(listOf(corrected))
        val confirmed = scan(2L, 3456, 14).copy(manuallyEdited = true, formUncertain = true)
        val merged = HistoryRepository.addOrMerge(confirmed).first
        assertEquals(1L, merged.id)
        assertEquals(346, merged.rawCp)
        assertTrue(!merged.formUncertain)

        // v3.3.0 기록은 폼을 확인한 적이 없으므로 불확실함을 지우는 근거가 아니다.
        val legacy = scan(3L, 900, 10).copy(ivVerified = null, rawSpeciesId = null, rawCp = null)
        HistoryRepository.replaceAllForTest(listOf(legacy))
        val rescanned = HistoryRepository.addOrMerge(scan(4L, 900, 10).copy(formUncertain = true)).first
        assertEquals(3L, rescanned.id)
        assertTrue(rescanned.formUncertain)
        // 이로치만 고친 옛 기록도 폼을 확인한 것은 아니다. 그림자로 저장된 기록은 확인된 것으로 본다.
        for ((species, uncertain) in listOf("dragonite" to true, "dragonite_shadow" to false)) {
            val tagged = legacy.copy(speciesId = species, isShiny = true, manuallyEdited = true)
            HistoryRepository.replaceAllForTest(listOf(tagged))
            val again = HistoryRepository.addOrMerge(scan(5L, 900, 10).copy(formUncertain = true)).first
            assertEquals(3L, again.id)
            assertEquals(species, uncertain, again.formUncertain)
        }
    }

    @Test
    fun confidentRescanConfirmsMatchingDraftButNotDifferentIv() {
        val draft = scan(1L, 3456, 14).copy(ivVerified = false, manuallyEdited = true)
        HistoryRepository.replaceAllForTest(listOf(draft))
        assertTrue(!HistoryRepository.addOrMerge(scan(2L, 3456, 14)).first.needsCheck)
        HistoryRepository.replaceAllForTest(listOf(draft.copy(atk = 15)))
        assertTrue(HistoryRepository.addOrMerge(scan(3L, 3456, 14)).first.needsCheck)
    }

    @Test
    fun savedMatchForUnreadableBarsMustBeUniqueAndVerified() {
        val a = scan(1L, 346, 14).copy(cp = 3456, manuallyEdited = true)
        HistoryRepository.replaceAllForTest(listOf(a))
        assertEquals(a, HistoryRepository.findSavedMatch("dragonite", 346))
        assertEquals(a, HistoryRepository.findSavedMatch("dragonite", 3456))
        assertEquals(null, HistoryRepository.findSavedMatch("dragonair", 3456))
        assertEquals(null, HistoryRepository.findSavedMatch(null, 3456))
        HistoryRepository.replaceAllForTest(listOf(a, scan(2L, 3456, 3)))
        assertEquals(null, HistoryRepository.findSavedMatch("dragonite", 3456))
        HistoryRepository.replaceAllForTest(listOf(a.copy(ivVerified = false)))
        assertEquals(null, HistoryRepository.findSavedMatch("dragonite", 3456))
    }

    @Test
    fun editingCpAloneDoesNotConfirmIvOrForm() {
        val original = scan(1L, 346, 14).copy(ivVerified = false, formUncertain = true)
        val cpOnly = HistoryRepository.withReviewState(original, original.copy(cp = 3456), confirmed = false)
        assertEquals(false, cpOnly.ivVerified)
        assertTrue(cpOnly.formUncertain)
        assertTrue(!HistoryRepository.withReviewState(original, original, confirmed = true).needsCheck)
        val settled = original.copy(atk = 15, isDynamax = true)
        assertTrue(!HistoryRepository.withReviewState(original, settled, confirmed = false).needsCheck)
    }

    @Test
    fun staleCardCannotReviveOrOverwriteRecord() {
        val original = scan(1L, 3456, 15)
        HistoryRepository.replaceAllForTest(listOf(original))
        val editedElsewhere = original.copy(cp = 3500)
        assertTrue(HistoryRepository.updateIfUnchanged(original, editedElsewhere))
        assertTrue(!HistoryRepository.updateIfUnchanged(original, original.copy(isShiny = true)))
        assertEquals(editedElsewhere, HistoryRepository.all().single())
        HistoryRepository.delete(1L)
        assertTrue(!HistoryRepository.updateIfUnchanged(editedElsewhere, editedElsewhere))
        assertEquals(0, HistoryRepository.all().size)
    }

    @Test
    fun needsCheckSurvivesJsonAndFlagsLegacyZeroRecords() {
        val fields = scan(1L, 346, 14).copy(ivVerified = false, formUncertain = true)
        assertEquals(fields, HistoryRepository.parseJson(HistoryRepository.toJson(listOf(fields))).single())

        // v3.3.0 기록에는 새 항목이 없다. 0/0/0만 확인 대상이 된다.
        val legacy = """[{"id":1,"atk":0,"def":0,"sta":0,"manuallyEdited":true},{"id":2,"atk":1,"def":2,"sta":3}]"""
        val (zero, normal) = HistoryRepository.parseJson(legacy)
        assertTrue(zero.needsCheck)
        assertTrue(!normal.needsCheck)
        assertTrue(!zero.copy(ivVerified = true).needsCheck)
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
