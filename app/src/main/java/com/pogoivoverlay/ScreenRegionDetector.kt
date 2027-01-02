package com.pogoivoverlay

import java.util.Locale
import kotlin.math.abs

/**
 * 갤럭시 폴드 등 펼친 화면의 2·3분할 창을 자동으로 탐지하고,
 * 사용자 지정 스캔 영역([NormalizedRect])을 직렬화/변환하는 순수 Kotlin 유틸리티.
 * (android.* 의존 없음 → JVM 단위 테스트 가능)
 */
object ScreenRegionDetector {

    data class PaneRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val area: Long get() = width.toLong() * height.toLong()

        fun contains(x: Int, y: Int): Boolean =
            x in left until right && y in top until bottom

        fun isFull(screenW: Int, screenH: Int): Boolean =
            left <= 2 && top <= 2 && right >= screenW - 2 && bottom >= screenH - 2
    }

    data class NormalizedRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        fun clamped(): NormalizedRect {
            val l = left.coerceIn(0f, 0.90f)
            val t = top.coerceIn(0f, 0.90f)
            val r = right.coerceIn(l + 0.10f, 1f)
            val b = bottom.coerceIn(t + 0.10f, 1f)
            return NormalizedRect(l, t, r, b)
        }

        fun toPaneRect(width: Int, height: Int): PaneRect {
            val c = clamped()
            val l = (c.left * width).toInt().coerceIn(0, (width - 1).coerceAtLeast(0))
            val t = (c.top * height).toInt().coerceIn(0, (height - 1).coerceAtLeast(0))
            val r = (c.right * width).toInt().coerceIn(l + 1, width)
            val b = (c.bottom * height).toInt().coerceIn(t + 1, height)
            return PaneRect(l, t, r, b)
        }

        fun isFullScreen(): Boolean =
            left <= 0.02f && top <= 0.02f && right >= 0.98f && bottom >= 0.98f

        fun serialize(): String {
            val c = clamped()
            return String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", c.left, c.top, c.right, c.bottom)
        }

        companion object {
            val FULL = NormalizedRect(0f, 0f, 1f, 1f)
            val LEFT_HALF = NormalizedRect(0f, 0f, 0.5f, 1f)
            val RIGHT_HALF = NormalizedRect(0.5f, 0f, 1f, 1f)
            val TOP_LEFT = NormalizedRect(0f, 0f, 0.5f, 0.5f)
            val TOP_RIGHT = NormalizedRect(0.5f, 0f, 1f, 0.5f)
            val BOTTOM_LEFT = NormalizedRect(0f, 0.5f, 0.5f, 1f)
            val BOTTOM_RIGHT = NormalizedRect(0.5f, 0.5f, 1f, 1f)

            fun parse(raw: String?): NormalizedRect? {
                if (raw.isNullOrBlank()) return null
                val parts = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
                if (parts.size != 4) return null
                if (parts.any { !it.isFinite() }) return null
                return NormalizedRect(parts[0], parts[1], parts[2], parts[3]).clamped()
            }
        }
    }

    private fun red(c: Int): Int = (c shr 16) and 0xFF
    private fun green(c: Int): Int = (c shr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF

    /** 0 = 분할선 아님, 1 = 밝은/회색 단색선, 2 = 어두운 분할선. */
    private fun classifyDividerLine(
        pixels: IntArray,
        stride: Int,
        startPos: Int,
        endPos: Int,
        fixedCoord: Int,
        vertical: Boolean
    ): Int {
        val len = endPos - startPos
        if (len < 24) return 0
        val samples = 36
        var darkCount = 0
        var refCount = 0
        val rs = IntArray(samples)
        val gs = IntArray(samples)
        val bs = IntArray(samples)
        var actual = 0
        for (i in 0 until samples) {
            val pos = startPos + ((len * (i * 2 + 1)) / (samples * 2))
            val x = if (vertical) fixedCoord else pos
            val y = if (vertical) pos else fixedCoord
            val c = pixels[y * stride + x]
            val r = red(c)
            val g = green(c)
            val b = blue(c)
            rs[actual] = r
            gs[actual] = g
            bs[actual] = b
            actual++
            if (maxOf(r, g, b) <= 48) darkCount++
        }
        if (actual == 0) return 0
        // 실제 분할선은 화면(창) 끝에서 끝까지 이어진다. 포켓몬 GO의 흰 카드는 양옆에 배경이 남으므로,
        // 끝부분 색이 다르면 카드 안의 빈 줄이지 분할선이 아니다.
        val edgeColors = intArrayOf(
            startPos + len / 200,
            startPos + len / 70,
            endPos - 1 - len / 70,
            endPos - 1 - len / 200
        ).map { pos -> if (vertical) pixels[pos * stride + fixedCoord] else pixels[fixedCoord * stride + pos] }
        if (darkCount >= actual * 0.85) {
            return if (edgeColors.all { maxOf(red(it), green(it), blue(it)) <= 60 }) 2 else 0
        }

        // 밝은/회색 단색 분할선(One UI 라이트 모드 등)도 감지: 중앙값 색상 기준 편차 ≤ 18이 92% 이상
        val sr = rs.copyOf(actual).also { it.sort() }
        val sg = gs.copyOf(actual).also { it.sort() }
        val sb = bs.copyOf(actual).also { it.sort() }
        val mr = sr[actual / 2]
        val mg = sg[actual / 2]
        val mb = sb[actual / 2]
        if (edgeColors.any { abs(red(it) - mr) > 18 || abs(green(it) - mg) > 18 || abs(blue(it) - mb) > 18 }) return 0
        for (i in 0 until actual) {
            if (abs(rs[i] - mr) <= 18 && abs(gs[i] - mg) <= 18 && abs(bs[i] - mb) <= 18) {
                refCount++
            }
        }
        return if (refCount >= actual * 0.92) 1 else 0
    }

    private fun lineDiffFromNeighbors(
        pixels: IntArray,
        stride: Int,
        startPos: Int,
        endPos: Int,
        lineCoord: Int,
        offset: Int,
        vertical: Boolean
    ): Double {
        val len = endPos - startPos
        val samples = 24
        var diffSum = 0.0
        var count = 0
        val maxCoord = if (vertical) stride else (pixels.size / stride)
        for (i in 0 until samples) {
            val pos = startPos + ((len * (i * 2 + 1)) / (samples * 2))
            val cPos = (lineCoord + offset).coerceIn(0, maxCoord - 1)
            val c0 = pixels[if (vertical) pos * stride + lineCoord else lineCoord * stride + pos]
            val c1 = pixels[if (vertical) pos * stride + cPos else cPos * stride + pos]
            diffSum += abs(red(c0) - red(c1)) + abs(green(c0) - green(c1)) + abs(blue(c0) - blue(c1))
            count++
        }
        return if (count > 0) diffSum / count else 0.0
    }

    private fun findSplitCoord(
        pixels: IntArray,
        stride: Int,
        rect: PaneRect,
        vertical: Boolean
    ): Int? {
        val mainStart = if (vertical) rect.left else rect.top
        val mainEnd = if (vertical) rect.right else rect.bottom
        val crossStart = if (vertical) rect.top else rect.left
        val crossEnd = if (vertical) rect.bottom else rect.right
        val mainLen = mainEnd - mainStart
        if (mainLen < 120) return null

        val scanFrom = mainStart + (mainLen * 0.22f).toInt()
        val scanTo = mainStart + (mainLen * 0.78f).toInt()
        val maxThickness = maxOf(14, (mainLen * 0.08f).toInt()).coerceAtMost(40)
        val probeOffset = maxOf(8, (mainLen * 0.03f).toInt()).coerceAtMost(24)

        var bestCenter: Int? = null
        var bestScore = -1.0

        var c = scanFrom
        while (c <= scanTo) {
            val kind = classifyDividerLine(pixels, stride, crossStart, crossEnd, c, vertical)
            if (kind > 0) {
                val start = c
                while (c + 1 <= scanTo &&
                    c + 1 - start < maxThickness &&
                    classifyDividerLine(pixels, stride, crossStart, crossEnd, c + 1, vertical) == kind
                ) {
                    c++
                }
                val end = c
                val thickness = end - start + 1
                if (thickness in 2..maxThickness) {
                    val mid = (start + end) / 2
                    val leftDiff = lineDiffFromNeighbors(pixels, stride, crossStart, crossEnd, mid, -probeOffset, vertical)
                    val rightDiff = lineDiffFromNeighbors(pixels, stride, crossStart, crossEnd, mid, probeOffset, vertical)
                    val edgeScore = minOf(leftDiff, rightDiff)
                    if (edgeScore >= 24.0) {
                        val centerBonus = 1.0 - (abs(mid - (mainStart + mainLen / 2.0)) / mainLen)
                        val darkBonus = if (kind == 2) 80.0 else 0.0
                        val score = edgeScore * 2.0 + (leftDiff + rightDiff) * 0.5 + darkBonus + centerBonus * 40.0
                        if (score > bestScore) {
                            bestScore = score
                            bestCenter = mid
                        }
                    }
                }
            }
            c++
        }
        return bestCenter
    }

    /**
     * 화면 픽셀에서 갤럭시 폴드 2·3분할 경계선을 재귀적으로 탐지해 각 창 영역 리스트를 반환한다.
     * 분할선이 없으면 전체 화면 1개([PaneRect(0, 0, width, height)])를 돌려준다.
     */
    fun detectSplitPanes(
        pixels: IntArray,
        width: Int,
        height: Int,
        maxDepth: Int = 2
    ): List<PaneRect> {
        val full = PaneRect(0, 0, width, height)
        if (width < 120 || height < 120 || pixels.size < width * height) {
            return listOf(full)
        }
        val out = ArrayList<PaneRect>(4)
        fun split(rect: PaneRect, depth: Int) {
            if (depth <= 0) {
                out.add(rect)
                return
            }
            val v = findSplitCoord(pixels, width, rect, vertical = true)
            val h = findSplitCoord(pixels, width, rect, vertical = false)
            // 정사각형/가로형일수록 수직 분할 우선, 세로가 길면 수평 분할 우선
            val preferVertical = rect.width >= rect.height * 0.85f
            val chosenVertical: Boolean? = when {
                v != null && h != null -> preferVertical
                v != null -> true
                h != null -> false
                else -> null
            }
            when (chosenVertical) {
                true -> {
                    val splitX = v!!
                    val left = PaneRect(rect.left, rect.top, splitX - 1, rect.bottom)
                    val right = PaneRect(splitX + 1, rect.top, rect.right, rect.bottom)
                    if (left.width >= 60 && right.width >= 60) {
                        split(left, depth - 1)
                        split(right, depth - 1)
                    } else {
                        out.add(rect)
                    }
                }
                false -> {
                    val splitY = h!!
                    val top = PaneRect(rect.left, rect.top, rect.right, splitY - 1)
                    val bottom = PaneRect(rect.left, splitY + 1, rect.right, rect.bottom)
                    if (top.height >= 60 && bottom.height >= 60) {
                        split(top, depth - 1)
                        split(bottom, depth - 1)
                    } else {
                        out.add(rect)
                    }
                }
                null -> out.add(rect)
            }
        }
        split(full, maxDepth)
        return out.ifEmpty { listOf(full) }
    }

    /**
     * 분할선이 희미해 안 잡혔을 때, 폴드 펼침(정사각형/가로형) 화면이면
     * 좌반/우반 폴백 후보를 돌려준다.
     */
    fun fallbackPanesIfUnfolded(width: Int, height: Int): List<PaneRect> {
        if (width < 200 || height < 200) return emptyList()
        if (width.toFloat() / height < 0.78f) return emptyList()
        val midX = width / 2
        return listOf(
            PaneRect(0, 0, midX, height),
            PaneRect(midX, 0, width, height)
        )
    }

    /** 3·4분할에서 한쪽 반이 다시 위아래로 나뉜 경우의 폴백 후보(사분면). */
    fun quadrantPanes(width: Int, height: Int): List<PaneRect> {
        val midX = width / 2
        val midY = height / 2
        return listOf(
            PaneRect(0, 0, midX, midY),
            PaneRect(midX, 0, width, midY),
            PaneRect(0, midY, midX, height),
            PaneRect(midX, midY, width, height)
        )
    }

    /**
     * 전체 화면으로 읽은 결과가 실제로 한 창의 것인지 본다.
     * 막대나 CP 글자가 화면 가운데를 가로지르면 창 하나가 전체를 쓰는 것이므로 true.
     * [cpLeft]/[cpRight]를 모르면 막대만으로 판단한다. 모든 좌표는 화면 폭 대비 0~1.
     */
    fun spansWholeScreen(barLeft: Float, barRight: Float, cpLeft: Float?, cpRight: Float?): Boolean {
        fun crossesMiddle(l: Float, r: Float) = l < 0.49f && r > 0.51f
        if (crossesMiddle(barLeft, barRight)) return true
        return cpLeft != null && cpRight != null && crossesMiddle(cpLeft, cpRight)
    }

    /** IV 버튼 좌표([tapX], [tapY])가 속한 패널을 최우선 순서로 배치한다. */
    fun orderCandidatesForTap(
        panes: List<PaneRect>,
        tapX: Int?,
        tapY: Int?
    ): List<PaneRect> {
        if (panes.size <= 1 || tapX == null || tapY == null) return panes
        val hitIdx = panes.indexOfFirst { it.contains(tapX, tapY) }
        if (hitIdx <= 0) return panes
        val ordered = ArrayList<PaneRect>(panes.size)
        ordered.add(panes[hitIdx])
        panes.forEachIndexed { idx, p -> if (idx != hitIdx) ordered.add(p) }
        return ordered
    }

    private val ownAppMarkers = listOf(
        "포고 개체값 도우미",
        "보관함 · 비교",
        "진화계열 묶기",
        "박사행 복사",
        "박사행 정리",
        "판정 기준선",
        "오버레이 · 인식 옵션",
        "분할화면 스캔 영역"
    )

    /** 분할 창 중 자기 앱 UI가 열린 패널을 포켓몬 GO로 오인하지 않도록 판별한다. */
    fun isOwnAppText(ocrText: String?): Boolean {
        if (ocrText.isNullOrBlank()) return false
        var hits = 0
        for (marker in ownAppMarkers) {
            if (ocrText.contains(marker)) {
                hits++
                if (hits >= 1 && marker == "포고 개체값 도우미") return true
                if (hits >= 2) return true
            }
        }
        return false
    }
}
