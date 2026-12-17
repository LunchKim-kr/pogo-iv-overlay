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

    private fun fillRect(
        px: IntArray, w: Int, h: Int,
        x0f: Double, x1f: Double, y0f: Double, y1f: Double,
        color: Int
    ) {
        val x0 = (w * x0f).toInt()
        val x1 = (w * x1f).toInt()
        val y0 = (h * y0f).toInt()
        val y1 = (h * y1f).toInt()
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                px[y * w + x] = color
            }
        }
    }

    // ------------------------------------------------------------ 그림자

    /** 실제 그림자 평가 화면(이상해씨·판챰)에서 뽑은 색 계열의 보라 하늘 + 살구 정화 버튼 장면. */
    private fun shadowScene(buttonColor: Int? = argb(240, 150, 130)): IntArray {
        val w = 240
        val h = 480
        val px = image(w, h) { _, y ->
            when {
                y < 144 -> {
                    // 짙은 남보라 하늘: R 6~47, G 6~35, B 56~120 (B > R, B > G + 25)
                    val t = y / 144.0
                    val b = (56 + 70 * t).toInt().coerceAtMost(150)
                    argb((6 + 30 * t).toInt(), (6 + 22 * t).toInt(), b)
                }
                else -> argb(248, 243, 214)
            }
        }
        if (buttonColor != null) {
            fillRect(px, w, h, 0.18, 0.40, 0.58, 0.67, buttonColor)
        }
        return px
    }

    /** 쌔비냥 같은 일반 악 타입 화면: 어두운 갈색·검정 하늘 + 따뜻한 주황 지평선 + 초록 강화 버튼. */
    private fun normalDarkTypeScene(): IntArray {
        val w = 240
        val h = 480
        val px = image(w, h) { _, y ->
            when {
                y < 96 -> argb(10, 8, 16)
                y < 144 -> {
                    val t = (y - 96) / 48.0
                    argb((62 + 40 * t).toInt(), (30 + 18 * t).toInt(), (18 + 8 * t).toInt())
                }
                else -> argb(248, 243, 214)
            }
        }
        fillRect(px, w, h, 0.18, 0.40, 0.58, 0.67, argb(150, 205, 120))
        return px
    }

    @Test
    fun shadowSceneWithPurpleSkyAndSalmonPurifyButtonIsDetected() {
        val result = VisualFeatureDetector.detectShadow(shadowScene(), 240, 480)
        assertTrue(result.detected)
        assertTrue(result.purpleSkyFraction > 0.7)
        assertTrue(result.salmonButtonFraction > 0.5)
        assertEquals(0.0, result.greenButtonFraction, 0.001)
        assertTrue(result.confidence >= 0.9)
        assertTrue(result.label.contains("그림자"))
    }

    @Test
    fun shadowSceneWithRealScreenshotColorsIsDetected() {
        // 실제 판챰 스크린샷 모서리 픽셀(6,6,56)/(37,28,75)과 살구 버튼(227,176,145)을 그대로 쓴다.
        val w = 240
        val h = 480
        val px = image(w, h) { _, y ->
            when {
                y < 144 -> if (y % 2 == 0) argb(6, 6, 56) else argb(37, 28, 75)
                else -> argb(248, 243, 214)
            }
        }
        fillRect(px, w, h, 0.18, 0.40, 0.58, 0.67, argb(227, 176, 145))
        val result = VisualFeatureDetector.detectShadow(px, w, h)
        assertTrue(result.detected)
        assertTrue(result.purpleSkyFraction > 0.9)
        assertTrue(result.salmonButtonFraction > 0.5)
    }

    @Test
    fun normalDarkTypeSkyWithGreenPowerUpButtonIsNotShadow() {
        val result = VisualFeatureDetector.detectShadow(normalDarkTypeScene(), 240, 480)
        assertFalse(result.detected)
        assertTrue(result.purpleSkyFraction < 0.05)
        assertTrue(result.greenButtonFraction > 0.5)
        assertEquals(0.0, result.confidence, 0.0001)
        assertEquals("그림자 신호 없음", result.label)
    }

    @Test
    fun purpleSkyWithGreenPowerUpButtonIsNotShadow() {
        // 보라 하늘이 남아 있어도 초록 '강화' 버튼이 뚜렷하면 그림자가 아니다.
        val px = shadowScene(buttonColor = argb(150, 205, 120))
        val result = VisualFeatureDetector.detectShadow(px, 240, 480)
        assertFalse(result.detected)
        assertTrue(result.greenButtonFraction > 0.5)
    }

    @Test
    fun purpleSkyWithoutAnyButtonIsStillShadow() {
        val result = VisualFeatureDetector.detectShadow(shadowScene(buttonColor = null), 240, 480)
        assertTrue(result.detected)
        assertTrue(result.confidence >= 0.7)
    }

    @Test
    fun purifiedAndOrdinaryScreensAreNotShadow() {
        val px = image(240, 480) { _, y ->
            if (y < 144) argb(120, 170, 230) else argb(248, 243, 214)
        }
        assertFalse(VisualFeatureDetector.detectShadow(px, 240, 480).detected)
    }

    @Test
    fun ocrPurifyKeywordDetectsShadowEvenWithoutPixels() {
        val px = image(240, 480) { _, _ -> argb(248, 243, 214) }
        val result = VisualFeatureDetector.detectShadow(px, 240, 480, ocrShadow = true)
        assertTrue(result.detected)
        assertTrue(result.fromOcr)
        assertEquals(1.0, result.confidence, 0.0001)
    }

    @Test
    fun tinyBitmapReturnsNoSignalUnlessOcrSaysShadow() {
        val px = IntArray(10 * 10)
        assertFalse(VisualFeatureDetector.detectShadow(px, 10, 10).detected)
        assertTrue(VisualFeatureDetector.detectShadow(px, 10, 10, ocrShadow = true).detected)
    }

    @Test
    fun shadowKeywordsAreReadFromOcr() {
        assertTrue(VisualFeatureDetector.purifyKeywordIn("정화"))
        assertTrue(VisualFeatureDetector.purifyKeywordIn("CP 375\n이상해씨\n정화\n강화"))
        assertTrue(VisualFeatureDetector.shadowKeywordIn("정화"))
        assertTrue(VisualFeatureDetector.shadowKeywordIn("그림자 이상해씨"))
        assertTrue(VisualFeatureDetector.shadowKeywordIn("Shadow Bulbasaur"))
        // '정화된' 포켓몬(정화 후 일반 폼)은 그림자가 아니다.
        assertFalse(VisualFeatureDetector.purifyKeywordIn("정화된 이상해씨"))
        assertFalse(VisualFeatureDetector.shadowKeywordIn("정화된 이상해씨"))
        assertFalse(VisualFeatureDetector.shadowKeywordIn("이상해씨 평가하기"))
        assertFalse(VisualFeatureDetector.shadowKeywordIn(null))
    }

    // ------------------------------------------------------------ 이로치·배경: 픽셀 추정 제거

    @Test
    fun realAppraisalScreenTextNeverTriggersShiny() {
        val purrloin = """
            CP486
            쌔비냥
            94 / 94 HP
            7.53kg 몸무게 악 32m
            161,729 별의모래
            공격 방어 HP
            이 쌔비냥(을)를 잡은 날과 장소는 2026-12-17, 대한민국, 경기도, 화성시 작은 편이네.
        """.trimIndent()
        val bulbasaur = """
            CP375
            이상해씨
            68 / 68 HP
            4.24kg 몸무게 풀 / 독 53m
            이 이상해씨(을)를 잡은 날과 장소는 2026-12-17, 대한민국, 경기도, 성남시 우와!
        """.trimIndent()
        assertFalse(VisualFeatureDetector.shinyKeywordIn(purrloin))
        assertFalse(VisualFeatureDetector.shinyKeywordIn(bulbasaur))
        assertFalse(VisualFeatureDetector.shinyKeywordIn("망나뇽 평가하기"))
        assertFalse(VisualFeatureDetector.shinyKeywordIn(null))
    }

    @Test
    fun shinyOnlyWhenOcrExplicitlySaysShiny() {
        assertTrue(VisualFeatureDetector.shinyKeywordIn("이로치 망나뇽"))
        assertTrue(VisualFeatureDetector.shinyKeywordIn("Shiny Dragonite"))
        assertTrue(VisualFeatureDetector.shinyKeywordIn("✨ 망나뇽"))
    }

    @Test
    fun realAppraisalScreenTextNeverTriggersSpecialBackground() {
        val text = "이 쌔비냥(을)를 잡은 날과 장소는 2026-12-17, 대한민국, 경기도, 화성시 작은 편이네."
        assertFalse(VisualFeatureDetector.specialBackgroundKeywordIn(text))
        assertFalse(VisualFeatureDetector.specialBackgroundKeywordIn("특별하지 않은 배경"))
        assertFalse(VisualFeatureDetector.specialBackgroundKeywordIn(null))
        assertTrue(VisualFeatureDetector.specialBackgroundKeywordIn("스페셜 배경"))
        assertTrue(VisualFeatureDetector.specialBackgroundKeywordIn("Special Background"))
    }

    // ------------------------------------------------------------ OCR 키워드

    @Test
    fun regionKeywordIsReadFromOcr() {
        assertEquals("알로라", VisualFeatureDetector.regionFormIn("알로라 식스테일"))
        assertEquals("가라르", VisualFeatureDetector.regionFormIn("가라르 나옹"))
        assertEquals("히스이", VisualFeatureDetector.regionFormIn("Hisuian Growlithe"))
        assertEquals("팔데아", VisualFeatureDetector.regionFormIn("팔데아 타우로스"))
        assertNull(VisualFeatureDetector.regionFormIn("식스테일"))
        assertNull(VisualFeatureDetector.regionFormIn(null))
    }

    // ------------------------------------------------------------ 한국어 타입

    @Test
    fun koreanTypeNamesAreParsedFromOcrLines() {
        assertEquals(listOf("grass", "poison"), VisualFeatureDetector.typesInText("풀 / 독"))
        assertEquals(listOf("ice", "steel"), VisualFeatureDetector.typesInText("얼음 / 강철"))
        assertEquals(listOf("dark"), VisualFeatureDetector.typesInText("악"))
        assertEquals(listOf("fire", "flying"), VisualFeatureDetector.typesInText("불꽃 · 비행"))
        assertEquals(
            listOf("grass", "poison"),
            VisualFeatureDetector.typesInLines(listOf("4.24kg", "몸무게", "풀 / 독", "53m"))
        )
        assertEquals(
            listOf("dragon", "flying"),
            VisualFeatureDetector.typesInText("CP3456\n망나뇽\n드래곤/비행\n공격")
        )
    }

    @Test
    fun ordinaryOcrTextDoesNotLookLikeTypes() {
        assertTrue(VisualFeatureDetector.typesInText("이상해씨").isEmpty())
        assertTrue(VisualFeatureDetector.typesInText("공격 방어 HP").isEmpty())
        assertTrue(VisualFeatureDetector.typesInText("물고기").isEmpty())
        assertTrue(VisualFeatureDetector.typesInText("7.53kg 몸무게 악 32m").isEmpty())
        assertTrue(VisualFeatureDetector.typesInText(null).isEmpty())
    }
}
