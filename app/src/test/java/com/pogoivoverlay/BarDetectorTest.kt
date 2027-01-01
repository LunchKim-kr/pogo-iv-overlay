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

    // ---------------------------------------------- confidence / white balance

    private fun cells(pattern: String): BooleanArray = BooleanArray(15) { pattern[it] == '1' }
    private val noPink = BooleanArray(15)

    @Test
    fun everySpreadIsReadConfidently() {
        for (iv in 1..15) {
            val r = BarDetector.detect(whiteCardScreen(iv, 15, 16 - iv), w, h)
            assertTrue("iv $iv", r.confident)
            assertEquals(listOf(iv, 15, 16 - iv), listOf(r.atk, r.def, r.sta))
        }
    }

    @Test
    fun dimmedOrWarmTintedScreenIsStillReadExactly() {
        // 블루라이트 필터·저조도: 카드 흰색이 242 아래로 내려가면 예전에는 막대를 찾지 못했다.
        for ((fr, fg, fb) in listOf(Triple(0.90, 0.90, 0.90), Triple(0.80, 0.80, 0.80), Triple(1.0, 0.90, 0.72))) {
            val p = whiteCardScreen(15, 8, 3)
            for (i in p.indices) {
                val c = p[i]
                val r = (((c shr 16) and 0xFF) * fr).toInt()
                val g = (((c shr 8) and 0xFF) * fg).toInt()
                val b = ((c and 0xFF) * fb).toInt()
                p[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            val res = BarDetector.detect(p, w, h)
            assertTrue("$fr/$fg/$fb not confident", res.confident)
            assertEquals("$fr/$fg/$fb", listOf(15, 8, 3), listOf(res.atk, res.def, res.sta))
        }
    }

    @Test
    fun allEmptyBarsAreLocatedButNotTrusted() {
        val r = BarDetector.detect(whiteCardScreen(0, 0, 0), w, h)
        assertTrue(r.detected)
        assertFalse(r.confident)
    }

    @Test
    fun cellFitIgnoresSingleNoiseButFlagsContradictions() {
        assertEquals(BarDetector.CellFit(8, true), BarDetector.fitCells(cells("111111110000000"), noPink))
        // 먼 칸의 잡음 하나가 값을 13으로 끌어올리지 않는다.
        assertEquals(BarDetector.CellFit(5, true), BarDetector.fitCells(cells("111110000000100"), noPink))
        // 경계 바로 옆이 어긋나면 어느 쪽인지 알 수 없다.
        assertFalse(BarDetector.fitCells(cells("111101000000000"), noPink).confident)
        assertFalse(BarDetector.fitCells(cells("110110110000000"), noPink).confident)
        // 15칸이 모두 찼는데 분홍이 아니면 14로 낮추지 않고 확인을 요청한다.
        val full = cells("111111111111111")
        assertEquals(BarDetector.CellFit(15, false), BarDetector.fitCells(full, noPink))
        assertEquals(BarDetector.CellFit(15, true), BarDetector.fitCells(full, full))
        // 분홍색이 많은데 짧은 막대는 모순이다.
        val short = cells("111111111100000")
        assertFalse(BarDetector.fitCells(short, short).confident)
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
