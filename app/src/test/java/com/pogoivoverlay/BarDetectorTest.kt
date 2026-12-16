package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarDetectorTest {

    private val w = 540
    private val h = 1170

    private val cardBg = 0xFFF7F7F7.toInt()
    private val darkerBg = 0xFF263445.toInt()
    private val orange = 0xFFF3A530.toInt()
    private val pink = 0xFFE16472.toInt()
    private val grayTrack = 0xFFC8C8C8.toInt()
    private val darkTrack = 0xFF6A6F7E.toInt()

    // ---------------------------------------------- white card (current UI)

    private fun whiteCardScreen(atk: Int, def: Int, sta: Int): IntArray {
        val p = IntArray(w * h) { darkerBg }
        val cardTop = (h * 0.50).toInt()
        val cardBottom = (h * 0.94).toInt()
        val cardLeft = (w * 0.04).toInt()
        val cardRight = (w * 0.86).toInt()
        for (y in cardTop until cardBottom) {
            for (x in cardLeft until cardRight) {
                p[y * w + x] = cardBg
            }
        }
        val left = 110
        val right = 370
        val barH = 12
        val centers = intArrayOf(700, 790, 880)
        val ivs = intArrayOf(atk, def, sta)
        for (i in 0..2) {
            drawWhiteCardBar(p, left, right, centers[i] - barH / 2, barH, ivs[i])
        }
        return p
    }

    private fun drawWhiteCardBar(p: IntArray, left: Int, right: Int, top: Int, height: Int, iv: Int) {
        val barW = right - left
        for (y in top until top + height) {
            for (x in left..right) {
                p[y * w + x] = grayTrack
            }
        }
        if (iv >= 15) {
            for (y in top until top + height) {
                for (x in left..right) p[y * w + x] = pink
            }
        } else if (iv > 0) {
            val fillRight = left + Math.round(barW * iv / 15f)
            for (y in top until top + height) {
                for (x in left..fillRight) p[y * w + x] = orange
            }
        }
        // 3px white chunk dividers at 1/3 and 2/3 of the bar
        for (frac in floatArrayOf(1f / 3f, 2f / 3f)) {
            val dx = left + Math.round(barW * frac)
            for (y in top until top + height) {
                for (x in dx..dx + 2) p[y * w + x] = cardBg
            }
        }
    }

    @Test
    fun whiteCard_detectsTypicalSpread() {
        val r = BarDetector.detect(whiteCardScreen(15, 8, 3), w, h)
        assertTrue(r.detected)
        assertEquals("whitecard", r.method)
        assertEquals(15, r.atk)
        assertEquals(8, r.def)
        assertEquals(3, r.sta)
    }

    @Test
    fun whiteCard_zeroAttackStillDetectedViaGrayTrack() {
        val r = BarDetector.detect(whiteCardScreen(0, 15, 14), w, h)
        assertTrue(r.detected)
        assertEquals(0, r.atk)
        assertEquals(15, r.def)
        assertEquals(14, r.sta)
    }

    @Test
    fun whiteCard_allBoundaryValues() {
        for (spread in listOf(Triple(1, 5, 10), Triple(5, 10, 15), Triple(14, 15, 0), Triple(7, 7, 7))) {
            val r = BarDetector.detect(whiteCardScreen(spread.first, spread.second, spread.third), w, h)
            assertTrue("spread $spread not detected", r.detected)
            assertEquals("atk for $spread", spread.first, r.atk)
            assertEquals("def for $spread", spread.second, r.def)
            assertEquals("sta for $spread", spread.third, r.sta)
        }
    }

    @Test
    fun darkBackgroundWithoutCard_isNotDetected() {
        val p = IntArray(w * h) { darkerBg }
        val r = BarDetector.detect(p, w, h)
        assertFalse(r.detected)
        assertEquals(0, r.barsFound)
    }

    // ---------------------------------------------- dark card fallback UI

    private fun darkCardScreen(atk: Int, def: Int, sta: Int): IntArray {
        val p = IntArray(w * h) { darkerBg }
        val left = 110
        val right = 380
        val barH = 12
        val centers = intArrayOf(700, 790, 880)
        val ivs = intArrayOf(atk, def, sta)
        for (i in 0..2) {
            val top = centers[i] - barH / 2
            val barW = right - left
            for (y in top until top + barH) {
                for (x in left..right) p[y * w + x] = darkTrack
            }
            if (ivs[i] >= 15) {
                for (y in top until top + barH) {
                    for (x in left..right) p[y * w + x] = pink
                }
            } else if (ivs[i] > 0) {
                val fillRight = left + Math.round(barW * ivs[i] / 15f)
                for (y in top until top + barH) {
                    for (x in left..fillRight) p[y * w + x] = orange
                }
            }
        }
        return p
    }

    @Test
    fun darkCardFallback_usesTrackWidth() {
        val r = BarDetector.detect(darkCardScreen(10, 15, 6), w, h)
        assertTrue(r.detected)
        assertEquals("darkcard", r.method)
        assertEquals(10, r.atk)
        assertEquals(15, r.def)
        assertEquals(6, r.sta)
    }
}
