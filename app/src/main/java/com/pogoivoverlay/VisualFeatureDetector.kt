package com.pogoivoverlay

import kotlin.math.max

/**
 * 화면 픽셀과 OCR 문구로 판단하는 시각 특징 감지기(순수 Kotlin, JVM 단위 테스트 가능).
 *
 * v2.2.1부터 이로치(✨)·특별배경(🖼️)은 **픽셀 추정을 하지 않는다.**
 * 실제 평가 화면에는 이로치 반짝임 아이콘·배경 배지가 그려지지 않아, 상단 하늘의 밝은 점이나
 * 패턴을 세던 예전 추정이 일반(악 타입 등)·그림자 화면에서 오인식만 만들었다.
 * 그래서 이로치/특별배경은 OCR에 명시적 문구가 있을 때만 true이고(기본 false),
 * 결과 카드의 1탭 토글 칩(✨ 이로치 · 🖼️ 배경)으로 사용자가 직접 켤 수 있다.
 *
 * v2.2.2는 예외적으로 **대표색 차이가 큰 종에만** 색상 이로치 추정을 되살렸다.
 * pokemon_db.json의 `nRgb`/`sRgb`(PokéAPI 일반·이로치 스프라이트 대표색)가 서로
 * 뚜렷하게 다르고 `shinyDistinct = true`인 종만 대상이고(1,754종 중 504종),
 * 그림자 화면은 보라 오라가 스프라이트를 물들이므로 항상 제외하며,
 * 하늘 배경색·흰 카드·검은 외곽선을 뺀 스프라이트 픽셀이 이로치 기준색에
 * **뚜렷하게 더 가까울 때만** true다. 조금이라도 애매하면 false로 남겨 오인식을 막는다
 * (Gengar·Zapdos·Pikachu·Bulbasaur 처럼 이로치가 거의 같은 종은 데이터에서 아예 제외).
 *
 * 그림자(그림자 포켓몬)는 실제 평가 화면의 두 특징을 함께 본다.
 *  a) 화면 위쪽(세로 6%~22%) 좌우 모서리의 하늘이 짙은 보라/남색
 *     (B > R, B > G + 25, R < 80, G < 50, B 55~150) — 그림자 보라 불꽃이 하늘을 물들인다.
 *  b) 가운데 왼쪽 동작 버튼 자리(세로 58%~67%, 가로 18%~40%)에 분홍/살구빛 '정화' 버튼.
 *     일반 포켓몬은 연두색 '강화' 버튼이므로, 초록 버튼이 보이면 그림자가 아니다.
 * OCR에 '정화' 버튼 글자나 '그림자'/'Shadow'가 보이면 그쪽을 우선한다.
 * (쌔비냥 같은 일반 악 타입 화면은 어두운 갈색·검정 하늘 + 따뜻한 주황 지평선 + 초록 강화 버튼이다.)
 */
object VisualFeatureDetector {

    data class ShadowResult(
        val detected: Boolean,
        val confidence: Double,
        /** 상단 좌우 모서리에서 짙은 보라 하늘 픽셀 비율. */
        val purpleSkyFraction: Double,
        /** 동작 버튼 자리에서 분홍/살구빛 '정화' 버튼 픽셀 비율. */
        val salmonButtonFraction: Double,
        /** 동작 버튼 자리에서 연두색 '강화' 버튼 픽셀 비율. */
        val greenButtonFraction: Double,
        /** OCR 문구('정화'/'그림자'/'Shadow')로 판정했는지. */
        val fromOcr: Boolean = false,
        /** 보라 하늘만 보이고 버튼·불꽃 근거가 없어 그림자인지 정할 수 없는 화면인지. */
        val uncertain: Boolean = false,
        /** 포켓몬 양옆에서 하늘보다 밝은 보라 불꽃 픽셀 비율. */
        val flameFraction: Double = 0.0
    ) {
        val label: String
            get() = if (detected) "👤 그림자 추정 (보라 하늘·정화 버튼)" else "그림자 신호 없음"
    }

    // ------------------------------------------------------------ shadow

    /** 짙은 보라/남색 그림자 하늘 픽셀. */
    private fun isPurpleShadowSky(r: Int, g: Int, b: Int): Boolean =
        b > r && b > g + 25 && r < 80 && g < 50 && b in 55..150

    /** 분홍/살구빛 '정화' 버튼 픽셀. */
    private fun isSalmonButton(r: Int, g: Int, b: Int): Boolean =
        r >= 170 && r - g >= 30 && g - b >= 15 && b >= 70 && r - b >= 45

    /** 연두색 '강화' 버튼 픽셀. */
    private fun isGreenButton(r: Int, g: Int, b: Int): Boolean =
        g >= 150 && g - r >= 15 && g - b >= 40

