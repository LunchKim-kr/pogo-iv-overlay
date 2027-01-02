package com.pogoivoverlay

import kotlin.math.abs
import kotlin.math.floor

/**
 * OCR이 읽은 숫자들 중 CP를 고르고, CP·최대 HP·종·IV가 서로 맞는지 확인한다.
 * (순수 Kotlin, JVM 단위 테스트 가능)
 *
 * 처음 나온 숫자를 바로 CP로 확정하지 않고 읽힌 후보를 모두 모아 근거로 순위를 매긴다.
 * 날개 같은 것에 CP가 가려졌을 때만 종·IV·최대 HP로 계산하며([complete]), 그 값은 화면에 계산값이라고 표시한다.
 */
object CpReader {

    /** OCR 한 줄. [top]은 화면 높이 기준 픽셀, [source]는 어느 OCR 패스에서 읽었는지. */
    data class Line(
        val text: String,
        val top: Int?,
        val source: String,
        /** 줄 가운데의 가로 위치(0~1). CP는 항상 화면 가운데에 있다. 모르면 null. */
        val centerX: Float? = null
    )

    data class Candidate(
        val value: Int,
        val score: Int,
        /** 'CP' 글자가 그대로 읽힌 후보인지. */
        val strictPrefix: Boolean,
        val sources: Set<String>,
        /** 이 후보를 읽은 줄들의 원문(화면 위치를 되찾을 때 쓴다). */
        val lineTexts: Set<String>
    )

    enum class Consistency { MATCH, MISMATCH, UNKNOWN }

    private val strictRegex = Regex("(?i)(?:^|[^A-Za-z가-힣])C\\s*P\\s*[:.;,\\-]?\\s*([0-9OolISsB,]{2,6})(?=$|[^0-9A-Za-z])")
    private val nearRegex = Regex("(?i)(?:^|[^A-Za-z0-9가-힣])(?:[CGOD0]\\s*[PpbD])\\s*[:.;,\\-]?\\s*([0-9OolISsB,]{2,6})(?=$|[^0-9A-Za-z])")
    private val cpOnlyRegex = Regex("(?i)C\\s*P\\s*[:.]?\\s*[0-9][0-9,]{1,5}")
    private val clockOrDateRegex = Regex("\\d{4}\\s*[-./년]\\s*\\d{1,2}|\\d{1,2}\\s*:\\s*\\d{2}")
    private val unitRegex = Regex("(?i)HP|\\b(?:5G|4G|LTE|Wi-?Fi)\\b|%|kg|\\d+\\s*/\\s*\\d+|\\d+(?:\\.\\d+)?\\s*m\\b")
    private val numberRegex = Regex("(?<![0-9.,])(?:\\d,\\d{3}|\\d{2,4})(?![0-9.,])")
    /** 'CP'가 통째로 뭉개져 한두 글자만 남은 줄: "04286", "P4286", "(P 812", "ce 1,234". */
    private val brokenPrefixRegex =
        Regex("(?i)^[^0-9A-Za-z가-힣]*(?:[CGOQ0]\\s*[A-Za-z]?|[(\\[{<]\\s*[Pp]|P)\\s*[:.;,\\-]?\\s*([1-9][0-9OolISsB,]{1,5})[^0-9A-Za-z가-힣]*$")
    private val labelOnlyRegex = Regex("(?i)^[^0-9A-Za-z가-힣]*C\\s*P[^0-9A-Za-z가-힣]*$")
    private val hpSlashRegex = Regex("(?i)(?<![0-9.,])(\\d{1,3})\\s*[/|\\\\]\\s*(\\d{1,3})(?![0-9.,%])")
    private val hpPairRegex = Regex("(?<![0-9.,])(\\d{2,3})\\s+(\\d{2,3})(?![0-9.,%])")
    private val hpWordRegex = Regex("(?i)H\\s*P")
    private val validCp = 10..6500
    private val yearRange = 2016..2029

