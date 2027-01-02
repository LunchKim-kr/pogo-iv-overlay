package com.pogoivoverlay

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * 화면에 적힌 이름(별명일 수 있음)에 기대지 않고 어떤 포켓몬인지 추정한다.
 * (순수 Kotlin, JVM 단위 테스트 가능)
 *
 * 근거를 모두 점수로 더해 비교한다.
 *  1) 조사 말풍선 "이 메가자리(을)를 …": 별명과 상관없이 실제 종 이름이 나온다.
 *  2) "왕자리의 사탕" / "거북왕의 메가 에너지": 진화 계열을 알려 준다. 팀 리더 그림에 일부 가려질 수 있다.
 *  3) CP + 최대 HP + 개체값이 동시에 나올 수 있는 종인지.
 *  4) 타입, 키·몸무게.
 *  5) 이름 칸의 글자: 사용자가 바꿨을 수 있으므로 위 근거와 어긋나면 버린다.
 */
object SpeciesInferer {

    enum class Basis { BUBBLE, CANDY, NAME, STATS }

    data class Evidence(
        val lines: List<String>,
        val cps: List<CpReader.Candidate> = emptyList(),
        val maxHp: Int? = null,
        /** 막대를 확실히 읽지 못했으면 셋 다 null. */
        val atk: Int? = null,
        val def: Int? = null,
        val sta: Int? = null,
        val typeIds: List<String> = emptyList(),
        val sizes: ShowcaseCalculator.SizeReadings = ShowcaseCalculator.SizeReadings(),
        val formHint: String? = null,
        val shadow: Boolean = false,
        /** 기존 이름 매칭 결과(별명에서 나온 것일 수 있다). */
        val nameMatch: PokemonMeta? = null
    )

    data class Result(
        val meta: PokemonMeta,
        /** CP·HP·개체값이 이 종과 맞아떨어진 CP 후보. */
        val cp: Int?,
        val basis: Basis,
        /** false면 '예상'으로 표시하고 사용자에게 확인을 받는다. */
        val certain: Boolean,
        /** 그다음으로 그럴듯한 종(도감 번호가 다른 것만). */
        val alternatives: List<PokemonMeta>
    )

    private class Index(val source: List<PokemonMeta>) {
        val base: List<PokemonMeta> = source.filter { !it.shadow && !it.isMegaOrPrimal }
        val byName: Map<String, List<PokemonMeta>>
        val byFamily: Map<String, List<PokemonMeta>> = base.groupBy { familyOf(it) }
        val byDex: Map<Int, List<PokemonMeta>> = base.groupBy { it.dex }

        init {
            val m = HashMap<String, MutableList<PokemonMeta>>()
            for (p in base) m.getOrPut(key(p.baseKo)) { ArrayList() }.add(p)
            byName = m
        }
    }

    @Volatile private var cached: Index? = null

    private fun index(): Index {
        val all = PokemonDatabase.all
        cached?.let { if (it.source === all) return it }
        return Index(all).also { cached = it }
    }

    private fun familyOf(m: PokemonMeta): String = m.familyId ?: "dex${m.dex}"

    /** 이름 비교용: 글자·숫자만 남긴다('그림자' 같은 수식어는 지우지 않는다). */
    private fun key(raw: String): String =
        raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    // ------------------------------------------------------------ 말풍선

    private val bubbleStartRegex = Regex("^[^가-힣A-Za-z0-9]*이\\s*([가-힣].*)$")
    private val bubbleTailRegex = Regex("[(\\[{]|[을를]|잡은|날과|장소|20\\d\\d")

    /** 말풍선 문장처럼 보이는 줄이면 '이 ' 뒤의 글자. */
    private fun bubbleBody(line: String): String? {
        val body = bubbleStartRegex.find(line.trim())?.groupValues?.get(1) ?: return null
        return body.takeIf { bubbleTailRegex.containsMatchIn(it) }
    }

    fun isBubbleLine(line: String): Boolean = bubbleBody(line) != null