    /**
     * 그림자 여부 판정. [ocrShadow]가 true(OCR에 '정화'/'그림자'/'Shadow')면 픽셀과 무관하게
     * 그림자로 본다. 아니면 보라 하늘에 더해 분홍 정화 버튼이나 밝은 보라 불꽃이 있어야 그림자다.
     * 보라 하늘만 있으면 밤하늘·맥스 배경과 구분되지 않으므로 [ShadowResult.uncertain]으로 돌려준다.
     */
    fun detectShadow(
        pixels: IntArray,
        width: Int,
        height: Int,
        ocrShadow: Boolean = false
    ): ShadowResult {
        if (width < 24 || height < 24 || pixels.size < width * height) {
            return ShadowResult(ocrShadow, if (ocrShadow) 1.0 else 0.0, 0.0, 0.0, 0.0, ocrShadow)
        }

        // a) 상단 좌우 모서리 하늘. 오른쪽 위는 즐겨찾기 별(흰 원)이 걸치므로 세로 12%부터 본다.
        var purpleCount = 0
        var skySamples = 0
        fun scanSky(x0f: Double, x1f: Double, y0f: Double, y1f: Double, nx: Int, ny: Int) {
            val x0 = (width * x0f).toInt().coerceIn(0, width - 1)
            val x1 = ceilInt(width * x1f).coerceIn(x0 + 1, width)
            val y0 = (height * y0f).toInt().coerceIn(0, height - 1)
            val y1 = ceilInt(height * y1f).coerceIn(y0 + 1, height)
            for (j in 0 until ny) {
                val y = y0 + ((y1 - y0) * (j * 2 + 1)) / (ny * 2)
                for (i in 0 until nx) {
                    val x = x0 + ((x1 - x0) * (i * 2 + 1)) / (nx * 2)
                    val p = pixels[y * width + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    skySamples++
                    if (isPurpleShadowSky(r, g, b)) purpleCount++
                }
            }
        }
        scanSky(0.0, 0.22, 0.06, 0.22, 36, 24)
        scanSky(0.78, 1.0, 0.12, 0.22, 36, 24)
        val purpleFraction = if (skySamples > 0) purpleCount.toDouble() / skySamples else 0.0

        // b) 가운데 왼쪽 동작 버튼 자리(강화/정화).
        var salmonCount = 0
        var greenCount = 0
        var buttonSamples = 0
        val bx0 = (width * 0.18).toInt().coerceIn(0, width - 1)
        val bx1 = ceilInt(width * 0.40).coerceIn(bx0 + 1, width)
        val by0 = (height * 0.58).toInt().coerceIn(0, height - 1)
        val by1 = ceilInt(height * 0.67).coerceIn(by0 + 1, height)
        for (j in 0 until 16) {
            val y = by0 + ((by1 - by0) * (j * 2 + 1)) / 32
            for (i in 0 until 40) {
                val x = bx0 + ((bx1 - bx0) * (i * 2 + 1)) / 80
                val p = pixels[y * width + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                buttonSamples++
                if (isSalmonButton(r, g, b)) salmonCount++
                if (isGreenButton(r, g, b)) greenCount++
            }
        }
        val salmonFraction = if (buttonSamples > 0) salmonCount.toDouble() / buttonSamples else 0.0
        val greenFraction = if (buttonSamples > 0) greenCount.toDouble() / buttonSamples else 0.0

        val purpleSky = purpleFraction >= 0.40
        val salmonButton = salmonFraction >= 0.08
        val greenButton = greenFraction >= 0.08
        // 버튼 영역이 평가 카드에 가려졌을 때는 중상단 포켓몬 양옆의 보라 불꽃을 보조로 확인한다.
        // 하늘과 같은 색은 하늘이 이어진 것일 뿐이므로 하늘보다 밝은 보라만 근거로 센다.
        var flameFraction = 0.0
        if (purpleSky && !salmonButton && !greenButton) {
            var auraHits = 0
            var auraSamples = 0
            fun scanAura(x0f: Double, x1f: Double) {
                val ax0 = (width * x0f).toInt().coerceIn(0, width - 1)
                val ax1 = ceilInt(width * x1f).coerceIn(ax0 + 1, width)
                val ay0 = (height * 0.20).toInt().coerceIn(0, height - 1)
                val ay1 = ceilInt(height * 0.34).coerceIn(ay0 + 1, height)
                for (j in 0 until 12) {
                    val y = ay0 + ((ay1 - ay0) * (j * 2 + 1)) / 24
                    for (i in 0 until 12) {
                        val x = ax0 + ((ax1 - ax0) * (i * 2 + 1)) / 24
                        val p = pixels[y * width + x]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        auraSamples++
                        if (!isPurpleShadowSky(r, g, b) && b > r + 10 && b > g + 35 && r in 50..160 && g < 85 && b >= 110) {
                            auraHits++
                        }
                    }
                }
            }
            scanAura(0.15, 0.32)
            scanAura(0.68, 0.85)
            flameFraction = if (auraSamples > 0) auraHits.toDouble() / auraSamples else 0.0
        }
        // 초록 '강화' 버튼이 뚜렷하면 보라 하늘이 있어도 그림자가 아니다.
        val visualShadow = purpleSky && (salmonButton || (!greenButton && flameFraction >= 0.30))
        val detected = ocrShadow || visualShadow
        val confidence = when {
            ocrShadow -> 1.0
            visualShadow && salmonButton -> 0.95
            visualShadow -> 0.85
            else -> 0.0
        }
        return ShadowResult(
            detected = detected,
            confidence = confidence,
            purpleSkyFraction = purpleFraction,
            salmonButtonFraction = salmonFraction,
            greenButtonFraction = greenFraction,
            fromOcr = ocrShadow,
            uncertain = purpleSky && !detected && !greenButton,
            flameFraction = flameFraction
        )
    }

    private fun ceilInt(v: Double): Int = kotlin.math.ceil(v).toInt()

    // ------------------------------------------------------------ shiny (대표색)

    /**
     * 색으로 이로치를 추정한 결과. [detected]가 true일 때만 이로치로 본다.
     */
    data class ShinyColorResult(
        val detected: Boolean,
        /** 스프라이트 영역에서 배경·흰 카드·검은 외곽선을 뺀 픽셀 수. */
        val foregroundPixels: Int,
        /** 이로치 기준색에 뚜렷하게 가까운 픽셀 비율. */
        val shinyCloserFraction: Double,
        /** 이로치 기준색에 **절대적으로도** 가까운(가중 거리 85 이하) 픽셀 비율. */
        val shinyNearFraction: Double,
        /** 일반 기준색에 뚜렷하게 가까운 픽셀 비율. */
        val normalCloserFraction: Double,
        /** 두 기준색 사이의 RGB 거리. 데이터가 이상하면 감지를 포기하는 데 쓴다. */
        val referenceDistance: Double
    ) {
        companion object {
            val NONE = ShinyColorResult(false, 0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    /** 한 픽셀이 다른 기준색보다 이만큼(가중 거리) 더 가까워야 "뚜렷하다"고 본다. */
    private const val SHINY_MARGIN = 46.0

    /** 스프라이트 영역에서 이 정도 픽셀이 모여야 판정한다(너무 적으면 화면이 아닐 수 있다). */
    private const val MIN_SHINY_FOREGROUND = 220

    /** 이로치 기준색 우세 비율 하한·일반 기준색 우세 비율 상한·기준색 최소 거리. */
    private const val MIN_SHINY_FRACTION = 0.45
    private const val MAX_NORMAL_FRACTION = 0.18
    private const val MIN_REFERENCE_DISTANCE = 50.0

    /**
     * 이로치 기준색에 "절대적으로" 닮은 픽셀의 한계(색도 거리/밝기 무관 RGB 거리)와 비율 하한.
     * 상대 비교만 하면, 기준색이 회색·검정처럼 무채색인 종에서 전혀 다른 색(예: 초록 포켓몬)이
     * "일반색보다 이로치색에 가깝다"는 이유로 잘못 잡힌다. 그래서 실제로 이로치 색과
     * 닮은 픽셀이 충분히 있어야만 이로치로 본다. 게임 모델은 스프라이트와 조명이 달라
     * 밝기가 어긋날 수 있으므로, 색도(色度)가 같으면 밝기가 달라도 인정한다.
     */
    private const val SHINY_NEAR_RGB = 60.0
    private const val SHINY_NEAR_CHROMA = 0.13
    private const val MIN_SHINY_NEAR_FRACTION = 0.40

    private fun rgbDistance(a: Int, b: Int): Double {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    /** 색상환 거리(0~180도). 둘 중 하나가 거의 무채색이면 0. */
    private fun hueDistance(r: Int, g: Int, b: Int, rr: Int, gg: Int, bb: Int): Double {
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val mx2 = maxOf(rr, gg, bb)
        val mn2 = minOf(rr, gg, bb)
        if (mx - mn < 28 || mx2 - mn2 < 28) return 0.0
        var h1 = 0.0
        var h2 = 0.0
        when (mx) {
            r -> h1 = 60.0 * ((g - b).toDouble() / (mx - mn)) + 0.0
            g -> h1 = 60.0 * ((b - r).toDouble() / (mx - mn)) + 120.0
            else -> h1 = 60.0 * ((r - g).toDouble() / (mx - mn)) + 240.0
        }
        when (mx2) {
            rr -> h2 = 60.0 * ((gg - bb).toDouble() / (mx2 - mn2)) + 0.0
            gg -> h2 = 60.0 * ((bb - rr).toDouble() / (mx2 - mn2)) + 120.0
            else -> h2 = 60.0 * ((rr - gg).toDouble() / (mx2 - mn2)) + 240.0
        }
        if (h1 < 0) h1 += 360.0
        if (h2 < 0) h2 += 360.0
        val d = kotlin.math.abs(h1 - h2)
        return if (d > 180.0) 360.0 - d else d
    }

    /** RGB 거리 + 색상 거리(가중). 색조가 어긋나면 더 멀게 본다. */
    private fun colorDistance(r: Int, g: Int, b: Int, ref: Int): Double {
        val rr = (ref shr 16) and 0xFF
        val gg = (ref shr 8) and 0xFF
        val bb = ref and 0xFF
        val dr = r - rr
        val dg = g - gg
        val db = b - bb
        val rgb = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
        return rgb + hueDistance(r, g, b, rr, gg, bb) * 0.7
    }

    /** 밝기를 무시한 색도(色度) 거리. 0에 가까울수록 같은 색계열이다. */
    private fun chromaticityDistance(r: Int, g: Int, b: Int, ref: Int): Double {
        val rr = (ref shr 16) and 0xFF
        val gg = (ref shr 8) and 0xFF
        val bb = ref and 0xFF
        val s1 = (r + g + b).toDouble()
        val s2 = (rr + gg + bb).toDouble()
        if (s1 < 45.0 || s2 < 45.0) return 1.0
        val dr = r / s1 - rr / s2
        val dg = g / s1 - gg / s2
        val db = b / s1 - bb / s2
        return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
    }

    /** 이로치 기준색과 실제로 닮은 픽셀인지(밝기 차이는 인정). */
    private fun isNearShiny(r: Int, g: Int, b: Int, ref: Int): Boolean =
        rgbDistance(((r shl 16) or (g shl 8) or b), ref) <= SHINY_NEAR_RGB ||
            chromaticityDistance(r, g, b, ref) <= SHINY_NEAR_CHROMA

    /** 흰 카드·글자·CP 호 같은 거의 흰 픽셀. */
    private fun isNearWhite(r: Int, g: Int, b: Int): Boolean =
        minOf(r, g, b) >= 205 && maxOf(r, g, b) - minOf(r, g, b) <= 28

    private fun skyBin(r: Int, g: Int, b: Int): Int = ((r / 24) shl 16) or ((g / 24) shl 8) or (b / 24)

    /** 주변 bin까지 포함해 하늘 배경색과 비슷한지 본다(하늘은 위아래 그라데이션이다). */
    private fun isSkyLike(r: Int, g: Int, b: Int, skyBins: HashSet<Int>): Boolean {
        val qr = r / 24
        val qg = g / 24
        val qb = b / 24
        for (dr in -1..1) {
            for (dg in -1..1) {
                for (db in -1..1) {
                    val key = (((qr + dr) shl 16) or ((qg + dg) shl 8) or (qb + db))
                    if (skyBins.contains(key)) return true
                }
            }
        }
        return false
    }

    /**
     * 대표색 비교로 이로치를 보수적으로 추정한다.
     *
     *  - 그림자 화면(보라 오라가 스프라이트를 물들임)은 즉시 포기(true 반환 금지).
     *  - `shinyDistinct != true`(일반·이로치 색이 거의 같은 종)도 즉시 포기.
     *  - 위쪽 좌우 모서리에서 하늘 배경색을 읽고, CP 호 안쪽 스프라이트 영역
     *    (가로 38~62%, 세로 17~33%)에서 하늘색·흰 카드·검은 외곽선을 뺀 픽셀만 본다.
     *  - 남은 픽셀이 이로치 기준색에 [SHINY_MARGIN] 이상 더 가까운 비율이
     *    [MIN_SHINY_FRACTION]를 넘고, 일반 기준색 우세 비율이 [MAX_NORMAL_FRACTION] 이하이며,
     *    이로치 기준색과 절대적으로 닮은 픽셀(색도 또는 RGB가 가까움)이
     *    [MIN_SHINY_NEAR_FRACTION] 이상일 때만 true.
     */
    fun detectShinyByColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        meta: PokemonMeta?,
        isShadow: Boolean
    ): ShinyColorResult {
        if (isShadow) return ShinyColorResult.NONE
        if (meta == null || !meta.shinyDistinct) return ShinyColorResult.NONE
        val nRgb = meta.normalRgb ?: return ShinyColorResult.NONE
        val sRgb = meta.shinyRgb ?: return ShinyColorResult.NONE
        if (width < 40 || height < 40 || pixels.size < width * height) return ShinyColorResult.NONE
        val refDist = rgbDistance(nRgb, sRgb)
        if (refDist < MIN_REFERENCE_DISTANCE) return ShinyColorResult.NONE

        // 1) 하늘 배경색(왼쪽·오른쪽 위 모서리) 수집.
        val skyBins = HashSet<Int>(64)
        fun scanSky(x0f: Double, x1f: Double) {
            val x0 = (width * x0f).toInt().coerceIn(0, width - 1)
            val x1 = ceilInt(width * x1f).coerceIn(x0 + 1, width)
            val y0 = (height * 0.10).toInt().coerceIn(0, height - 1)
            val y1 = ceilInt(height * 0.20).coerceIn(y0 + 1, height)
            for (j in 0 until 12) {
                val y = y0 + ((y1 - y0) * (j * 2 + 1)) / 24
                for (i in 0 until 16) {
                    val x = x0 + ((x1 - x0) * (i * 2 + 1)) / 32
                    val p = pixels[y * width + x]
                    skyBins.add(skyBin((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF))
                }
            }
        }
        scanSky(0.05, 0.15)
        scanSky(0.85, 0.95)

        // 2) 스프라이트 영역(CP 호 안쪽)의 전경 픽셀만 비교.
        val x0 = (width * 0.34).toInt().coerceIn(0, width - 1)
        val x1 = ceilInt(width * 0.66).coerceIn(x0 + 1, width)
        val y0 = (height * 0.16).toInt().coerceIn(0, height - 1)
        val y1 = ceilInt(height * 0.35).coerceIn(y0 + 1, height)
        var foreground = 0
        var shinyCloser = 0
        var shinyNear = 0
        var normalCloser = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = pixels[y * width + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                x += 2
                // 하늘·흰 카드/글자·검은 외곽선은 포켓몬 색이 아니다.
                if (isNearWhite(r, g, b)) continue
                if (maxOf(r, g, b) <= 45) continue
                if (isSkyLike(r, g, b, skyBins)) continue
                foreground++
                val dn = colorDistance(r, g, b, nRgb)
                val ds = colorDistance(r, g, b, sRgb)
                if (isNearShiny(r, g, b, sRgb)) shinyNear++
                if (dn - ds >= SHINY_MARGIN) shinyCloser++ else if (ds - dn >= SHINY_MARGIN) normalCloser++
            }
            y += 2
        }
        if (foreground < MIN_SHINY_FOREGROUND) {
            return ShinyColorResult(false, foreground, 0.0, 0.0, 0.0, refDist)
        }
        val shinyFraction = shinyCloser.toDouble() / foreground
        val nearFraction = shinyNear.toDouble() / foreground
        val normalFraction = normalCloser.toDouble() / foreground
        val detected = shinyFraction >= MIN_SHINY_FRACTION &&
            nearFraction >= MIN_SHINY_NEAR_FRACTION &&
            normalFraction <= MAX_NORMAL_FRACTION
        return ShinyColorResult(detected, foreground, shinyFraction, nearFraction, normalFraction, refDist)
    }

    // ------------------------------------------------------------ OCR helpers

    private val shinyKeywords = listOf("이로치", "색이다른", "색이 다른", "shiny")

    /** OCR 텍스트에 이로치 표시가 있는지. ('반짝'은 반짝반짝 포켓몬과 겹치므로 제외!) */
    fun shinyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        return shinyKeywords.any { lower.contains(it) } || text.contains("✨")
    }

    // ------------------------------------------------------------ lucky (반짝반짝)

    data class LuckyResult(
        val detected: Boolean,
        val confidence: Double,
        val goldSkyFraction: Double,
        val fromOcr: Boolean = false
    )

    private val luckyKeywords = listOf(
        "반짝반짝", "반짝포켓몬", "반짝 포켓몬", "lucky pokemon", "lucky pokémon", "luckypokemon"
    )
    private val luckyWordRegex = Regex("(?i)\\blucky\\b")

    /** OCR에 반짝반짝 포켓몬 문구가 있는지. */
    fun luckyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        if (luckyKeywords.any { lower.contains(it) || compact.contains(it.filterNot { c -> c.isWhitespace() }) }) {
            return true
        }
        return luckyWordRegex.containsMatchIn(lower)
    }

    /**
     * 반짝반짝 포켓몬 판정: OCR 우선 + 그림자가 아닐 때 상단 좌우의 따뜻한 황금빛 배경 비율(≥0.52).
     */
    fun detectLucky(
        pixels: IntArray,
        width: Int,
        height: Int,
        ocrLucky: Boolean,
        isShadow: Boolean = false
    ): LuckyResult {
        if (ocrLucky) return LuckyResult(true, 1.0, 0.0, fromOcr = true)
        if (isShadow || width < 24 || height < 24 || pixels.size < width * height) {
            return LuckyResult(false, 0.0, 0.0, fromOcr = false)
        }
        val y0 = (height * 0.06).toInt().coerceIn(0, height - 1)
        val y1 = ceilInt(height * 0.22).coerceIn(y0 + 1, height)
        var hits = 0
        var total = 0
        fun scanBand(x0f: Double, x1f: Double) {
            val x0 = (width * x0f).toInt().coerceIn(0, width - 1)
            val x1 = ceilInt(width * x1f).coerceIn(x0 + 1, width)
            for (j in 0 until 14) {
                val y = y0 + ((y1 - y0) * (j * 2 + 1)) / 28
                for (i in 0 until 24) {
                    val x = x0 + ((x1 - x0) * (i * 2 + 1)) / 48
                    val p = pixels[y * width + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    total++
                    // 반짝반짝 포켓몬 특유의 따뜻한 황금빛 배경
                    if (r >= 195 && g in 140..225 && b <= 110 && r - b >= 90 && g - b >= 45 && r >= g) {
                        hits++
                    }
                }
            }
        }
        scanBand(0.02, 0.24)
        scanBand(0.76, 0.98)
        val frac = if (total > 0) hits.toDouble() / total else 0.0
        val visualLucky = frac >= 0.52
        return LuckyResult(visualLucky, if (visualLucky) 0.70 else 0.0, frac, fromOcr = false)
    }

    // ------------------------------------------------------------ catch year (20년 이전 포획)

    private val catchYearYmdRegex = Regex("(20(1[6-9]|2[0-9]))\\s*[.\\-/년]\\s*(?:1[0-2]|0?[1-9])")
    private val catchYearDmyRegex = Regex("(?:3[01]|[12][0-9]|0?[1-9])\\s*[.\\-/]\\s*(?:3[01]|[12][0-9]|0?[1-9])\\s*[.\\-/]\\s*(20(1[6-9]|2[0-9]))")
    private val catchYearEnRegex = Regex("(?i)(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?\\s+\\d{1,2},?\\s+(20(1[6-9]|2[0-9]))")
    private val yearBadgeRegex = Regex("^\\s*(20(1[6-9]|20))\\s*$")

    /**
     * 평가 화면 텍스트에서 포획 연도(2016~2029)를 추출한다.
     * 날짜 문구(예: `2019-07-14`, `2018.08.11`, `Jul 14, 2019`) 우선,
     * 없으면 포켓몬 GO 우측 주황색 단독 연도 배지(`2016`~`2020`)를 확인한다.
     */
    fun parseCatchYear(text: String?, lines: List<String> = emptyList()): Int? {
        if (!text.isNullOrBlank()) {
            catchYearYmdRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            catchYearDmyRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            catchYearEnRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        val candidates = if (lines.isNotEmpty()) lines else text?.split('\n') ?: emptyList()
        for (line in candidates) {
            if (line.contains("CP", ignoreCase = true)) continue
            if (line.contains("m", ignoreCase = true) || line.contains("kg", ignoreCase = true)) continue
            val cleaned = line.trim().trim('•', '·', '-', '[', ']', '(', ')')
            yearBadgeRegex.matchEntire(cleaned)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private val backgroundKeywords = listOf(
        "스페셜배경", "특별배경", "로케이션", "specialbackground", "special background", "locationcard", "location card"
    )

    /** OCR 텍스트에 특별배경/로케이션 배경 문구가 있는지. */
    fun specialBackgroundKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return backgroundKeywords.any { lower.contains(it) || compact.contains(it.filterNot { c -> c.isWhitespace() }) }
    }

    /** OCR에 '정화된' / '은혜갚기' 등 정화 완료 포켓몬 단서가 있는지. */
    fun purifiedKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val compact = text.lowercase().filterNot { it.isWhitespace() }
        return compact.contains("정화된") ||
            compact.contains("정화됨") ||
            compact.contains("정화되") ||
            compact.contains("은혜갚기") ||
            compact.contains("돌아온은혜") ||
            compact.contains("purified")
    }

    /** OCR에 '정화' 버튼 글자가 보이는지. '정화된'(정화 후 일반 포켓몬)은 제외한다. */
    fun purifyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val withoutPurified = text
            .replace("정화된", " ")
            .replace("정화됨", " ")
            .replace("정화 되", " ")
            .replace("정화되", " ")
        if (withoutPurified.contains("정화")) return true
        val lower = withoutPurified.lowercase()
        return lower.contains("purify")
    }

    /** OCR에 그림자 단서('정화' 버튼, '그림자', 'Shadow', '화풀이', 'Frustration')가 있는지. */
    fun shadowKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (purifyKeywordIn(text)) return true
        val cleaned = text.replace("정화된", " ").replace("정화됨", " ")
        if (cleaned.contains("그림자") || cleaned.contains("화풀이")) return true
        val lower = cleaned.lowercase()
        return lower.contains("shadow") || lower.contains("frustration")
    }

    // ------------------------------------------------------------ purified / max forms

    data class PurifiedResult(
        val detected: Boolean,
        val confidence: Double,
        val fromOcr: Boolean = false
    )

    /** 정화 여부 판정: OCR('정화된'/'은혜갚기'/'Purified') 우선. */
    fun detectPurified(
        ocrPurified: Boolean,
        isShadow: Boolean
    ): PurifiedResult = when {
        ocrPurified && !isShadow -> PurifiedResult(true, 1.0, fromOcr = true)
        else -> PurifiedResult(false, 0.0, fromOcr = false)
    }

    private val gigantamaxKeywords = listOf("거다이맥스", "gigantamax", "g-max", "gmax")
    private val dynamaxKeywords = listOf(
        // 조사 화면에서는 뒤쪽 글자가 팀 리더에 가려져 "다이맥"까지만 보이기도 한다.
        "다이맥", "dynamax", "d-max", "dmax",
        "맥스기술", "맥스 기술", "맥스배틀", "맥스파티클", "max move", "maxmove"
    )

    /** OCR에 거다이맥스 문구가 있는지. */
    fun gigantamaxKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return gigantamaxKeywords.any { lower.contains(it) || compact.contains(it.filterNot { c -> c.isWhitespace() }) }
    }

    /** OCR에 다이맥스 문구가 있는지. */
    fun dynamaxKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return dynamaxKeywords.any { lower.contains(it) || compact.contains(it.filterNot { c -> c.isWhitespace() }) }
    }

    data class MaxFormResult(
        val isDynamax: Boolean,
        val isGigantamax: Boolean,
        val fromVisual: Boolean,
        val magentaSkyFraction: Double
    )

    /**
     * 카드의 '다이맥스' 줄 왼쪽에 있는 분홍색 원형 아이콘이 보이는지.
     * 보라색 하늘은 그림자와 비슷하고 글자는 팀 리더에 가려지므로, 가려지지 않는 이 아이콘이 가장 확실하다.
     */
    fun detectMaxIcon(pixels: IntArray, width: Int, height: Int): Boolean {
        if (width < 120 || height < 200 || pixels.size < width * height) return false
        var hits = 0
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        // 타입 아이콘(가운데 쪽)과 겹치지 않도록 왼쪽 절반의 좁은 구역만 본다.
        for (y in (height * 0.42).toInt() until (height * 0.72).toInt()) {
            for (x in (width * 0.24).toInt() until (width * 0.425).toInt()) {
                val p = pixels[y * width + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (r < 170 || g > 140 || b !in 70..170 || r - g < 70 || b < g - 10) continue
                hits++
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
        }
        if (hits == 0) return false
        val w = right - left + 1
        val h = bottom - top + 1
        val size = width * 0.0925
        return w >= size * 0.8 && w <= size * 1.25 && h >= size * 0.8 && h <= size * 1.25 &&
            hits >= w * h * 0.3 && hits <= w * h * 0.8
    }

    /** 다이맥스/거다이맥스 판정: OCR 우선 + 상단 핫핑크·마젠타 맥스 배경 감지. */
    fun detectMaxForm(
        pixels: IntArray,
        width: Int,
        height: Int,
        ocrDynamax: Boolean,
        ocrGigantamax: Boolean,
        isShadowHint: Boolean = false
    ): MaxFormResult {
        if (ocrGigantamax) {
            return MaxFormResult(isDynamax = true, isGigantamax = true, fromVisual = false, magentaSkyFraction = 0.0)
        }
        if (ocrDynamax) {
            return MaxFormResult(isDynamax = true, isGigantamax = false, fromVisual = false, magentaSkyFraction = 0.0)
        }
        if (width < 24 || height < 24 || pixels.size < width * height) {
            return MaxFormResult(false, false, false, 0.0)
        }
        val y0 = (height * 0.04).toInt().coerceIn(0, height - 1)
        val y1 = ceilInt(height * 0.18).coerceIn(y0 + 1, height)
        var hits = 0
        var total = 0
        fun scanBand(x0f: Double, x1f: Double) {
            val x0 = (width * x0f).toInt().coerceIn(0, width - 1)
            val x1 = ceilInt(width * x1f).coerceIn(x0 + 1, width)
            for (j in 0 until 14) {
                val y = y0 + ((y1 - y0) * (j * 2 + 1)) / 28
                for (i in 0 until 24) {
                    val x = x0 + ((x1 - x0) * (i * 2 + 1)) / 48
                    val p = pixels[y * width + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    total++
                    // 다이맥스/거다이맥스 상단의 핫핑크·자홍(R > B) 배경 특징 (보라 그림자 오라 B > R과 분리)
                    if (r >= 150 && r > b + 5 && b >= 85 && g <= 95 && r - g >= 65 && b - g >= 25) {
                        hits++
                    }
                }
            }
        }
        scanBand(0.02, 0.25)
        scanBand(0.75, 0.98)
        val fraction = if (total > 0) hits.toDouble() / total else 0.0
        val visualMax = !isShadowHint && fraction >= 0.42
        return MaxFormResult(
            isDynamax = visualMax,
            isGigantamax = false,
            fromVisual = visualMax,
            magentaSkyFraction = fraction
        )
    }

    data class ShadowMaxResolution(
        val isShadow: Boolean,
        val isDynamax: Boolean,
        val isGigantamax: Boolean,
        val maxFromVisual: Boolean,
        /** 근거가 부족하거나 서로 모순되어 사용자가 직접 골라야 하는지. */
        val uncertain: Boolean = false
    )

    /**
     * 그림자와 다이맥스/거다이맥스는 포켓몬 GO에서 100% 상호 배타이므로 최종 상태를 하나로 확정한다.
     * OCR 단서가 최우선이며, 시각 신호끼리 충돌하면 살구색 '정화' 버튼 / 초록 '강화' 버튼 / 하늘 비율로 판별한다.
     */
    fun resolveShadowAndMax(
        shadowVisual: ShadowResult,
        maxVisual: MaxFormResult,
        shadowFromOcr: Boolean,
        purifiedFromOcr: Boolean,
        dynamaxFromOcr: Boolean,
        gigantamaxFromOcr: Boolean
    ): ShadowMaxResolution {
        // 1) OCR 우선 (상호 배타 강제)
        if ((gigantamaxFromOcr || dynamaxFromOcr) && !shadowFromOcr) {
            return ShadowMaxResolution(
                isShadow = false,
                isDynamax = true,
                isGigantamax = gigantamaxFromOcr,
                maxFromVisual = false
            )
        }
        if (shadowFromOcr && (gigantamaxFromOcr || dynamaxFromOcr)) {
            // 두 문구가 함께 읽혔다면 한쪽은 오독이다. 화면 근거가 뚜렷한 쪽만 따르고 아니면 미확정.
            return when {
                shadowVisual.purpleSkyFraction >= 0.40 && shadowVisual.salmonButtonFraction >= 0.08 ->
                    ShadowMaxResolution(isShadow = true, isDynamax = false, isGigantamax = false, maxFromVisual = false)
                shadowVisual.greenButtonFraction >= 0.08 && shadowVisual.purpleSkyFraction < 0.40 ->
                    ShadowMaxResolution(isShadow = false, isDynamax = true, isGigantamax = gigantamaxFromOcr, maxFromVisual = false)
                else ->
                    ShadowMaxResolution(isShadow = false, isDynamax = false, isGigantamax = false, maxFromVisual = false, uncertain = true)
            }
        }
        if (shadowFromOcr && !purifiedFromOcr) {
            return ShadowMaxResolution(
                isShadow = true,
                isDynamax = false,
                isGigantamax = false,
                maxFromVisual = false
            )
        }

        // 2) 버튼 색상 신호 (보라 하늘 + 살구 정화 버튼 = 그림자, 초록 강화 버튼 = 그림자 아님)
        //    살구색만으로는 분홍 포켓몬·배경과 구분되지 않으므로 반드시 보라 하늘과 함께 본다.
        val shadowBlockedByPurified = purifiedFromOcr && !shadowFromOcr
        if (!shadowBlockedByPurified &&
            shadowVisual.purpleSkyFraction >= 0.40 && shadowVisual.salmonButtonFraction >= 0.08
        ) {
            return ShadowMaxResolution(isShadow = true, isDynamax = false, isGigantamax = false, maxFromVisual = false)
        }
        if (shadowVisual.greenButtonFraction >= 0.08) {
            return ShadowMaxResolution(
                isShadow = false,
                isDynamax = maxVisual.isDynamax,
                isGigantamax = maxVisual.isGigantamax,
                maxFromVisual = maxVisual.fromVisual
            )
        }

        // 3) 버튼이 가려진 경우 하늘 비율 대조
        val shadowCandidate = shadowVisual.detected && !shadowBlockedByPurified
        val maxCandidate = maxVisual.isDynamax
        if (shadowCandidate && maxCandidate) {
            return when {
                maxVisual.magentaSkyFraction > shadowVisual.purpleSkyFraction + 0.08 ->
                    ShadowMaxResolution(isShadow = false, isDynamax = true, isGigantamax = false, maxFromVisual = true)
                shadowVisual.purpleSkyFraction >= 0.45 ->
                    ShadowMaxResolution(isShadow = true, isDynamax = false, isGigantamax = false, maxFromVisual = false)
                else ->
                    ShadowMaxResolution(isShadow = false, isDynamax = false, isGigantamax = false, maxFromVisual = false, uncertain = true)
            }
        }
        if (shadowCandidate) {
            return ShadowMaxResolution(isShadow = true, isDynamax = false, isGigantamax = false, maxFromVisual = false)
        }
        if (maxCandidate) {
            return ShadowMaxResolution(
                isShadow = false,
                isDynamax = true,
                isGigantamax = maxVisual.isGigantamax,
                maxFromVisual = maxVisual.fromVisual
            )
        }
        return ShadowMaxResolution(
            isShadow = false,
            isDynamax = false,
            isGigantamax = false,
            maxFromVisual = false,
            uncertain = shadowVisual.uncertain && !shadowBlockedByPurified
        )
    }

    // ------------------------------------------------------------ costume (의상)

    private val costumeKeywords = listOf(
        "의상", "코스튬", "이벤트의상", "이벤트 의상",
        "파티모자", "파티 모자", "산타모자", "산타 모자", "마녀모자", "마녀 모자", "탐정모자", "탐정 모자",
        "선글라스", "꽃장식", "꽃관", "화관", "꽃왕관", "티아라", "리본장식", "리본 장식",
        "할로윈", "홀리데이", "패션위크",
        "costume", "partyhat", "party hat", "flowercrown", "flower crown",
        "sunglasses", "detective", "fashionweek", "fashion week"
    )

    /** OCR 텍스트에 의상/이벤트 코스튬 포켓몬 키워드가 있는지. */
    fun costumeKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return costumeKeywords.any { kw ->
            lower.contains(kw) || compact.contains(kw.filterNot { c -> c.isWhitespace() })
        }
    }

    // ------------------------------------------------------------ mega evolved (메가진화 보유)

    private val megaEvolvedKeywords = listOf(
        "메가레벨", "메가 레벨", "베이스레벨", "베이스 레벨", "하이레벨", "하이 레벨", "맥스레벨", "맥스 레벨",
        "메가진화중", "메가진화 중", "원시레벨", "원시 레벨",
        "megalevel", "mega level", "baselevel", "base level", "highlevel", "high level",
        "maxlevel", "max level", "primallevel", "primal level"
    )

    /**
     * OCR 텍스트에 '이미 메가진화한 이력(메가 레벨 등)' 단서가 있는지.
     * 주의: 미진화 일반 개체에도 '리자몽의 메가 에너지'가 표시되므로 '메가 에너지' 단독으로는 false다.
     */
    fun megaEvolvedKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return megaEvolvedKeywords.any { kw ->
            lower.contains(kw) || compact.contains(kw.filterNot { c -> c.isWhitespace() })
        }
    }

    // ------------------------------------------------------------ CP parser (분할화면 강화)

    private val cpPrefixedRegex = Regex("(?i)(?:^|[^A-Za-z0-9가-힣])(?:[CGOD0]\\s*[PpbD])\\s*[:.;,\\-]?\\s*([0-9OolISsB,]{2,6})(?=$|[^0-9A-Za-z])")
    private val cpLooseRegex = Regex("(?i)(?:CP|GP|OP|CD)\\s*[:.;,\\-]?\\s*([0-9OolISsB,]{2,6})")
    private val cpClockOrDateRegex = Regex("\\d{4}\\s*[-./년]\\s*\\d{1,2}|\\d{1,2}\\s*:\\s*\\d{2}")
    private val cpUnitNoiseRegex = Regex("(?i)\\b(?:HP|5G|4G|LTE|Wi-?Fi)\\b|%|kg|\\d+\\s*/\\s*\\d+|\\d+(?:\\.\\d+)?\\s*m\\b")
    private val cpNumberTokenRegex = Regex("\\d{1,3}(?:,\\d{3})+|\\d{2,4}")
    private val cpYearRange = 2016..2029

    /** OCR 숫자의 흔한 오인식(O/l/I/S/B) 및 쉼표를 정수로 정규화. */
    fun normalizeCpToken(raw: String): Int? {
        val fixed = raw
            .replace(",", "")
            .replace(" ", "")
            .replace('O', '0')
            .replace('o', '0')
            .replace('l', '1')
            .replace('I', '1')
            .replace('|', '1')
            .replace('S', '5')
            .replace('s', '5')
            .replace('B', '8')
        return fixed.toIntOrNull()
    }

    private fun isBadCpLine(line: String): Boolean =
        cpClockOrDateRegex.containsMatchIn(line) || cpUnitNoiseRegex.containsMatchIn(line)

    /**
     * 전체 OCR 텍스트와 위치 있는 줄 목록에서 CP(10..6500)를 추출한다.
     * 분할화면에서 'CP' 접두사가 GP/OP/0P 등으로 오인식되거나 누락된 경우도 대응한다.
     */
    fun parseCpFromOcr(
        text: String,
        positionedLines: List<Pair<String, Int?>>,
        bitmapHeight: Int
    ): Int? {
        // 1) CP/GP/OP/0P 등 접두사가 붙은 줄 우선 (오탐 줄은 제외)
        val linesToScan = if (positionedLines.isNotEmpty()) {
            positionedLines.map { it.first }
        } else {
            text.split('\n')
        }
        for (line in linesToScan) {
            if (isBadCpLine(line)) continue
            cpPrefixedRegex.findAll(line).forEach { m ->
                normalizeCpToken(m.groupValues[1])?.let { v ->
                    if (v in 10..6500) return v
                }
            }
        }
        for (m in cpPrefixedRegex.findAll(text)) {
            normalizeCpToken(m.groupValues[1])?.let { v ->
                if (v in 10..6500) return v
            }
        }
        for (m in cpLooseRegex.findAll(text)) {
            normalizeCpToken(m.groupValues[1])?.let { v ->
                if (v in 10..6500) return v
            }
        }

        // 2) 상단 영역(y <= 24%) 단독 숫자 폴백 — 분할화면에서 'CP' 글자가 하늘에 묻힌 경우
        if (bitmapHeight <= 0) return null
        val preferredLimit = bitmapHeight * 0.19f
        val topLimit = bitmapHeight * 0.24f
        var fallbackCandidate: Int? = null
        for ((rawLine, top) in positionedLines) {
            if (top == null || top > topLimit) continue
            val line = rawLine.trim()
            if (line.isEmpty() || isBadCpLine(line)) continue
            val match = cpNumberTokenRegex.find(line) ?: continue
            val v = normalizeCpToken(match.value) ?: continue
            if (v !in 10..6500) continue
            val hasCpHint = line.contains("CP", ignoreCase = true) ||
                line.contains("GP", ignoreCase = true) ||
                line.contains("OP", ignoreCase = true)
            if (top <= preferredLimit && (hasCpHint || v !in cpYearRange)) {
                return v
            }
            if (fallbackCandidate == null) {
                fallbackCandidate = v
            }
        }
        return fallbackCandidate
    }

    private val regionKeywords = linkedMapOf(
        "알로라" to "알로라",
        "가라르" to "가라르",
        "히스이" to "히스이",
        "팔데아" to "팔데아",
        "alolan" to "알로라",
        "galarian" to "가라르",
        "hisuian" to "히스이",
        "paldean" to "팔데아"
    )

    /** OCR 텍스트에 보이는 지역폼 키워드(없으면 null). */
    fun regionFormIn(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val lower = text.lowercase()
        for ((key, label) in regionKeywords) {
            if (lower.contains(key)) return label
        }
        return null
    }

    // ------------------------------------------------------------ Korean types

    /** 게임 화면의 한국어 타입 이름 → 내부 타입 id(PvPoke 표기). */
    val KOREAN_TYPE_IDS: Map<String, String> = linkedMapOf(
        "노말" to "normal",
        "불꽃" to "fire",
        "물" to "water",
        "풀" to "grass",
        "전기" to "electric",
        "얼음" to "ice",
        "격투" to "fighting",
        "독" to "poison",
        "땅" to "ground",
        "비행" to "flying",
        "에스퍼" to "psychic",
        "벌레" to "bug",
        "바위" to "rock",
        "고스트" to "ghost",
        "드래곤" to "dragon",
        "악" to "dark",
        "강철" to "steel",
        "페어리" to "fairy"
    )

    private val typeAlternation = KOREAN_TYPE_IDS.keys.sortedByDescending { it.length }.joinToString("|")

    /**
     * 한 줄이 타입 이름만으로 이루어졌는지 본다: "풀", "풀 / 독", "얼음/강철" 등.
     * 타입 이름이 아니거나 3개 이상이면 null.
     */
    private fun typeTokensInLine(line: String): List<String>? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(Regex("\\s*[/|·ㆍ,]\\s*|\\s+"))
            .map { it.trim().trim('-', '–', '—', '•', ':', '*') }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 2) return null
        val ids = ArrayList<String>(2)
        for (p in parts) {
            val id = KOREAN_TYPE_IDS[p] ?: return null
            if (id !in ids) ids.add(id)
        }
        return ids
    }