    /**
     * 주변보다 밝은 무채색 획만 검은 글자로 남긴 그림을 만든다.
     * 반짝반짝·스페셜 배경처럼 하늘 자체가 밝으면 고정 밝기 기준으로는 글자와 배경이 한 덩어리가 되기 때문이다.
     */
    fun localContrastText(px: IntArray, w: Int, h: Int): IntArray {
        fun low(c: Int) = minOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
        val sum = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += low(px[y * w + x])
                sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + row
            }
        }
        val rad = maxOf(8, h / 6)
        return IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val x0 = maxOf(0, x - rad)
            val x1 = minOf(w, x + rad + 1)
            val y0 = maxOf(0, y - rad)
            val y1 = minOf(h, y + rad + 1)
            val total = sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0]
            val mean = total / ((x1 - x0) * (y1 - y0))
            val v = low(px[i])
            if (v >= 165 && v >= mean + 22) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }

    /** 줄 전체가 CP 표시뿐인지(진단 그림에 글자를 그대로 남겨도 되는지 확인용). */
    fun isCpOnly(text: String): Boolean = cpOnlyRegex.matches(text.trim())

    private fun cpValue(token: String): Int? =
        VisualFeatureDetector.normalizeCpToken(token)?.takeIf { it in validCp }

    /** 읽힌 CP 후보를 점수 높은 순으로 돌려준다. */
    fun candidates(lines: List<Line>, height: Int): List<Candidate> {
        class Acc {
            var base = Int.MIN_VALUE
            var strict = false
            val sources = LinkedHashSet<String>()
            val texts = LinkedHashSet<String>()
        }

        val found = LinkedHashMap<Int, Acc>()
        fun add(value: Int, base: Int, strict: Boolean, line: Line) {
            val acc = found.getOrPut(value) { Acc() }
            acc.base = maxOf(acc.base, base)
            acc.strict = acc.strict || strict
            acc.sources.add(line.source)
            acc.texts.add(line.text)
        }

        for (line in lines) {
            val top = line.top
            val placement = when {
                top == null || height <= 0 -> 0
                top <= height * 0.24f -> 10
                top <= height * 0.45f -> 0
                // CP는 화면 맨 위에만 있다. 아래쪽 'CP'는 안내 문구나 다른 앱이므로, 여러 번 읽히거나
                // 정합성 가산점을 받아도 맨 위의 단독 숫자를 넘지 못하게 크게 낮춘다.
                else -> -200
            }
            val strict = strictRegex.findAll(line.text).mapNotNull { cpValue(it.groupValues[1]) }.toList()
            if (strict.isNotEmpty()) {
                strict.forEach { add(it, 100 + placement, true, line) }
                continue
            }
            if (clockOrDateRegex.containsMatchIn(line.text) || unitRegex.containsMatchIn(line.text)) continue
            val near = nearRegex.findAll(line.text).mapNotNull { cpValue(it.groupValues[1]) }.toList()
            if (near.isNotEmpty()) {
                near.forEach { add(it, 75 + placement, false, line) }
                continue
            }
            if (top != null && height > 0 && top <= height * 0.24f) {
                val center = line.centerX
                val offCenter = center != null && abs(center - 0.5f) > 0.22f
                if (!offCenter) {
                    val broken = brokenPrefixRegex.find(line.text)?.let { cpValue(it.groupValues[1]) }
                    if (broken != null) {
                        add(broken, 55 + placement, false, line)
                        continue
                    }
                }
                // 작은 'CP'와 큰 숫자가 서로 다른 줄로 나뉘어 읽힌 경우.
                val besideLabel = lines.any {
                    it !== line && it.source == line.source && it.top != null &&
                        abs(it.top - top) <= height * 0.03f && labelOnlyRegex.matches(it.text)
                }
                for (m in numberRegex.findAll(line.text)) {
                    val v = cpValue(m.value) ?: continue
                    val preferred = top <= height * 0.19f && v !in yearRange
                    val value = when {
                        besideLabel && !offCenter -> 80
                        // 배터리·알림 숫자처럼 구석에 있는 숫자.
                        offCenter -> 5
                        preferred -> if (center != null) 45 else 35
                        else -> 15
                    }
                    add(v, value, false, line)
                }
            }
        }
        return found.map { (value, acc) ->
            Candidate(
                value = value,
                score = acc.base + 8 * (acc.sources.size - 1).coerceAtMost(3),
                strictPrefix = acc.strict,
                sources = acc.sources,
                lineTexts = acc.texts
            )
        }.sortedByDescending { it.score }
    }

    /**
     * 종·IV·최대 HP와 정확히 맞는 후보에 가산점을 준 뒤 가장 그럴듯한 후보를 고른다.
     * 가산점은 비슷한 근거의 후보끼리 순서를 가르는 정도로만 준다(우연히 맞는 숫자도 있다).
     */
    fun choose(
        candidates: List<Candidate>,
        meta: PokemonMeta?,
        atk: Int?,
        def: Int?,
        sta: Int?,
        maxHp: Int?
    ): Candidate? {
        if (candidates.isEmpty()) return null
        if (meta == null || atk == null || def == null || sta == null) return candidates.first()
        return candidates.maxByOrNull { c ->
            val bonus = when (check(meta, atk, def, sta, c.value, maxHp)) {
                Consistency.MATCH -> if (maxHp != null) 30 else 15
                else -> 0
            }
            c.score + bonus
        }
    }

    /** 이 종·IV·최대 HP로 나올 수 있는 CP. 대부분 한두 개뿐이다. 메가·원시 폼은 화면 HP가 기본 폼 기준이라 계산하지 않는다. */
    fun possibleCps(meta: PokemonMeta?, atk: Int, def: Int, sta: Int, maxHp: Int?): List<Int> {
        if (meta == null || maxHp == null || meta.isMegaOrPrimal) return emptyList()
        return IvRankCalculator.CPM.indices
            .filter { maxOf(10, floor(IvRankCalculator.CPM[it] * (meta.baseSta + sta)).toInt()) == maxHp }
            .map { IvRankCalculator.cp(meta, atk, def, sta, IvRankCalculator.levelForIndex(it)) }
            .distinct()
    }

    /**
     * 가려진 CP를 [possible]에서 하나로 정할 수 있으면 돌려준다.
     * 'CP'까지 또렷하게 읽은 숫자가 계산값의 일부가 아니면 HP나 막대를 잘못 읽은 것일 수 있으므로 정하지 않는다.
     */
    fun complete(readings: List<Candidate>, possible: List<Int>): Int? {
        fun fits(value: Int, c: Candidate) = value.toString().contains(c.value.toString())
        val clear = readings.filter { it.strictPrefix }
        val left = possible.filter { p -> clear.all { fits(p, it) } }
        if (left.size <= 1) return left.singleOrNull()
        val partial = readings.filter { !it.strictPrefix && it.score >= 45 }
        if (partial.isEmpty()) return null
        return left.filter { p -> partial.any { fits(p, it) } }.singleOrNull()
    }

    /** HP 줄이면 최대 HP와 믿을 만한 정도. "94 / 94 HP"뿐 아니라 빗금이나 'HP'가 빠진 "94 94"도 읽는다. */
    private fun hpIn(line: String): Pair<Int, Int>? {
        fun valid(m: MatchResult): Pair<Int, Boolean>? {
            val cur = m.groupValues[1].toIntOrNull() ?: return null
            val max = m.groupValues[2].toIntOrNull() ?: return null
            return if (max in 10..600 && cur <= max) max to (cur == max) else null
        }
        val hasWord = hpWordRegex.containsMatchIn(line)
        hpSlashRegex.findAll(line).firstNotNullOfOrNull { valid(it) }?.let { (max, full) ->
            if (hasWord) return max to 4
            // 'HP'가 안 읽혔으면 현재 HP와 최대 HP가 같을 때만 믿는다("3 / 20" 같은 진행도 제외).
            if (full) return max to 2
        }
        hpPairRegex.findAll(line).firstNotNullOfOrNull { valid(it) }?.let { (max, full) ->
            if (full) return max to if (hasWord) 3 else 1
        }
        return null
    }

    fun isHpLine(line: String): Boolean = hpIn(line) != null

    /** 최대 HP를 읽는다. 여러 번 읽혔으면 근거가 가장 많은 값. */
    fun parseMaxHp(lines: List<String>): Int? {
        val weights = LinkedHashMap<Int, Int>()
        for (line in lines) {
            val (max, weight) = hpIn(line) ?: continue
            weights[max] = (weights[max] ?: 0) + weight
        }
        return weights.maxByOrNull { it.value }?.key
    }

    /**
     * 이 종과 IV로 [cp](와 [maxHp])가 나오는 레벨이 있는지 확인한다.
     * 반올림 차이를 고려해 ±1을 허용한다. 메가·원시 폼은 화면 HP가 기본 폼 기준이라 판단하지 않는다.
     */
    fun check(meta: PokemonMeta?, atk: Int, def: Int, sta: Int, cp: Int?, maxHp: Int?): Consistency {
        if (meta == null || cp == null || meta.isMegaOrPrimal) return Consistency.UNKNOWN
        for (idx in IvRankCalculator.CPM.indices) {
            val level = IvRankCalculator.levelForIndex(idx)
            if (abs(IvRankCalculator.cp(meta, atk, def, sta, level) - cp) > 1) continue
            if (maxHp == null) return Consistency.MATCH
            val hp = maxOf(10, floor(IvRankCalculator.CPM[idx] * (meta.baseSta + sta)).toInt())
            if (abs(hp - maxHp) <= 1) return Consistency.MATCH
        }
        return Consistency.MISMATCH
    }
}
