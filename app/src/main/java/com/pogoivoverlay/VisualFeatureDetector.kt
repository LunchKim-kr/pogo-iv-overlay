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
        val fromOcr: Boolean = false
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
     * 그림자로 본다. 아니면 보라 하늘 + (분홍 정화 버튼 / 초록 강화 버튼 없음)일 때만 그림자다.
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
        // 초록 '강화' 버튼이 뚜렷하면 보라 하늘이 있어도 그림자가 아니다.
        val visualShadow = purpleSky && (salmonButton || !greenButton)
        val detected = ocrShadow || visualShadow
        val confidence = when {
            ocrShadow -> 1.0
            visualShadow && salmonButton -> 0.95
            visualShadow -> 0.75
            else -> 0.0
        }
        return ShadowResult(
            detected = detected,
            confidence = confidence,
            purpleSkyFraction = purpleFraction,
            salmonButtonFraction = salmonFraction,
            greenButtonFraction = greenFraction,
            fromOcr = ocrShadow
        )
    }

    private fun ceilInt(v: Double): Int = kotlin.math.ceil(v).toInt()

    // ------------------------------------------------------------ OCR helpers

    private val shinyKeywords = listOf("이로치", "반짝", "shiny")

    /** OCR 텍스트에 이로치 표시가 있는지(픽셀 추정 없음). */
    fun shinyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        return shinyKeywords.any { lower.contains(it) } || text.contains("✨")
    }

    private val backgroundKeywords = listOf(
        "스페셜배경", "특별배경", "specialbackground", "special background"
    )

    /** OCR 텍스트에 특별배경 문구가 있는지(픽셀 추정 없음). */
    fun specialBackgroundKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val compact = lower.filterNot { it.isWhitespace() }
        return backgroundKeywords.any { lower.contains(it) || compact.contains(it.filterNot { c -> c.isWhitespace() }) }
    }

    /** OCR에 '정화' 버튼 글자가 보이는지. '정화된'(정화 후 일반 포켓몬)은 제외한다. */
    fun purifyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val withoutPurified = text.replace("정화된", " ").replace("정화 되", " ")
        if (withoutPurified.contains("정화")) return true
        val lower = withoutPurified.lowercase()
        return lower.contains("purify")
    }

    /** OCR에 그림자 단서('정화' 버튼, '그림자', 'Shadow')가 있는지. */
    fun shadowKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (purifyKeywordIn(text)) return true
        if (text.replace("정화된", " ").contains("그림자")) return true
        val lower = text.lowercase()
        return lower.contains("shadow")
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