    /** OCR 줄들 중 타입 이름만 있는 줄에서 타입 id를 읽는다(최대 2개). */
    fun typesInLines(lines: List<String>): List<String> {
        val out = ArrayList<String>(2)
        for (line in lines) {
            val ids = typeTokensInLine(line) ?: continue
            for (id in ids) if (id !in out) out.add(id)
            if (out.size >= 2) break
        }
        return out.take(2)
    }

    /**
     * OCR 전체 텍스트에서 타입 id를 읽는다.
     * 먼저 줄 전체가 타입 이름인 경우를 보고, 없으면 "풀 / 독"처럼 글자가 섞인 줄의
     * `타입 / 타입` 패턴을 보조로 찾는다.
     */
    fun typesInText(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val lines = text.split('\n')
        val strict = typesInLines(lines)
        if (strict.isNotEmpty()) return strict
        val pairRegex = Regex("($typeAlternation)\\s*[/|·]\\s*($typeAlternation)")
        val m = pairRegex.find(text) ?: return emptyList()
        val out = ArrayList<String>(2)
        KOREAN_TYPE_IDS[m.groupValues[1]]?.let { out.add(it) }
        KOREAN_TYPE_IDS[m.groupValues[2]]?.let { if (it !in out) out.add(it) }
        return out
    }
}
