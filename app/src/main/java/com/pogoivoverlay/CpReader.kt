package com.pogoivoverlay

import kotlin.math.abs
import kotlin.math.floor

/**
 * OCR이 읽은 숫자들 중 CP를 고르고, CP·최대 HP·종·IV가 서로 맞는지 확인한다.
 * (순수 Kotlin, JVM 단위 테스트 가능)
 *
 * 처음 나온 숫자를 바로 CP로 확정하지 않고 읽힌 후보를 모두 모아 근거로 순위를 매긴다.
 * 화면에서 읽지 않은 숫자를 계산으로 만들어 내지는 않는다.
 */
object CpReader {

    /** OCR 한 줄. [top]은 화면 높이 기준 픽셀, [source]는 어느 OCR 패스에서 읽었는지. */
    data class Line(val text: String, val top: Int?, val source: String)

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
    private val hpRegex = Regex("(?i)(\\d{1,3})\\s*/\\s*(\\d{1,3})(?=\\s*HP|\\D|$)")
    private val validCp = 10..6500
    private val yearRange = 2016..2029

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
                for (m in numberRegex.findAll(line.text)) {
                    val v = cpValue(m.value) ?: continue
                    val preferred = top <= height * 0.19f && v !in yearRange
                    add(v, if (preferred) 35 else 15, false, line)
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

    /** "94 / 94 HP" 형태에서 최대 HP를 읽는다. 여러 번 읽혔으면 가장 자주 나온 값. */
    fun parseMaxHp(lines: List<String>): Int? {
        val counts = LinkedHashMap<Int, Int>()
        for (line in lines) {
            if (!line.contains("HP", ignoreCase = true)) continue
            for (m in hpRegex.findAll(line)) {
                val cur = m.groupValues[1].toIntOrNull() ?: continue
                val max = m.groupValues[2].toIntOrNull() ?: continue
                if (max !in 10..600 || cur > max) continue
                counts[max] = (counts[max] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }?.key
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
