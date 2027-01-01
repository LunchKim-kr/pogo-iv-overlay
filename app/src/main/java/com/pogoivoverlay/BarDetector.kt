package com.pogoivoverlay

/**
 * Pure pixel-based detector for the three appraisal IV bars (Attack / Defense / Stamina).
 *
 * Works on ARGB_8888 pixels (0xAARRGGBB) that are already downscaled to ~540-600 px wide.
 * It has no Android framework dependencies so it can be unit-tested on the JVM.
 *
 * Primary strategy (current Pokémon GO appraisal UI):
 *  - The appraisal chart sits in a white card in the lower half of the screen.
 *  - Each of the three bars is a full-width track split into 3 chunks x 5 cells.
 *  - Filled cells are orange/gold (#EE9A23 / #F3A530); a stat with IV 15 turns the
 *    whole bar coral-pink/red (#E16472 / #DE596A); unfilled cells stay gray.
 *  - We find long horizontal bar-body runs flanked by pure card white, group them into
 *    three aligned bands, then sample 3x3 color averages at the 15 cell centers.
 *
 * Fallback strategy (dark card / older UI):
 *  - Looks for orange/pink filled runs and extrapolates the full bar width from the
 *    adjacent gray track, then derives IV = round(fillLength / fullLength * 15).
 */
object BarDetector {

    data class Result(
        val atk: Int,
        val def: Int,
        val sta: Int,
        val detected: Boolean,
        val barsFound: Int,
        val method: String,
        /**
         * 막대 위치를 찾은 것([detected])과 별개로 값을 믿어도 되는지.
         * false면 값은 추정치일 뿐이므로 사용자가 확인하기 전에는 저장하지 않는다.
         */
        val confident: Boolean = false,
        /** 막대 세 줄을 감싸는 영역(화면 대비 0~1). 분할화면 검증과 진단에 쓴다. */
        val bounds: Bounds? = null,
        /** 진단용: 막대마다 15칸의 평균색(0xRRGGBB). */
        val cellColors: List<IntArray> = emptyList()
    )

    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** 막대 한 줄의 판정 결과. */
    data class CellFit(val iv: Int, val confident: Boolean)

    private data class RowSpan(val y: Int, val left: Int, val right: Int)
    private data class Band(
        val centerY: Float,
        val minY: Int,
        val maxY: Int,
        val left: Int,
        val right: Int
    )
    private data class FillRow(val y: Int, val left: Int, val right: Int, val pink: Boolean)
    private data class FillBand(
        val centerY: Float,
        val minY: Int,
        val maxY: Int,
        val left: Int,
        val right: Int,
        val pink: Boolean
    )

    fun detect(pixels: IntArray, width: Int, height: Int): Result {
        if (width < 50 || height < 50 || pixels.size < width * height) {
            return Result(0, 0, 0, false, 0, "none")
        }
        val white = detectWhiteCardBars(pixels, width, height)
        if (white != null && white.confident) return white
        // 블루라이트 필터·저조도로 카드 흰색이 어둡거나 노랗게 변하면 색을 되돌려 다시 본다.
        val balanced = whiteBalanced(pixels, width, height)?.let { detectWhiteCardBars(it, width, height) }
        if (balanced != null && (white == null || balanced.confident)) return balanced
        if (white != null) return white
        val dark = detectDarkCardBars(pixels, width, height)
        if (dark != null) return dark
        return Result(0, 0, 0, false, 0, "none")
    }

    // ---------------------------------------------------------------- colors