    private fun bubbleHits(lines: List<String>, idx: Index): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        fun put(metas: List<PokemonMeta>?, score: Int) {
            metas?.forEach { out[it.dex] = maxOf(out[it.dex] ?: 0, score) }
        }
        for (line in lines) {
            val body = bubbleBody(line) ?: continue
            val compact = key(body)
            // 가장 긴 이름부터 정확히 맞는 것을 찾는다("리자" 대신 "리자드").
            val exact = (minOf(10, compact.length) downTo 2).firstNotNullOfOrNull { n -> idx.byName[compact.take(n)] }
            if (exact != null) {
                put(exact, 60)
                continue
            }
            // 이름이 끝나는 자리를 알 때만 한 글자 오독을 허용한다.
            val word = key(body.split(Regex("[(\\[{\\s]|[을를]")).first())
            if (word.length >= 3) put(closest(word, idx), 32)
        }
        // 1글자 이름(뮤)은 조사까지 확인해야 한다.
        for (line in lines) {
            val m = Regex("^[^가-힣]*이\\s*뮤\\s*[(\\[]?\\s*[을를]").find(line.trim())
            if (m != null) put(idx.byName["뮤"], 60)
        }
        return out
    }

    /** 한 글자만 다른 이름(길이 3 이상). 후보가 둘 이상이면 모두 돌려준다. */
    private fun closest(word: String, idx: Index): List<PokemonMeta> =
        idx.byName.filter { (name, _) -> name.length == word.length && name.indices.count { name[it] != word[it] } == 1 }
            .values.flatten()

    // ------------------------------------------------------------ 사탕·메가 에너지

    private val megaEnergyRegex = Regex("([가-힣]{2,10})\\s*메가\\s*에")
    private val resourceRegex = Regex("([가-힣A-Za-z0-9:.\\-]{1,10})\\s*의\\s*(사|메가|원시|$)")

    private fun candyHits(lines: List<String>, idx: Index): Map<String, Int> {
        val out = HashMap<String, Int>()
        fun put(metas: List<PokemonMeta>, score: Int) {
            for (m in metas) familyOf(m).let { out[it] = maxOf(out[it] ?: 0, score) }
        }
        for (line in lines) {
            if (isBubbleLine(line)) continue
            // '의' 없이 적히기도 한다: "리자몽 메가 에너지".
            megaEnergyRegex.find(line.trim())?.let { m -> idx.byName[key(m.groupValues[1])]?.let { put(it, 40) } }
            for (m in resourceRegex.findAll(line.trim())) {
                val word = key(m.groupValues[1])
                if (word.isEmpty()) continue
                val labelled = m.groupValues[2].isNotEmpty()
                val exact = idx.byName[word]
                if (exact != null) {
                    put(exact, if (labelled) 40 else 24)
                    continue
                }
                if (!labelled || word.length < 2) continue
                // 왼쪽이 팀 리더에 가려진 경우: "점프의 사탕XL" → 피그점프.
                val tails = idx.byName.filterKeys { it.length > word.length && it.endsWith(word) }.values.flatten()
                if (tails.isNotEmpty()) put(tails, if (tails.map { familyOf(it) }.distinct().size == 1) 30 else 18)
                else if (word.length >= 3) put(closest(word, idx), 26)
            }
        }
        return out
    }

    // ------------------------------------------------------------ 수치

    private class Fit(val score: Int, val cp: Int?, /** null이면 비교할 값이 없었다. */ val matched: Boolean?)

    private fun hpAt(meta: PokemonMeta, sta: Int, idx: Int): Int =
        maxOf(10, floor(IvRankCalculator.CPM[idx] * (meta.baseSta + sta)).toInt())

    private fun fit(meta: PokemonMeta, e: Evidence): Fit {
        val atk = e.atk
        val def = e.def
        val sta = e.sta
        val hp = e.maxHp
        if (e.cps.isEmpty() && hp == null) return Fit(0, null, null)
        val top = e.cps.firstOrNull()

        if (atk == null || def == null || sta == null) {
            // 개체값을 모르면 가능한 범위 안인지만 본다.
            val value = top?.value
            val possible = IvRankCalculator.CPM.indices.any { i ->
                val level = IvRankCalculator.levelForIndex(i)
                (value == null || value in IvRankCalculator.cp(meta, 0, 0, 0, level)..IvRankCalculator.cp(meta, 15, 15, 15, level)) &&
                    (hp == null || hp in hpAt(meta, 0, i)..hpAt(meta, 15, i))
            }
            return if (possible) Fit(if (value != null && hp != null) 8 else 2, null, null)
            else Fit(if (top == null || top.strictPrefix) -25 else -8, null, false)
        }

        val levels = IvRankCalculator.CPM.indices.filter { hp == null || abs(hpAt(meta, sta, it) - hp) <= 1 }
        if (levels.isEmpty()) return Fit(-25, null, false)
        if (top == null) return Fit(4, null, null)
        val possible = levels.map { IvRankCalculator.cp(meta, atk, def, sta, IvRankCalculator.levelForIndex(it)) }
        val match = e.cps.filter { c -> possible.any { abs(it - c.value) <= 1 } }.maxByOrNull { it.score }
        if (match != null) {
            // 여러 숫자 중 낮은 근거의 것만 우연히 맞았을 수 있으므로 1순위와의 차이를 뺀다.
            val penalty = ((top.score - match.score) / 6).coerceIn(0, 20)
            // ±1은 반올림 차이로 인정하되, 딱 맞는 종을 조금 더 믿는다.
            val exact = levels.any { i ->
                (hp == null || hpAt(meta, sta, i) == hp) &&
                    IvRankCalculator.cp(meta, atk, def, sta, IvRankCalculator.levelForIndex(i)) == match.value
            }
            return Fit((if (hp != null) 36 else 16) + (if (exact) 4 else 0) - penalty, match.value, true)
        }
        return Fit(if (top.strictPrefix) -22 else -8, null, false)
    }

    private fun sizeScore(meta: PokemonMeta, sizes: ShowcaseCalculator.SizeReadings): Int {
        fun worst(ratios: List<Double>, sd: Double): Double =
            ratios.minOfOrNull { ((it - 1.0) / sd).let { z -> z * z / 2 } } ?: 0.0
        val h = worst(sizes.heights.map { it / meta.baseHeightM }, 0.2)
        val w = worst(sizes.weights.map { it / meta.baseWeightKg }, 0.4)
        return -(h.coerceAtMost(12.0) + w.coerceAtMost(12.0)).toInt()
    }

    private fun typeScore(meta: PokemonMeta, typeIds: List<String>): Int {
        if (typeIds.isEmpty() || meta.types.isEmpty()) return 0
        val seen = typeIds.toSet()
        val own = meta.types.toSet()
        return when {
            seen == own -> 14
            own.containsAll(seen) -> 3 // 두 번째 타입이 가려졌을 수 있다.
            else -> -14
        }
    }

    // ------------------------------------------------------------ 종합

    private class Scored(val meta: PokemonMeta, val score: Int, val fit: Fit, val basis: Basis, val strong: Boolean)

    fun infer(e: Evidence): Result? {
        val idx = index()
        if (idx.base.isEmpty()) return null
        val bubble = bubbleHits(e.lines, idx)
        val candy = candyHits(e.lines, idx)
        val nameMeta = e.nameMatch
        val nameKey = nameMeta?.let { key(it.baseKo) }
        val nameEn = nameMeta?.let { key(it.en.substringBefore(" (")) }
        val nameExact = nameMeta != null && e.lines.any { line ->
            !isBubbleLine(line) && key(line).let { it.contains(nameKey!!) || (nameEn!!.length >= 3 && it.contains(nameEn)) }
        }

        val pool = LinkedHashMap<String, PokemonMeta>()
        fun add(list: List<PokemonMeta>?) = list?.forEach { pool.putIfAbsent(it.speciesId, it) }
        bubble.keys.forEach { add(idx.byDex[it]) }
        candy.keys.forEach { add(idx.byFamily[it]) }
        nameMeta?.let { add(idx.byDex[it.dex]) }
        val fits = HashMap<String, Fit>()
        if (bubble.isEmpty() && e.maxHp != null && e.atk != null && e.cps.isNotEmpty()) {
            for (m in idx.base) {
                if (!m.defaultForm) continue
                val f = fit(m, e)
                if (f.matched == true) {
                    fits[m.speciesId] = f
                    pool.putIfAbsent(m.speciesId, m)
                }
            }
        }
        if (pool.isEmpty()) return null

        val scored = pool.values.map { m ->
            val f = fits[m.speciesId] ?: fit(m, e)
            val b = bubble[m.dex] ?: 0
            val c = candy[familyOf(m)] ?: 0
            val n = if (nameMeta != null && m.dex == nameMeta.dex) (if (nameExact) 20 else 8) else 0
            val conflict = (if (bubble.isNotEmpty() && b == 0) -40 else 0) + (if (candy.isNotEmpty() && c == 0) -25 else 0)
            val form = (if (m.defaultForm) 2 else 0) +
                (if (e.formHint != null && m.ko.startsWith("${e.formHint} ")) 10 else 0) +
                (if (nameMeta != null && m.speciesId == nameMeta.speciesId && !m.defaultForm) 4 else 0)
            Scored(
                meta = m,
                score = b + c + n + conflict + form + f.score + typeScore(m, e.typeIds) + sizeScore(m, e.sizes),
                fit = f,
                basis = when {
                    b > 0 -> Basis.BUBBLE
                    c > 0 -> Basis.CANDY
                    n > 0 -> Basis.NAME
                    else -> Basis.STATS
                },
                strong = b >= 60 || c >= 30 || (n >= 20 && candy.isEmpty() && bubble.isEmpty())
            )
        }.sortedWith(compareByDescending<Scored> { it.score }.thenBy { if (it.meta.defaultForm) 0 else 1 }.thenBy { it.meta.dex })

        val best = scored.first()
        if (best.score < 5) return null
        val rivals = scored.filter { it.meta.dex != best.meta.dex && it.score >= best.score - 25 }.distinctBy { it.meta.dex }
        val margin = rivals.firstOrNull()?.let { best.score - it.score } ?: Int.MAX_VALUE
        val certain = when {
            !best.strong -> false
            // 말풍선은 게임이 적어 준 이름이므로 CP가 잘못 읽혀도 종은 믿는다.
            best.basis == Basis.BUBBLE -> margin >= 10
            best.fit.matched == false -> false
            // 사탕은 진화 계열까지만 알려 주므로 수치가 맞거나 계열에 하나뿐이어야 한다.
            best.basis == Basis.CANDY -> margin >= 10 && (best.fit.matched == true || rivals.isEmpty())
            // 이름만 맞으면 다른 포켓몬 이름을 별명으로 쓴 것일 수 있다.
            else -> margin >= 10 && best.fit.matched == true
        }
        fun finish(m: PokemonMeta) = if (e.shadow) PokemonDatabase.shadowFormOf(m) ?: m else m
        return Result(
            meta = finish(best.meta),
            cp = best.fit.cp,
            basis = best.basis,
            certain = certain,
            alternatives = rivals.take(3).map { finish(it.meta) }
        )
    }
}
