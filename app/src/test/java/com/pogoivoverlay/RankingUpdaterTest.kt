package com.pogoivoverlay

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RankingUpdaterTest {

    @Test
    fun urlsPointToVerifiedPvpokeOverallRankings() {
        assertEquals(setOf("1500", "2500", "10000"), RankingUpdater.URLS.keys)
        for ((league, url) in RankingUpdater.URLS) {
            assertTrue(url.startsWith("https://raw.githubusercontent.com/pvpoke/pvpoke/master/"))
            assertTrue(url.endsWith("rankings-$league.json"))
        }
    }

    @Test
    fun parseLeagueRankingsKeepsRankScoreRatingOnly() {
        val raw = """
            [
              {"speciesId":"melmetal","speciesName":"Melmetal","rating":427,"score":94.1,"matchups":[],"moves":{}},
              {"speciesId":"azumarill","speciesName":"Azumarill","rating":381,"score":90.1,"counters":[]},
              {"speciesId":"melmetal","speciesName":"Duplicate","rating":1,"score":1.0}
            ]
        """.trimIndent()
        val obj = RankingUpdater.parseLeagueRankings(raw)
        assertEquals(2, obj.length())
        val mel = obj.getJSONObject("melmetal")
        assertEquals(1, mel.getInt("rank"))
        assertEquals(94.1, mel.getDouble("score"), 0.001)
        assertEquals(427, mel.getInt("rating"))
        assertFalse(mel.has("matchups"))
        val azu = obj.getJSONObject("azumarill")
        assertEquals(2, azu.getInt("rank"))
        assertEquals(90.1, azu.getDouble("score"), 0.001)
    }

    @Test
    fun buildCacheJsonHasTimestampAndLeagues() {
        val leagues = mapOf(
            "1500" to JSONObject("""{"azumarill":{"rank":39,"score":90.1,"rating":381}}"""),
            "2500" to JSONObject("""{"giratina_altered":{"rank":12,"score":91.9,"rating":439}}"""),
            "10000" to JSONObject("""{"dragonite":{"rank":76,"score":76.8,"rating":183}}""")
        )
        val now = 1797379200000L
        val json = RankingUpdater.buildCacheJson(leagues, now)
        val root = JSONObject(json)
        assertEquals(now, root.getLong("lastUpdated"))
        assertEquals("2026-12-16", RankingUpdater.formatDay(now))
        val out = root.getJSONObject("leagues")
        assertEquals(39, out.getJSONObject("1500").getJSONObject("azumarill").getInt("rank"))
        assertEquals(12, out.getJSONObject("2500").getJSONObject("giratina_altered").getInt("rank"))
        assertEquals(76, out.getJSONObject("10000").getJSONObject("dragonite").getInt("rank"))
    }

    @Test
    fun isDueEvery24Hours() {
        val now = 10_000_000_000L
        assertTrue(RankingUpdater.isDue(null, 0L, now))
        assertFalse(RankingUpdater.isDue(null, now - 1000L, now))
        assertTrue(RankingUpdater.isDue(null, now - RankingUpdater.DAY_MS - 1, now))
        assertFalse(RankingUpdater.isDue(now - 3600_000L, 0L, now))
        assertTrue(RankingUpdater.isDue(now - RankingUpdater.DAY_MS - 1, 0L, now))
        // A recent failed attempt also postpones the next attempt for 24h.
        assertFalse(RankingUpdater.isDue(now - RankingUpdater.DAY_MS - 1, now - 1000L, now))
    }

    @Test
    fun metaTierThresholds() {
        assertEquals("S", MetaRankInfo.tierForScore(90.1))
        assertEquals("A", MetaRankInfo.tierForScore(80.0))
        assertEquals("B", MetaRankInfo.tierForScore(70.0))
        assertEquals("C", MetaRankInfo.tierForScore(60.0))
        assertEquals("D", MetaRankInfo.tierForScore(59.9))
    }
}