    private fun red(c: Int): Int = (c shr 16) and 0xFF
    private fun green(c: Int): Int = (c shr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF
    private fun alpha(c: Int): Int = (c ushr 24) and 0xFF

    private fun isPureCardWhite(c: Int): Boolean {
        if (alpha(c) < 200) return false
        return red(c) >= 242 && green(c) >= 242 && blue(c) >= 242
    }

    /** Any pixel belonging to a bar (orange, pink or gray track) rather than white card. */
    private fun isBarBodyPixel(c: Int): Boolean {
        if (alpha(c) < 200) return false
        val r = red(c)
        val g = green(c)
        val b = blue(c)
        if (r >= 242 && g >= 242 && b >= 242) return false
        val minC = minOf(r, g, b)
        val maxC = maxOf(r, g, b)
        return minC <= 240 && maxC >= 170 && (r + g + b) >= 270
    }

    /** Pure white card or the tiny anti-aliased gap at the 1/3 and 2/3 chunk dividers. */
    private fun isDividerOrWhite(c: Int): Boolean {
        val r = red(c)
        val g = green(c)
        val b = blue(c)
        return r >= 232 && g >= 214 && b >= 204
    }

    private fun isFillColor(c: Int): Boolean {
        if (alpha(c) < 150) return false
        val r = red(c)
        val g = green(c)
        val b = blue(c)
        if (r >= 200 && g in 105..205 && b <= 100 && (r - b) >= 120) return true
        if (r >= 185 && g in 50..140 && b in 60..150 && (r - g) >= 65 && kotlin.math.abs(g - b) <= 48) return true
        return colorDist(r, g, b, 238, 154, 35) <= 70 ||
            colorDist(r, g, b, 243, 165, 48) <= 70 ||
            colorDist(r, g, b, 225, 100, 114) <= 60 ||
            colorDist(r, g, b, 222, 89, 106) <= 60
    }

    private fun isPinkColor(c: Int): Boolean {
        if (alpha(c) < 150) return false
        val r = red(c)
        val g = green(c)
        val b = blue(c)
        if (colorDist(r, g, b, 225, 100, 114) <= 60) return true
        if (colorDist(r, g, b, 222, 89, 106) <= 60) return true
        return r >= 185 && g in 50..140 && b >= 70 && b <= 155 && (r - g) >= 75
    }

    private fun colorDist(r: Int, g: Int, b: Int, tr: Int, tg: Int, tb: Int): Int {
        val dr = r - tr
        val dg = g - tg
        val db = b - tb
        return Math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    private fun luminance(c: Int): Int = (red(c) * 299 + green(c) * 587 + blue(c) * 114) / 1000

    // ---------------------------------------------------------- white balance

    private const val CARD_WHITE = 247

    /**
     * 화면 아래쪽에서 가장 밝은 넓은 단색(평가 카드)을 찾아 그 색이 흰색이 되도록 보정한다.
     * 카드 판정·막대 판정·분할선 판정이 모두 같은 기준을 쓰게 하려고 픽셀 자체를 바꾼다.
     * 카드가 이미 충분히 희거나 기준으로 쓸 색이 없으면 null.
     */
    private fun whiteBalanced(pixels: IntArray, width: Int, height: Int): IntArray? {
        val y0 = (height * 0.40f).toInt()
        val y1 = (height * 0.95f).toInt().coerceAtMost(height)
        val hist = IntArray(256)
        var total = 0
        fun eligible(c: Int): Boolean {
            val mx = maxOf(red(c), green(c), blue(c))
            val mn = minOf(red(c), green(c), blue(c))
            return mx >= 175 && mn >= 110 && mx - mn <= 110 && red(c) >= blue(c) - 12
        }
        for (y in y0 until y1 step 2) {
            for (x in 0 until width step 2) {
                val c = pixels[y * width + x]
                total++
                if (eligible(c)) hist[luminance(c)]++
            }
        }
        if (total == 0) return null
        var peak = -1
        for (l in 251 downTo 150) {
            var sum = 0
            for (d in -4..4) sum += hist[l + d]
            if (sum >= total * 0.15f) {
                peak = l
                break
            }
        }
        if (peak < 0) return null
        // 밝은 쪽부터 찾으므로 첫 창은 봉우리의 윗자락일 수 있다. 가까운 최빈값으로 맞춘다.
        peak = (maxOf(0, peak - 8)..minOf(255, peak + 4)).maxByOrNull { hist[it] } ?: peak

        var sr = 0L
        var sg = 0L
        var sb = 0L
        var n = 0L
        for (y in y0 until y1 step 2) {
            for (x in 0 until width step 2) {
                val c = pixels[y * width + x]
                if (!eligible(c) || kotlin.math.abs(luminance(c) - peak) > 4) continue
                sr += red(c)
                sg += green(c)
                sb += blue(c)
                n++
            }
        }
        if (n == 0L) return null
        val wr = (sr / n).toInt().coerceAtLeast(1)
        val wg = (sg / n).toInt().coerceAtLeast(1)
        val wb = (sb / n).toInt().coerceAtLeast(1)
        if (minOf(wr, wg, wb) >= 245) return null
        val lutR = IntArray(256) { (it * CARD_WHITE / wr).coerceAtMost(255) }
        val lutG = IntArray(256) { (it * CARD_WHITE / wg).coerceAtMost(255) }
        val lutB = IntArray(256) { (it * CARD_WHITE / wb).coerceAtMost(255) }
        return IntArray(width * height) { i ->
            val c = pixels[i]
            (c and 0xFF000000.toInt()) or (lutR[red(c)] shl 16) or (lutG[green(c)] shl 8) or lutB[blue(c)]
        }
    }

    // ------------------------------------------------- primary: white card UI

    private fun detectWhiteCardBars(pixels: IntArray, width: Int, height: Int): Result? {
        val scanYMin = (height * 0.30f).toInt().coerceAtLeast(0)
        val scanYMax = (height * 0.97f).toInt().coerceAtMost(height - 1)
        val scanXMin = (width * 0.02f).toInt().coerceAtLeast(0)
        val scanXMax = (width * 0.92f).toInt().coerceAtMost(width - 1)
        val maxDividerGap = maxOf(6, Math.round(width * 0.026f))
        val whitePadOffset = maxOf(5, Math.round(width * 0.016f))
        val minSpan = width * 0.16f
        val maxSpan = width * 0.85f

        val rows = ArrayList<RowSpan>()

        for (y in scanYMin..scanYMax) {
            val base = y * width
            var inRun = false
            var runStart = 0
            var lastBarX = 0
            var gap = 0
            var bodyCnt = 0
            var best: RowSpan? = null

            fun finalizeRun() {
                val span = lastBarX - runStart
                if (span >= minSpan && span <= maxSpan && bodyCnt >= span * 0.78f) {
                    val lx = runStart - whitePadOffset
                    val rx = lastBarX + whitePadOffset
                    if (lx >= 0 && rx < width &&
                        isPureCardWhite(pixels[base + lx]) &&
                        isPureCardWhite(pixels[base + rx])
                    ) {
                        val cand = RowSpan(y, runStart, lastBarX)
                        if (best == null || cand.right - cand.left > best!!.right - best!!.left) {
                            best = cand
                        }
                    }
                }
            }

            for (x in scanXMin..scanXMax) {
                val c = pixels[base + x]
                if (isBarBodyPixel(c)) {
                    if (!inRun) {
                        inRun = true
                        runStart = x
                        bodyCnt = 0
                    }
                    lastBarX = x
                    gap = 0
                    bodyCnt++
                } else if (inRun && isDividerOrWhite(c) && gap < maxDividerGap) {
                    gap++
                } else if (inRun) {
                    finalizeRun()
                    inRun = false
                }
            }
            if (inRun) finalizeRun()
            best?.let { rows.add(it) }
        }

        if (rows.size < 3) return null

        // Group adjacent rows into bar bands
        val bands = ArrayList<Band>()
        var i = 0
        val alignTol = maxOf(8, Math.round(width * 0.03f))
        while (i < rows.size) {
            var j = i
            while (j + 1 < rows.size &&
                rows[j + 1].y - rows[j].y <= 3 &&
                kotlin.math.abs(rows[j + 1].left - rows[i].left) <= alignTol
            ) {
                j++
            }
            val slice = rows.subList(i, j + 1)
            val minBarH = maxOf(3, Math.round(height * 0.004f))
            val maxBarH = maxOf(24, Math.round(height * 0.055f))
            if (slice.size in minBarH..maxBarH) {
                val from = ((slice.size - 1) * 0.2f).toInt().coerceIn(0, slice.size - 1)
                val to = kotlin.math.ceil(slice.size * 0.8f).toInt().coerceIn(from + 1, slice.size)
                val mid = slice.subList(from, to)
                val lefts = mid.map { it.left }.sorted()
                val rights = mid.map { it.right }.sorted()
                bands.add(
                    Band(
                        centerY = (slice.first().y + slice.last().y) / 2f,
                        minY = slice.first().y,
                        maxY = slice.last().y,
                        left = lefts[lefts.size / 2],
                        right = rights[rights.size / 2]
                    )
                )
            }
            i = j + 1
        }
        if (bands.size < 3) return null

        // Find the best aligned triplet (top -> Attack, middle -> Defense, bottom -> Stamina)
        var bestTriplet: Triple<Band, Band, Band>? = null
        var bestScore = -1e9f
        val maxAlign = maxOf(12, Math.round(width * 0.03f))
        val minGapY = height * 0.02f
        val maxGapY = height * 0.22f

        for (a in 0 until bands.size - 2) {
            for (b in a + 1 until bands.size - 1) {
                for (c in b + 1 until bands.size) {
                    val b1 = bands[a]
                    val b2 = bands[b]
                    val b3 = bands[c]
                    val leftDiff = maxOf(
                        kotlin.math.abs(b1.left - b2.left),
                        kotlin.math.abs(b2.left - b3.left),
                        kotlin.math.abs(b1.left - b3.left)
                    )
                    val rightDiff = maxOf(
                        kotlin.math.abs(b1.right - b2.right),
                        kotlin.math.abs(b2.right - b3.right),
                        kotlin.math.abs(b1.right - b3.right)
                    )
                    if (leftDiff > maxAlign || rightDiff > maxAlign) continue
                    val dy1 = b2.centerY - b1.centerY
                    val dy2 = b3.centerY - b2.centerY
                    if (dy1 < minGapY || dy1 > maxGapY) continue
                    if (dy2 < minGapY || dy2 > maxGapY) continue
                    if (kotlin.math.abs(dy1 - dy2) > maxOf(8f, dy1 * 0.25f)) continue
                    val score = 1000f - (leftDiff + rightDiff) * 8f - kotlin.math.abs(dy1 - dy2) * 10f
                    if (score > bestScore) {
                        bestScore = score
                        bestTriplet = Triple(b1, b2, b3)
                    }
                }
            }
        }

        val triplet = bestTriplet ?: return null
        val (atkBand, defBand, staBand) = triplet

        val sharedLeft = listOf(atkBand.left, defBand.left, staBand.left).sorted()[1]
        val sharedRight = listOf(atkBand.right, defBand.right, staBand.right).sorted()[1]
        val barW = maxOf(15f, (sharedRight - sharedLeft).toFloat())
        val divPad = barW * 0.015f
        val segments = arrayOf(
            Pair(sharedLeft.toFloat(), sharedLeft + barW / 3f - divPad),
            Pair(sharedLeft + barW / 3f + divPad, sharedLeft + 2f * barW / 3f - divPad),
            Pair(sharedLeft + 2f * barW / 3f + divPad, sharedRight.toFloat())
        )

        val atk = measureWhiteCardBand(pixels, width, height, atkBand, segments)
        val def = measureWhiteCardBand(pixels, width, height, defBand, segments)
        val sta = measureWhiteCardBand(pixels, width, height, staBand, segments)
        val fits = listOf(atk, def, sta).map { it.first }
        // 세 막대가 모두 빈 경우는 진짜 0%보다 막대가 차오르기 전 화면일 가능성이 훨씬 높다.
        val allEmpty = fits.all { it.iv == 0 }
        return Result(
            atk = fits[0].iv,
            def = fits[1].iv,
            sta = fits[2].iv,
            detected = true,
            barsFound = 3,
            method = "whitecard",
            confident = fits.all { it.confident } && !allEmpty,
            bounds = Bounds(
                left = sharedLeft.toFloat() / width,
                top = atkBand.minY.toFloat() / height,
                right = sharedRight.toFloat() / width,
                bottom = staBand.maxY.toFloat() / height
            ),
            cellColors = listOf(atk.second, def.second, sta.second)
        )
    }

    /**
     * 15칸의 채움 여부에 "앞에서 k칸 채움, 나머지 비움" 모양을 맞춰 IV를 정한다.
     * 가장 먼 채워진 칸을 그대로 쓰면 잡음 한 칸에도 값이 튀므로 어긋난 칸 수가 최소인 k를 고른다.
     * 어긋난 칸이 2개 이상이거나, 최소인 k가 여럿이거나, 분홍색(15 전용)과 k가 모순되면 미확정이다.
     */
    internal fun fitCells(filled: BooleanArray, pink: BooleanArray): CellFit {
        val n = filled.size
        var bestK = 0
        var bestCost = Int.MAX_VALUE
        var ties = 0
        for (k in 0..n) {
            var cost = 0
            for (i in 0 until n) if (filled[i] != (i < k)) cost++
            when {
                cost < bestCost -> {
                    bestCost = cost
                    bestK = k
                    ties = 1
                }
                cost == bestCost -> ties++
            }
        }
        val pinkCells = pink.count { it }
        // 분홍색은 15에서만 쓰인다. 끝 칸이 둥근 모서리에 걸려 비어 보여도 15로 본다.
        if (pinkCells >= 12 && bestK >= n - 2) return CellFit(15, confident = bestCost <= 1)
        if (pinkCells >= 10) return CellFit(15, confident = false)
        if (bestK >= n) return CellFit(15, confident = false)
        return CellFit(bestK, confident = bestCost <= 1 && ties == 1 && pinkCells <= 2)
    }

    private fun measureWhiteCardBand(
        pixels: IntArray,
        width: Int,
        height: Int,
        band: Band,
        segments: Array<Pair<Float, Float>>
    ): Pair<CellFit, IntArray> {
        val cy = Math.round(band.centerY).coerceIn(1, height - 2)
        val filled = BooleanArray(15)
        val pink = BooleanArray(15)
        val colors = IntArray(15)

        for (sIdx in 0 until 3) {
            val segL = segments[sIdx].first
            val segR = segments[sIdx].second
            for (k in 0 until 5) {
                val sx = Math.round(segL + ((k + 0.5f) / 5f) * (segR - segL)).coerceIn(1, width - 2)
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var samples = 0
                for (dy in -1..1) {
                    val py = (cy + dy).coerceIn(0, height - 1)
                    for (dx in -1..1) {
                        val px = (sx + dx).coerceIn(0, width - 1)
                        val c = pixels[py * width + px]
                        if (alpha(c) < 150) continue
                        sumR += red(c)
                        sumG += green(c)
                        sumB += blue(c)
                        samples++
                    }
                }
                if (samples == 0) continue
                val avgR = sumR.toFloat() / samples
                val avgG = sumG.toFloat() / samples
                val avgB = sumB.toFloat() / samples
                val cell = sIdx * 5 + k
                colors[cell] = (avgR.toInt() shl 16) or (avgG.toInt() shl 8) or avgB.toInt()
                val chroma = avgR - minOf(avgG, avgB)
                filled[cell] = chroma >= 32f
                // 주황은 G가 B보다 100 이상 크고 분홍은 거의 같다. 밝기(B 절대값)보다 이 차이가 안정적이다.
                pink[cell] = filled[cell] && avgR >= 170f &&
                    (avgR - avgG) >= 45f && kotlin.math.abs(avgG - avgB) <= 45f
            }
        }
        return fitCells(filled, pink) to colors
    }

    // ----------------------------------------- fallback: dark card / old UI

    private fun detectDarkCardBars(pixels: IntArray, width: Int, height: Int): Result? {
        val scanTop = (height * 0.35f).toInt().coerceAtLeast(0)
        val scanBottom = (height * 0.97f).toInt().coerceAtMost(height - 1)
        val maxGap = maxOf(2, Math.round(width * 0.012f))
        val minFillLen = maxOf(6, Math.round(width * 0.02f))
        val xStart = (width * 0.02f).toInt().coerceAtLeast(0)
        val xEnd = (width * 0.95f).toInt().coerceAtMost(width - 1)

        val rows = ArrayList<FillRow>()
        for (y in scanTop..scanBottom) {
            val base = y * width
            var bestLeft = -1
            var bestRight = -1
            var bestPink = false
            var bestLen = 0
            var x = xStart
            while (x <= xEnd) {
                if (!isFillColor(pixels[base + x])) {
                    x++
                    continue
                }
                val start = x
                var last = x
                var gap = 0
                var pinks = 0
                var fills = 0
                var k = x
                while (k <= xEnd) {
                    val c = pixels[base + k]
                    if (isFillColor(c)) {
                        last = k
                        gap = 0
                        fills++
                        if (isPinkColor(c)) pinks++
                    } else {
                        gap++
                        if (gap > maxGap) break
                    }
                    k++
                }
                val len = last - start
                if (len >= minFillLen && len > bestLen && fills > 0) {
                    bestLen = len
                    bestLeft = start
                    bestRight = last
                    bestPink = pinks * 2 >= fills
                }
                x = if (k > start) k + 1 else start + 1
            }
            if (bestLeft >= 0) rows.add(FillRow(y, bestLeft, bestRight, bestPink))
        }
        if (rows.size < 3) return null

        val fillBands = ArrayList<FillBand>()
        var i = 0
        val leftTol = maxOf(8, Math.round(width * 0.03f))
        val rightTol = maxOf(10, Math.round(width * 0.06f))
        while (i < rows.size) {
            var j = i
            while (j + 1 < rows.size &&
                rows[j + 1].y - rows[j].y <= 2 &&
                kotlin.math.abs(rows[j + 1].left - rows[i].left) <= leftTol &&
                kotlin.math.abs(rows[j + 1].right - rows[i].right) <= rightTol
            ) {
                j++
            }
            val slice = rows.subList(i, j + 1)
            val minBandH = maxOf(2, Math.round(height * 0.002f))
            val maxBandH = maxOf(24, Math.round(height * 0.05f))
            if (slice.size in minBandH..maxBandH) {
                val left = slice.map { it.left }.sorted()[slice.size / 2]
                val right = slice.map { it.right }.sorted()[slice.size / 2]
                val bandH = slice.size
                if (right - left >= bandH * 2) {
                    val pink = slice.count { it.pink } * 2 > slice.size
                    fillBands.add(
                        FillBand(
                            centerY = (slice.first().y + slice.last().y) / 2f,
                            minY = slice.first().y,
                            maxY = slice.last().y,
                            left = left,
                            right = right,
                            pink = pink
                        )
                    )
                }
            }
            i = j + 1
        }
        if (fillBands.size < 3) return null

        var bestTriplet: Triple<FillBand, FillBand, FillBand>? = null
        var bestScore = -1e9f
        val maxAlign = maxOf(12, Math.round(width * 0.05f))
        val minGapY = height * 0.02f
        val maxGapY = height * 0.22f
        for (a in 0 until fillBands.size - 2) {
            for (b in a + 1 until fillBands.size - 1) {
                for (c in b + 1 until fillBands.size) {
                    val b1 = fillBands[a]
                    val b2 = fillBands[b]
                    val b3 = fillBands[c]
                    val leftDiff = maxOf(
                        kotlin.math.abs(b1.left - b2.left),
                        kotlin.math.abs(b2.left - b3.left),
                        kotlin.math.abs(b1.left - b3.left)
                    )
                    if (leftDiff > maxAlign) continue
                    val dy1 = b2.centerY - b1.centerY
                    val dy2 = b3.centerY - b2.centerY
                    if (dy1 < minGapY || dy1 > maxGapY) continue
                    if (dy2 < minGapY || dy2 > maxGapY) continue
                    if (kotlin.math.abs(dy1 - dy2) > maxOf(8f, dy1 * 0.3f)) continue
                    val score = 1000f - leftDiff * 8f - kotlin.math.abs(dy1 - dy2) * 10f
                    if (score > bestScore) {
                        bestScore = score
                        bestTriplet = Triple(b1, b2, b3)
                    }
                }
            }
        }
        val triplet = bestTriplet ?: return null
        val bands = listOf(triplet.first, triplet.second, triplet.third)

        // Determine the full bar width from the gray track when visible.
        var fullWidth = 0
        val trackEnds = ArrayList<Int>()
        for (band in bands) {
            val cy = Math.round(band.centerY).coerceIn(0, height - 1)
            val base = cy * width
            val bgX = (band.left - maxOf(8, Math.round(width * 0.05f))).coerceIn(0, width - 1)
            val bgLum = luminance(pixels[base + bgX])
            var trackLeft = band.left
            var xl = band.left - 1
            var guard = 0
            while (xl >= 0 && guard < width / 2) {
                if (!isTrackLike(pixels[base + xl], bgLum)) break
                trackLeft = xl
                xl--
                guard++
            }
            var trackRight = band.right
            var xr = band.right + 1
            guard = 0
            while (xr < width && guard < width / 2) {
                if (!isTrackLike(pixels[base + xr], bgLum)) break
                trackRight = xr
                xr++
                guard++
            }
            val w = trackRight - trackLeft + 1
            trackEnds.add(w)
            if (w > fullWidth) fullWidth = w
        }

        val maxFill = bands.maxOf { it.right - it.left + 1 }
        val trackFound = fullWidth > maxFill && fullWidth <= width * 0.85f
        if (fullWidth < maxFill || fullWidth > width * 0.85f) {
            // No usable track found - assume a typical bar width.
            fullWidth = maxOf(maxFill, Math.round(width * 0.34f))
        }
        fullWidth = fullWidth.coerceAtLeast(1)

        fun measure(band: FillBand): Int {
            if (band.pink) return 15
            val fillLen = (band.right - band.left + 1).toFloat()
            val ratio = fillLen / fullWidth.toFloat()
            return Math.round(ratio * 15f).coerceIn(0, 15)
        }

        return Result(
            atk = measure(bands[0]),
            def = measure(bands[1]),
            sta = measure(bands[2]),
            detected = true,
            barsFound = 3,
            method = "darkcard",
            // 막대 전체 길이를 실제로 재지 못하고 추정했다면 값을 믿을 수 없다.
            confident = trackFound || bands.all { it.pink },
            bounds = Bounds(
                left = bands.minOf { it.left }.toFloat() / width,
                top = bands[0].minY.toFloat() / height,
                right = ((bands.minOf { it.left } + fullWidth).toFloat() / width).coerceAtMost(1f),
                bottom = bands[2].maxY.toFloat() / height
            )
        )
    }

    private fun isTrackLike(c: Int, bgLum: Int): Boolean {
        if (alpha(c) < 150) return false
        val r = red(c)
        val g = green(c)
        val b = blue(c)
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        if (maxC - minC > 45) return false
        val lum = luminance(c)
        return lum >= 55 && lum <= 235 && lum > bgLum + 12
    }
}
