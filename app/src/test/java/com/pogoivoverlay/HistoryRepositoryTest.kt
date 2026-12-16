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
    }
}
