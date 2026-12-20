package com.pogoivoverlay

import java.util.Collections

/**
 * Exact Pokémon GO CP / Stat Product IV rank calculator.
 *
 * Pure Kotlin (no Android dependencies) so it can be unit-tested on the JVM.
 * CPM values are the GAME_MASTER table used by PvPoke (levels 1.0 - 51.0 in 0.5 steps).
 * League ranks use the standard level 50 cap (the level 51 entry is the Best Buddy boost).
 */
object IvRankCalculator {

    const val MIN_LEVEL = 1.0
    const val MAX_CPM_LEVEL = 51.0
    const val RANK_MAX_LEVEL = 50.0
    const val MAX_RANK = 4096

    /** CPM for level = 1.0 + index * 0.5 (index 0..100). */
    val CPM: DoubleArray = doubleArrayOf(
        0.093999996781349, 0.135137430784308, 0.166397869586944, 0.192650914456886, 0.215732470154762,
        0.236572655026622, 0.255720049142837, 0.273530381100769, 0.290249884128570, 0.306057381335773,
        0.321087598800659, 0.335445032295077, 0.349212676286697, 0.362457748778790, 0.375235587358474,
        0.387592411085168, 0.399567276239395, 0.411193549517250, 0.422500014305114, 0.432926413410414,
        0.443107545375824, 0.453059953871985, 0.462798386812210, 0.472336077786704, 0.481684952974319,
        0.490855810259008, 0.499858438968658, 0.508701756943992, 0.517393946647644, 0.525942508771329,
        0.534354329109191, 0.542635762230353, 0.550792694091796, 0.558830599438087, 0.566754519939422,
        0.574569148039264, 0.582278907299041, 0.589887911977272, 0.597400009632110, 0.604823657502073,
        0.612157285213470, 0.619404110566050, 0.626567125320434, 0.633649181622743, 0.640652954578399,
        0.647580963301656, 0.654435634613037, 0.661219263506722, 0.667934000492096, 0.674581899290818,
        0.681164920330047, 0.687684905887771, 0.694143652915954, 0.700542893277978, 0.706884205341339,
        0.713169102333341, 0.719399094581604, 0.725575616972598, 0.731700003147125, 0.734741011137376,
        0.737769484519958, 0.740785574597326, 0.743789434432983, 0.746781208702482, 0.749761044979095,
        0.752729105305821, 0.755685508251190, 0.758630366519684, 0.761563837528228, 0.764486065255226,
        0.767397165298461, 0.770297273971590, 0.773186504840850, 0.776064945942412, 0.778932750225067,
        0.781790064808426, 0.784636974334716, 0.787473583646825, 0.790300011634826, 0.792803950958807,
        0.795300006866455, 0.797803921486970, 0.800300002098083, 0.802803892322847, 0.805299997329711,
        0.807803863460723, 0.810299992561340, 0.812803834895026, 0.815299987792968, 0.817803806620319,
        0.820299983024597, 0.822803778631297, 0.825299978256225, 0.827803750922782, 0.830299973487854,
        0.832803753381377, 0.835300028324127, 0.837803755931569, 0.840300023555755, 0.842803729034748,
        0.845300018787384
    )

    data class IvRankResult(
        val rank: Int,
        val percentOfBest: Double,
        val level: Double,
        val cp: Int,
        val totalCount: Int = MAX_RANK,
        /** 다음 반레벨(+0.5Lv) 강화 시 CP (최대 레벨이면 null). */
        val nextLevelCp: Int? = null,
        /** 리그 CP 상한선 대비 남는 CP 여백 (cpCap - cp). */
        val cpGap: Int = 0,
        /** 한 단계 아래에서 멈춰 실제 효율이 크게 떨어지는 CP 상한 함정 여부. */
        val isCpCapTrap: Boolean = false,
        /** Lv 50 100% 최대 CP가 리그 상한선 이하/근처인 XL 종 여부. */
        val isXlSpecies: Boolean = false
    )

    private data class SpeciesLeagueKey(val speciesId: String, val cpCap: Int)

