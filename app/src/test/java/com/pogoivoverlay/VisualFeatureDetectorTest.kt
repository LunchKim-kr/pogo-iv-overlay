package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualFeatureDetectorTest {

    private fun image(w: Int, h: Int, color: (x: Int, y: Int) -> Int): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                px[y * w + x] = color(x, y)
            }
        }
        return px
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    // ------------------------------------------------------------ 배경

    @Test
    fun smoothGradientSkyIsNotSpecialBackground() {
        val px = image(240, 480) { _, y ->
            val t = y.toDouble() / 480.0
            argb((40 + 30 * t).toInt(), (90 + 60 * t).toInt(), (200 - 40 * t).toInt())
        }
        val result = VisualFeatureDetector.detectBackground(px, 240, 480)
        assertFalse(result.special)
        assertEquals(0.0, result.confidence, 0.0001)
    }

    @Test
    fun patternedLocationBackgroundIsDetected() {
        val px = image(240, 480) { x, y ->
            val block = ((x / 6) + (y / 6)) % 2
            if (block == 0) argb(230, 190, 90) else argb(40, 60, 130)
        }
        val result = VisualFeatureDetector.detectBackground(px, 240, 480)
        assertTrue(result.special)
        assertTrue(result.confidence >= 0.5)
        assertTrue(result.label.contains("특별배경"))
    }

    @Test
    fun noisyMultiColorBandIsDetected() {
        val px = image(240, 480) { x, y ->
            argb((x * 7 + y * 3) % 256, (x * 13 + y * 5) % 256, (x * 3 + y * 11) % 256)
        }
        assertTrue(VisualFeatureDetector.detectBackground(px, 240, 480).special)
    }

    @Test
    fun plainSolidSkyIsNotSpecial() {
        val px = image(240, 480) { _, _ -> argb(120, 170, 230) }
        assertFalse(VisualFeatureDetector.detectBackground(px, 240, 480).special)
    }

    @Test
    fun newOrTinyBitmapReturnsnoSignal() {
        val px = IntArray(10 * 10)
        val result = VisualFeatureDetector.detectBackground(px, 10, 10)
        assertFalse(result.special)
    }

    // ------------------------------------------------------------ 이로치

    private fun darkSky(): (Int, Int) -> Int = { _, _ -> argb(25, 30, 40) }

    private fun withStars(base: (Int, Int) -> Int, stars: List<Pair<Int, Int>>, size: Int = 3): IntArray {
        val w = 240
        val h = 480
        val px = image(w, h, base)
        for ((cx, cy) in stars) {
            for (dy in 0 until size) {
                for (dx in 0 until size) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x in 0 until w && y in 0 until h) {
                        px[y * w + x] = argb(255, 246, 190)
                    }
                }
            }
        }
        return px
    }

    @Test
    fun scatteredGoldSparklesAreDetected() {
        val px = withStars(
            darkSky(),
            listOf(40 to 80, 150 to 120, 70 to 170, 180 to 200)
        )
        val result = VisualFeatureDetector.detectShiny(px, 240, 480)
        assertTrue(result.detected)
        assertEquals(4, result.sparkleClusters)
        assertTrue(result.confidence >= 0.7)
    }

    @Test
    fun twoSparklesAreNotEnough() {
        val px = withStars(darkSky(), listOf(40 to 80, 150 to 120))
        assertFalse(VisualFeatureDetector.detectShiny(px, 240, 480).detected)
    }

    @Test
    fun pureWhiteUiTextIsNotTreatedAsSparkles() {
        val px = withStars(darkSky(), listOf(40 to 80, 150 to 120, 70 to 170, 180 to 200))
        // 순백(r=g=b)으로 다시 칠한다.
        for (i in px.indices) {
            if (px[i] == argb(255, 246, 190)) px[i] = argb(255, 255, 255)
        }
        assertFalse(VisualFeatureDetector.detectShiny(px, 240, 480).detected)
    }

    @Test
    fun hugeGoldAreaIsRejectedAsCardNotSparkles() {
        val px = image(240, 480) { x, y ->
            if (y in 60..200 && x in 20..220) argb(255, 240, 180) else argb(25, 30, 40)
        }
        assertFalse(VisualFeatureDetector.detectShiny(px, 240, 480).detected)
    }

    // ------------------------------------------------------------ OCR 키워드

    @Test
    fun shinyKeywordIsReadFromOcr() {
        assertTrue(VisualFeatureDetector.shinyKeywordIn("이로치 망나뇽"))
        assertTrue(VisualFeatureDetector.shinyKeywordIn("Shiny Dragonite"))
        assertTrue(VisualFeatureDetector.shinyKeywordIn("✨ 망나뇽"))
        assertFalse(VisualFeatureDetector.shinyKeywordIn("망나뇽 평가하기"))
        assertFalse(VisualFeatureDetector.shinyKeywordIn(null))
    }

    @Test
    fun regionKeywordIsReadFromOcr() {
        assertEquals("알로라", VisualFeatureDetector.regionFormIn("알로라 식스테일"))
        assertEquals("가라르", VisualFeatureDetector.regionFormIn("가라르 나옹"))
        assertEquals("히스이", VisualFeatureDetector.regionFormIn("Hisuian Growlithe"))
        assertEquals("팔데아", VisualFeatureDetector.regionFormIn("팔데아 타우로스"))
        assertNull(VisualFeatureDetector.regionFormIn("식스테일"))
        assertNull(VisualFeatureDetector.regionFormIn(null))
    }
}
