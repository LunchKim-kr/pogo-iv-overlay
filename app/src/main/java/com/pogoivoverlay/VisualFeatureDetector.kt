package com.pogoivoverlay

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 화면 픽셀만 보고 판단하는 시각 특징 감지기(순수 Kotlin, JVM 단위 테스트 가능).
 *
 * 1) 이로치(✨) 추정
 *    - 포켓몬 주변에 반짝이는 작은 별 모양 하이라이트가 뜬다.
 *    - 화면 위쪽(10%~45%) 영역에서 '아주 밝고 채도가 낮은(또는 살짝 금빛)' 픽셀이
 *      주변보다 확 밝은 작은 덩어리(별)로 3개 이상 흩어져 있으면 이로치로 본다.
 *    - 흰색 평가 카드처럼 큰 밝은 면적은 제외한다(덩어리 크기·개수 제한).
 *    - 게임 UI 변화에 흔들릴 수 있으므로 '추정'으로만 쓰고, 결과 카드의 ✨ 토글로
 *      사용자가 언제든 바로잡을 수 있게 한다. OCR에 '이로치/Shiny'가 보이면 그쪽이 우선.
 *
 * 2) 특별 배경(🖼️) 추정
 *    - 화면 상단 하늘 띠(세로 8%~28%)의 좌우 가장자리(가로 8%~30%, 70%~92%)를 본다.
 *      가운데는 포켓몬이 걸칠 수 있어 제외하고, 상태 표시줄/테두리도 피한다.
 *    - 일반 하늘은 완만한 그라데이션이라 이웃 픽셀 차이(에지)가 작고 색 군집이 1~3개다.
 *    - 장소 카드형 특별 배경은 패턴·문양·여러 색 덩어리가 있어 에지 에너지와
 *      색 군집 수, 밝기 분산이 함께 커진다.
 */
object VisualFeatureDetector {

    data class ShinyResult(
        val detected: Boolean,
        val confidence: Double,
        val sparkleClusters: Int,
        val brightSparsePixels: Int
    ) {
        val label: String
            get() = if (detected) "✨ 이로치 추정 (별빛 ${sparkleClusters}개)" else "이로치 신호 없음"
    }

    data class BackgroundResult(
        val special: Boolean,
        val confidence: Double,
        val edgeScore: Double,
        val hueClusters: Int,
        val luminanceSpread: Double
    ) {
        val label: String
            get() = if (special) "🖼️ 특별배경 추정" else "일반 배경"
    }

    // ------------------------------------------------------------ shiny

    /** 이로치 별빛 후보: 아주 밝고(V>=0.88) 살짝 금빛이 도는 픽셀. */
    private fun sparklePixel(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val mx = max(r, max(g, b))
        if (mx < 224) return false
        // 금빛: 파랑보다 빨강이 확실히 높다. (게임 UI의 순백 글자는 r≈b라 여기서 걸러진다)
        return r - b >= 10 && g >= b
    }

