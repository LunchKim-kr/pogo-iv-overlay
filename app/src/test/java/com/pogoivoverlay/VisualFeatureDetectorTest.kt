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
    fun purpleSkyWithoutAnyButtonIsUncertainInsteadOfShadow() {
        // 보라 하늘만으로는 밤하늘·맥스 배경과 구분할 수 없으므로 사용자에게 묻는다.
        val result = VisualFeatureDetector.detectShadow(shadowScene(buttonColor = null), 240, 480)
        assertFalse(result.detected)
        assertTrue(result.uncertain)
        val resolved = resolve(result)
        assertFalse(resolved.isShadow)
        assertTrue(resolved.uncertain)
        // '정화된' 문구가 있으면 그림자일 수 없으므로 묻지 않는다.
        assertFalse(resolve(result, purified = true).uncertain)
    }

    @Test
    fun brightVioletFlamesBesideSpriteConfirmShadowWithoutButton() {
        val px = shadowScene(buttonColor = null)
        fillRect(px, 240, 480, 0.12, 0.34, 0.19, 0.35, argb(110, 50, 175))
        fillRect(px, 240, 480, 0.66, 0.88, 0.19, 0.35, argb(110, 50, 175))
        val result = VisualFeatureDetector.detectShadow(px, 240, 480)
        assertTrue(result.detected)
        assertFalse(result.uncertain)
    }

    @Test
    fun salmonColorWithoutPurpleSkyIsNotShadow() {
        val px = image(240, 480) { _, y ->
            if (y < 144) argb(120, 170, 230) else argb(248, 243, 214)
        }
        fillRect(px, 240, 480, 0.18, 0.40, 0.58, 0.67, argb(240, 150, 130))
        val result = VisualFeatureDetector.detectShadow(px, 240, 480)
        assertTrue(result.salmonButtonFraction > 0.5)
        val resolved = resolve(result)
        assertFalse(resolved.isShadow)
        assertFalse(resolved.uncertain)
    }

    @Test
    fun conflictingShadowAndMaxOcrNeedsScreenEvidence() {
        val plain = image(240, 480) { _, _ -> argb(248, 243, 214) }
        val noEvidence = VisualFeatureDetector.detectShadow(plain, 240, 480, ocrShadow = true)
        val undecided = resolve(noEvidence, shadowOcr = true, dynamaxOcr = true)
        assertFalse(undecided.isShadow)
        assertFalse(undecided.isDynamax)
        assertTrue(undecided.uncertain)
        // 보라 하늘과 정화 버튼이 함께 보이면 그림자 쪽을 따른다.
        val shadow = VisualFeatureDetector.detectShadow(shadowScene(), 240, 480, ocrShadow = true)
        assertTrue(resolve(shadow, shadowOcr = true, dynamaxOcr = true).isShadow)
    }

    private fun resolve(
        shadow: VisualFeatureDetector.ShadowResult,
        shadowOcr: Boolean = false,
        purified: Boolean = false,
        dynamaxOcr: Boolean = false
    ) = VisualFeatureDetector.resolveShadowAndMax(
        shadowVisual = shadow,
        maxVisual = VisualFeatureDetector.MaxFormResult(false, false, false, 0.0),
        shadowFromOcr = shadowOcr,
        purifiedFromOcr = purified,
        dynamaxFromOcr = dynamaxOcr,
        gigantamaxFromOcr = false
    )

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

    // ------------------------------------------------------------ 이로치: 대표색 비교 (v2.2.2)

    /** 이로치 색 차이가 큰 종(갸라도스: 파랑 → 빨강). */
    private fun distinctShinyMeta(): PokemonMeta = PokemonMeta(
        speciesId = "gyarados",
        dex = 130,
        ko = "갸라도스",
        baseKo = "갸라도스",
        en = "Gyarados",
        types = listOf("water", "flying"),
        baseAtk = 237,
        baseDef = 186,
        baseSta = 216,
        normalRgb = 0x1E80A5,
        shinyRgb = 0xBD193A,
        shinyDistinct = true
    )

    /** 이로치가 거의 같은 종(이상해씨처럼 데이터에서 제외된 종). */
    private fun indistinctShinyMeta(): PokemonMeta = PokemonMeta(
        speciesId = "bulbasaur",
        dex = 1,
        ko = "이상해씨",
        baseKo = "이상해씨",
        en = "Bulbasaur",
        types = listOf("grass", "poison"),
        baseAtk = 118,
        baseDef = 111,
        baseSta = 128,
        normalRgb = null,
        shinyRgb = null,
        shinyDistinct = false
    )

    private val NORMAL_BLUE = argb(30, 128, 165)
    private val SHINY_RED = argb(189, 25, 58)

    /**
     * 실제 평가 화면 구도(위쪽 하늘 그라데이션 + 세로 26%부터 흰 카드, 가운데 스프라이트)를
     * 합성한 화면. 스프라이트는 [normalColor]와 [shinyColor]를 [shinyShare] 비율로 나눠 그린다.
     */
    private fun appraisalScene(
        normalColor: Int?,
        shinyColor: Int?,
        shinyShare: Double = 0.0
    ): IntArray {
        val w = 240
        val h = 480
        val px = image(w, h) { _, y ->
            when {
                y < (h * 0.26).toInt() -> {
                    // 짙은 남색 → 보라 하늘 그라데이션.
                    val t = y / (h * 0.26)
                    argb((20 + 40 * t).toInt(), (20 + 20 * t).toInt(), (70 + 70 * t).toInt())
                }
                else -> argb(250, 248, 238)
            }
        }
        if (normalColor != null || shinyColor != null) {
            // 세로 17~33% 구간 안에만 그린다(CP 호 안쪽 본문).
            val x0 = (w * 0.40).toInt()
            val x1 = (w * 0.60).toInt()
            val y0 = (h * 0.18).toInt()
            val y1 = (h * 0.32).toInt()
            val split = (x1 - (x1 - x0) * shinyShare).toInt()
            for (y in y0 until y1) {
                for (x in x0 until x1) {
                    val isShinyPart = x >= split
                    px[y * w + x] = when {
                        isShinyPart -> shinyColor ?: argb(250, 248, 238)
                        else -> normalColor ?: argb(250, 248, 238)
                    }
                }
            }
        }
        return px
    }

    @Test
    fun shinySpriteColorIsDetectedForDistinctSpecies() {
        val px = appraisalScene(normalColor = null, shinyColor = SHINY_RED, shinyShare = 1.0)
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), false)
        assertTrue(res.detected)
        assertTrue(res.shinyCloserFraction >= 0.9)
        assertEquals(0.0, res.normalCloserFraction, 0.001)
    }

    @Test
    fun normalSpriteColorIsRejected() {
        val px = appraisalScene(normalColor = NORMAL_BLUE, shinyColor = null)
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), false)
        assertFalse(res.detected)
        assertTrue(res.normalCloserFraction >= 0.9)
        assertEquals(0.0, res.shinyCloserFraction, 0.001)
    }

    @Test
    fun shadowScreenIsAlwaysRejected() {
        // 보라 오라가 스프라이트를 물들이는 그림자 화면에서는 색 추정을 쓰지 않는다.
        val px = appraisalScene(normalColor = null, shinyColor = SHINY_RED, shinyShare = 1.0)
        assertFalse(VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), true).detected)
    }

    @Test
    fun indistinctSpeciesIsNeverDetectedByColor() {
        val px = appraisalScene(normalColor = null, shinyColor = SHINY_RED, shinyShare = 1.0)
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, indistinctShinyMeta(), false)
        assertFalse(res.detected)
        assertEquals(VisualFeatureDetector.ShinyColorResult.NONE, res)
    }

    @Test
    fun missingMetaIsRejected() {
        val px = appraisalScene(normalColor = null, shinyColor = SHINY_RED, shinyShare = 1.0)
        assertFalse(VisualFeatureDetector.detectShinyByColor(px, 240, 480, null, false).detected)
    }

    @Test
    fun tooFewForegroundPixelsIsRejected() {
        // 포켓몬이 없는 화면(하늘+흰 카드)은 배경·카드색만 있어 판정하지 않는다.
        val px = appraisalScene(normalColor = null, shinyColor = null)
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), false)
        assertFalse(res.detected)
        assertTrue(res.foregroundPixels < 220)
    }

    @Test
    fun smallShinyPatchIsRejected() {
        // 이로치 색이 스프라이트 일부(20%)만 차지하면 단정하지 않는다.
        val px = appraisalScene(normalColor = NORMAL_BLUE, shinyColor = SHINY_RED, shinyShare = 0.2)
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), false)
        assertFalse(res.detected)
        assertTrue(res.foregroundPixels >= 220)
        assertTrue(res.normalCloserFraction > 0.5)
    }

    @Test
    fun mostlyNormalSpriteIsRejected() {
        // 60%가 일반색이고 40%만 이로치색이면 이로치로 보지 않는다.
        val px = appraisalScene(normalColor = NORMAL_BLUE, shinyColor = SHINY_RED, shinyShare = 0.4)
        assertFalse(VisualFeatureDetector.detectShinyByColor(px, 240, 480, distinctShinyMeta(), false).detected)
    }

    @Test
    fun unrelatedColorIsNotMistakenForShinyEvenWhenShinyRefIsNeutral() {
        // 이로치 기준색이 회색인 종(리자몽)에 전혀 다른 초록 포켓몬이 잡혀도,
        // "일반색(주황)보다는 회색에 가깝다"는 이유만으로 이로치라고 하지 않는다.
        val green = argb(96, 190, 120)
        val px = appraisalScene(normalColor = green, shinyColor = null)
        val charizard = PokemonMeta(
            speciesId = "charizard",
            dex = 6,
            ko = "리자몽",
            baseKo = "리자몽",
            en = "Charizard",
            baseAtk = 223,
            baseDef = 173,
            baseSta = 186,
            normalRgb = 0xEF9E3C,
            shinyRgb = 0xA09A93,
            shinyDistinct = true
        )
        val res = VisualFeatureDetector.detectShinyByColor(px, 240, 480, charizard, false)
        assertFalse(res.detected)
        assertTrue(res.shinyNearFraction < 0.40)
    }

    @Test
    fun tooSmallBitmapIsRejected() {
        val px = IntArray(20 * 20) { SHINY_RED }
        assertFalse(VisualFeatureDetector.detectShinyByColor(px, 20, 20, distinctShinyMeta(), false).detected)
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

    // ------------------------------------------------------------ 반짝반짝 / 20년 이전 포획

    @Test
    fun luckyKeywordAndGoldSkyAreDetectedWithoutTriggeringShiny() {
        assertTrue(VisualFeatureDetector.luckyKeywordIn("반짝반짝 포켓몬"))
        assertTrue(VisualFeatureDetector.luckyKeywordIn("Lucky Pokémon"))
        assertFalse(VisualFeatureDetector.shinyKeywordIn("반짝반짝 포켓몬"))
        assertFalse(VisualFeatureDetector.luckyKeywordIn("일반 망나뇽"))

        val w = 240
        val h = 480
        val goldSky = image(w, h) { _, y ->
            if (y < (h * 0.25).toInt()) argb(245, 200, 65) else argb(250, 248, 238)
        }
        val res = VisualFeatureDetector.detectLucky(goldSky, w, h, ocrLucky = false, isShadow = false)
        assertTrue(res.detected)
        assertFalse(res.fromOcr)
        assertFalse(VisualFeatureDetector.detectLucky(goldSky, w, h, ocrLucky = false, isShadow = true).detected)
    }

    @Test
    fun catchYearParserHandlesDatesAndOldYearBadge() {
        assertEquals(2019, VisualFeatureDetector.parseCatchYear("잡은 날: 2019-07-14"))
        assertEquals(2018, VisualFeatureDetector.parseCatchYear("2018.08.11 대한민국"))
        assertEquals(2020, VisualFeatureDetector.parseCatchYear("Jul 14, 2020"))
        assertEquals(2017, VisualFeatureDetector.parseCatchYear("CP 2019\n2017", listOf("CP 2019", "2017")))
        assertEquals(2026, VisualFeatureDetector.parseCatchYear("2026-12-17, 화성시"))
        assertNull(VisualFeatureDetector.parseCatchYear("CP 2018\n망나뇽", listOf("CP 2018", "망나뇽")))
    }

    // ------------------------------------------------------------ v3.3.0 그림자·다이맥스 상호배타 / 의상 / 메가 / CP

    @Test
    fun shadowAndMaxFormAreMutuallyExclusiveAndSeparatedByColor() {
        val w = 240
        val h = 480
        // 짙은 남보라 하늘 + 살구 정화 버튼 → 그림자만 true, 다이맥스 false
        val shadowPx = shadowScene()
        val sRes = VisualFeatureDetector.detectShadow(shadowPx, w, h)
        val mOnShadow = VisualFeatureDetector.detectMaxForm(
            shadowPx, w, h, ocrDynamax = false, ocrGigantamax = false,
            isShadowHint = sRes.salmonButtonFraction >= 0.08
        )
        val resolvedShadow = VisualFeatureDetector.resolveShadowAndMax(
            shadowVisual = sRes, maxVisual = mOnShadow,
            shadowFromOcr = false, purifiedFromOcr = false,
            dynamaxFromOcr = false, gigantamaxFromOcr = false
        )
        assertTrue(resolvedShadow.isShadow)
        assertFalse(resolvedShadow.isDynamax)
        assertFalse(resolvedShadow.isGigantamax)

        // 핫핑크·마젠타 상단 배경 + 초록 강화 버튼 → 다이맥스만 true, 그림자 false
        val maxPx = image(w, h) { _, y ->
            if (y < (h * 0.20).toInt()) argb(220, 45, 165) else argb(248, 243, 214)
        }
        fillRect(maxPx, w, h, 0.18, 0.40, 0.58, 0.67, argb(150, 205, 120))
        val sOnMax = VisualFeatureDetector.detectShadow(maxPx, w, h)
        val mRes = VisualFeatureDetector.detectMaxForm(maxPx, w, h, ocrDynamax = false, ocrGigantamax = false)
        assertFalse(sOnMax.detected)
        assertTrue(mRes.isDynamax)
        val resolvedMax = VisualFeatureDetector.resolveShadowAndMax(
            shadowVisual = sOnMax, maxVisual = mRes,
            shadowFromOcr = false, purifiedFromOcr = false,
            dynamaxFromOcr = false, gigantamaxFromOcr = false
        )
        assertFalse(resolvedMax.isShadow)
        assertTrue(resolvedMax.isDynamax)
        assertFalse(resolvedMax.isGigantamax)

        // OCR 충돌/단독 우선: 거다이맥스 OCR은 그림자 시각 신호가 있어도 거다이맥스로 확정
        val resolvedOcrMax = VisualFeatureDetector.resolveShadowAndMax(
            shadowVisual = sRes, maxVisual = mOnShadow,
            shadowFromOcr = false, purifiedFromOcr = false,
            dynamaxFromOcr = false, gigantamaxFromOcr = true
        )
        assertFalse(resolvedOcrMax.isShadow)
        assertTrue(resolvedOcrMax.isDynamax)
        assertTrue(resolvedOcrMax.isGigantamax)
    }

    @Test
    fun costumeAndMegaEvolvedKeywordsAvoidFalsePositives() {
        assertTrue(VisualFeatureDetector.costumeKeywordIn("이벤트 의상 피카츄"))
        assertTrue(VisualFeatureDetector.costumeKeywordIn("파티 모자 파이리"))
        assertTrue(VisualFeatureDetector.costumeKeywordIn("Party Hat Charmander"))
        assertTrue(VisualFeatureDetector.costumeKeywordIn("선글라스 꼬부기"))
        assertFalse(VisualFeatureDetector.costumeKeywordIn("일반 파이리 평가하기"))

        assertTrue(VisualFeatureDetector.megaEvolvedKeywordIn("메가 레벨: 하이 레벨"))
        assertTrue(VisualFeatureDetector.megaEvolvedKeywordIn("Mega Level 2"))
        assertTrue(VisualFeatureDetector.megaEvolvedKeywordIn("원시 레벨"))
        // 일반 미진화 개체에도 표시되는 '메가 에너지' 단독으로는 false여야 함
        assertFalse(VisualFeatureDetector.megaEvolvedKeywordIn("리자몽의 메가 에너지 120"))
        assertFalse(VisualFeatureDetector.megaEvolvedKeywordIn("Charizard Mega Energy 200"))
    }

    @Test
    fun splitScreenCpParserHandlesOcrConfusionsAndIgnoresNoise() {
        assertEquals(1500, VisualFeatureDetector.parseCpFromOcr("GP 1500", listOf("GP 1500" to 40), 1000))
        assertEquals(1498, VisualFeatureDetector.parseCpFromOcr("OP1,498", listOf("OP1,498" to 50), 1000))
        assertEquals(820, VisualFeatureDetector.parseCpFromOcr("C P 820", listOf("C P 820" to 50), 1000))
        // 상단 단독 숫자 폴백(시계/날짜/HP 제외)
        assertEquals(
            1234,
            VisualFeatureDetector.parseCpFromOcr(
                "14:25\n94 / 94 HP\n1234",
                listOf("14:25" to 20, "94 / 94 HP" to 110, "1234" to 85),
                1000
            )
        )
        assertNull(
            VisualFeatureDetector.parseCpFromOcr(
                "14:25\n2019-07-14\n94 / 94 HP",
                listOf("14:25" to 20, "2019-07-14" to 80, "94 / 94 HP" to 120),
                1000
            )
        )
    }
}