    /** Sorted descending stat products (Long bits of the Double values) for all 4096 spreads. */
    private val bestProductsCache = Collections.synchronizedMap(
        object : LinkedHashMap<SpeciesLeagueKey, DoubleArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SpeciesLeagueKey, DoubleArray>?): Boolean =
                size > 48
        }
    )

    private fun levelIndex(level: Double): Int =
        Math.round((level - MIN_LEVEL) * 2.0).toInt().coerceIn(0, CPM.size - 1)

    fun cpmForLevel(level: Double): Double = CPM[levelIndex(level)]

    fun levelForIndex(index: Int): Double = MIN_LEVEL + index * 0.5

    /** Pokémon GO CP formula. */
    fun cp(
        baseAtk: Int, baseDef: Int, baseSta: Int,
        atkIv: Int, defIv: Int, staIv: Int, level: Double
    ): Int {
        val cpm = cpmForLevel(level)
        val raw = (baseAtk + atkIv) *
            Math.sqrt((baseDef + defIv).toDouble()) *
            Math.sqrt((baseSta + staIv).toDouble()) *
            cpm * cpm / 10.0
        return Math.max(10, Math.floor(raw).toInt())
    }

    fun cp(meta: PokemonMeta, atkIv: Int, defIv: Int, staIv: Int, level: Double): Int =
        cp(meta.baseAtk, meta.baseDef, meta.baseSta, atkIv, defIv, staIv, level)

    private data class Spread(val atk: Int, val def: Int, val sta: Int, val levelIdx: Int, val product: Double, val cp: Int)

    private fun bestLevelIndex(baseAtk: Int, baseDef: Int, baseSta: Int, a: Int, d: Int, s: Int, cap: Int, maxIdx: Int): Int {
        // Highest level index with CP <= cap (standard binary search; CP is monotonic in level).
        var lo = 0
        var hi = maxIdx
        if (cp(baseAtk, baseDef, baseSta, a, d, s, levelForIndex(0)) > cap) return 0
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (cp(baseAtk, baseDef, baseSta, a, d, s, levelForIndex(mid)) <= cap) {
                lo = mid
            } else {
                hi = mid - 1
            }
        }
        return lo
    }

    private fun spreadFor(meta: PokemonMeta, a: Int, d: Int, s: Int, cap: Int, maxLevel: Double): Spread {
        val maxIdx = levelIndex(maxLevel)
        val idx = bestLevelIndex(meta.baseAtk, meta.baseDef, meta.baseSta, a, d, s, cap, maxIdx)
        val cpm = CPM[idx]
        val atkStat = cpm * (meta.baseAtk + a)
        val defStat = cpm * (meta.baseDef + d)
        val hp = Math.max(10, Math.floor(cpm * (meta.baseSta + s)).toLong())
        val product = atkStat * defStat * hp.toDouble()
        val cpVal = cp(meta.baseAtk, meta.baseDef, meta.baseSta, a, d, s, levelForIndex(idx))
        return Spread(a, d, s, idx, product, cpVal)
    }

    private fun sortedProducts(meta: PokemonMeta, cpCap: Int, maxLevel: Double): DoubleArray {
        val key = SpeciesLeagueKey(meta.speciesId, cpCap)
        bestProductsCache[key]?.let { return it }
        val products = DoubleArray(MAX_RANK) { i ->
            val a = (i shr 8) and 15
            val d = (i shr 4) and 15
            val s = i and 15
            spreadFor(meta, a, d, s, cpCap, maxLevel).product
        }
        products.sortDescending()
        bestProductsCache[key] = products
        return products
    }

    /**
     * Returns the exact Stat Product rank (1..4096, ties share the best rank) under [cpCap]
     * using the standard level 50 cap. `percentOfBest` is `product / rank1Product * 100`.
     */
    fun rankForCap(
        meta: PokemonMeta,
        atkIv: Int, defIv: Int, staIv: Int,
        cpCap: Int,
        maxLevel: Double = RANK_MAX_LEVEL
    ): IvRankResult {
        val a = atkIv.coerceIn(0, 15)
        val d = defIv.coerceIn(0, 15)
        val s = staIv.coerceIn(0, 15)
        val spread = spreadFor(meta, a, d, s, cpCap, maxLevel)
        val sorted = sortedProducts(meta, cpCap, maxLevel)
        // Count how many spreads have a strictly higher stat product.
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] > spread.product + 1e-6) lo = mid + 1 else hi = mid
        }
        val rank = (lo + 1).coerceIn(1, MAX_RANK)
        val best = sorted[0]
        val pct = if (best > 0.0) spread.product / best * 100.0 else 0.0
        val maxIdx = levelIndex(maxLevel)
        val nextLevelCp = if (spread.levelIdx < maxIdx) {
            cp(meta.baseAtk, meta.baseDef, meta.baseSta, a, d, s, levelForIndex(spread.levelIdx + 1))
        } else {
            null
        }
        val cpGap = if (nextLevelCp != null) (cpCap - spread.cp).coerceAtLeast(0) else 0
        val isXlSpecies = cp(meta.baseAtk, meta.baseDef, meta.baseSta, 15, 15, 15, maxLevel) <= cpCap + 30
        val trapThreshold = if (cpCap <= 1500) 25 else 35
        val isCpCapTrap = nextLevelCp != null && nextLevelCp > cpCap && cpGap >= trapThreshold && pct < 97.5
        return IvRankResult(
            rank = rank,
            percentOfBest = pct,
            level = levelForIndex(spread.levelIdx),
            cp = spread.cp,
            totalCount = MAX_RANK,
            nextLevelCp = nextLevelCp,
            cpGap = cpGap,
            isCpCapTrap = isCpCapTrap,
            isXlSpecies = isXlSpecies
        )
    }

    /** Rank 1 (best) IV spread for a species under [cpCap]. Useful for tests and tips. */
    fun rankOneForCap(meta: PokemonMeta, cpCap: Int, maxLevel: Double = RANK_MAX_LEVEL): IvRankResult {
        var best: Spread? = null
        for (a in 0..15) for (d in 0..15) for (s in 0..15) {
            val sp = spreadFor(meta, a, d, s, cpCap, maxLevel)
            val cur = best
            if (cur == null || sp.product > cur.product) best = sp
        }
        val b = best!!
        return rankForCap(meta, b.atk, b.def, b.sta, cpCap, maxLevel)
    }

    /** Level 50 CP for an IV spread (Master League / power-up reference). */
    fun maxLevelCp(meta: PokemonMeta, atkIv: Int, defIv: Int, staIv: Int, level: Double = RANK_MAX_LEVEL): Int =
        cp(meta, atkIv, defIv, staIv, level)
}