    fun detectShiny(pixels: IntArray, width: Int, height: Int): ShinyResult {
        if (width < 24 || height < 24 || pixels.size < width * height) {
            return ShinyResult(false, 0.0, 0, 0)
        }
        val top = (height * 0.10).toInt().coerceIn(0, height - 1)
        val bottom = (height * 0.45).toInt().coerceIn(top + 1, height)
        val left = (width * 0.06).toInt().coerceIn(0, width - 1)
        val right = (width * 0.94).toInt().coerceIn(left + 1, width)

        // 빠르게 보기 위해 최대 320px 폭으로 샘플링한다.
        val step = max(1, (right - left) / 320)
        val cols = (right - left + step - 1) / step
        val rows = ((bottom - top) + step - 1) / step
        if (cols < 12 || rows < 12) return ShinyResult(false, 0.0, 0, 0)

        val bright = BooleanArray(cols * rows)
        var brightCount = 0
        for (j in 0 until rows) {
            val y = top + j * step
            if (y >= bottom) break
            for (i in 0 until cols) {
                val x = left + i * step
                if (x >= right) break
                if (sparklePixel(pixels[y * width + x])) {
                    bright[j * cols + i] = true
                    brightCount++
                }
            }
        }
        if (brightCount == 0) return ShinyResult(false, 0.0, 0, 0)

        // 흰 카드/큰 밝은 면적은 별이 아니다: 후보가 영역의 6%를 넘으면 신뢰하지 않는다.
        val area = cols * rows
        if (brightCount > area * 0.06) {
            return ShinyResult(false, 0.0, 0, brightCount)
        }

        // 4방향 연결 요소로 '별' 덩어리를 센다. 너무 크거나(카드·띠) 네모난(글자) 것은 제외.
        val visited = BooleanArray(bright.size)
        val queue = IntArray(bright.size)
        var clusters = 0
        for (start in bright.indices) {
            if (!bright[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var size = 0
            var minI = Int.MAX_VALUE
            var maxI = -1
            var minJ = Int.MAX_VALUE
            var maxJ = -1
            fun visit(n: Int) {
                if (n < 0 || n >= bright.size) return
                if (!bright[n] || visited[n]) return
                visited[n] = true
                queue[tail++] = n
            }
            while (head < tail) {
                val cur = queue[head++]
                size++
                val ci = cur % cols
                val cj = cur / cols
                if (ci < minI) minI = ci
                if (ci > maxI) maxI = ci
                if (cj < minJ) minJ = cj
                if (cj > maxJ) maxJ = cj
                if (ci > 0) visit(cur - 1)
                if (ci < cols - 1) visit(cur + 1)
                if (cj > 0) visit(cur - cols)
                if (cj < rows - 1) visit(cur + cols)
            }
            val boxW = maxI - minI + 1
            val boxH = maxJ - minJ + 1
            if (size in 6..600 && boxW <= 44 && boxH <= 44) clusters++
        }

        val detected = clusters in 3..14
        val confidence = when {
            !detected -> 0.0
            clusters >= 6 -> 1.0
            clusters == 5 -> 0.85
            clusters == 4 -> 0.7
            else -> 0.55
        }
        return ShinyResult(detected, confidence, clusters, brightCount)
    }

    // ------------------------------------------------------------ background

    fun detectBackground(pixels: IntArray, width: Int, height: Int): BackgroundResult {
        if (width < 40 || height < 40 || pixels.size < width * height) {
            return BackgroundResult(false, 0.0, 0.0, 0, 0.0)
        }
        val top = (height * 0.08).toInt().coerceIn(0, height - 1)
        val bottom = (height * 0.28).toInt().coerceIn(top + 1, height)
        // 좌우 가장자리와 가운데(포켓몬)를 모두 피한 두 개의 세로 띠.
        val bands = listOf(
            (width * 0.08).toInt().coerceIn(0, width - 2) to (width * 0.30).toInt().coerceIn(1, width - 1),
            (width * 0.70).toInt().coerceIn(0, width - 2) to (width * 0.92).toInt().coerceIn(1, width - 1)
        )

        var lumaSum = 0.0
        var lumaSqSum = 0.0
        var samples = 0
        var edgeSum = 0.0
        var edgePairs = 0
        var hueMask = IntArray(12)

        val yStep = max(1, (bottom - top) / 60)
        for ((bx0, bx1) in bands) {
            if (bx1 - bx0 < 8) continue
            val xStep = max(1, (bx1 - bx0) / 80)
            var y = top
            while (y < bottom) {
                var x = bx0
                var prevLuma = -1.0
                while (x < bx1) {
                    val p = pixels[y * width + x]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                    lumaSum += luma
                    lumaSqSum += luma * luma
                    samples++
                    if (prevLuma >= 0.0) {
                        edgeSum += abs(luma - prevLuma)
                        edgePairs++
                    }
                    prevLuma = luma
                    hueMask[hueBucket(r, g, b)]++
                    x += xStep
                }
                y += yStep
            }
        }
        if (samples < 64) return BackgroundResult(false, 0.0, 0.0, 0, 0.0)

        val mean = lumaSum / samples
        val variance = (lumaSqSum / samples) - (mean * mean)
        val spread = sqrt(max(0.0, variance))
        val edgeScore = if (edgePairs > 0) edgeSum / edgePairs else 0.0
        val significant = (samples * 0.02).toInt().coerceAtLeast(1)
        val hueClusters = hueMask.count { it >= significant }

        val special = when {
            edgeScore >= 0.12 -> true
            hueClusters >= 5 && edgeScore >= 0.04 -> true
            spread >= 0.16 && edgeScore >= 0.05 -> true
            else -> false
        }
        val confidence = when {
            !special -> 0.0
            edgeScore >= 0.25 -> 1.0
            edgeScore >= 0.18 -> 0.85
            hueClusters >= 7 -> 0.75
            else -> 0.55
        }
        return BackgroundResult(special, confidence, edgeScore, hueClusters, spread)
    }

    /** 색상환을 12칸으로 나눈 버킷. 채도가 낮은(회색/흰색) 픽셀은 0번. */
    private fun hueBucket(r: Int, g: Int, b: Int): Int {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        if (mx - mn < 24) return 0
        val hue: Double = when (mx) {
            r -> (60.0 * ((g - b).toDouble() / (mx - mn)) + 360.0) % 360.0
            g -> 60.0 * ((b - r).toDouble() / (mx - mn)) + 120.0
            else -> 60.0 * ((r - g).toDouble() / (mx - mn)) + 240.0
        }
        return ((hue / 30.0).toInt()).coerceIn(0, 11)
    }

    // ------------------------------------------------------------ OCR helpers

    private val shinyKeywords = listOf("이로치", "반짝", "shiny")

    /** OCR 텍스트에 이로치 표시가 있는지. */
    fun shinyKeywordIn(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        return shinyKeywords.any { lower.contains(it) } || text.contains("✨")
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
}
