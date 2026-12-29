package com.pogoivoverlay

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 포켓몬 GO 육성 비용(별의모래 · 사탕 · 사탕XL) 계산기 + 게임용 닉네임 생성기.
 * 순수 Kotlin(android.* 의존 없음)으로 JVM 단위 테스트가 가능하다.
 */
object PowerUpCalculator {

    data class Cost(
        val stardust: Int,
        val candy: Int,
        val candyXl: Int
    ) {
        val isZero: Boolean get() = stardust <= 0 && candy <= 0 && candyXl <= 0
    }

    // 레벨 1.0..49.5 -> 다음 반레벨(+0.5) 강화 비용 (일반 기준, index = (level - 1.0) * 2)
    // 총합 Lv 1.0 -> 40.0: 모래 270,000 / 사탕 304
    // 총합 Lv 40.0 -> 50.0: 모래 250,000 / 사탕XL 296
    private val stardustTable: IntArray = IntArray(99) { idx ->
        val fullLv = 1 + idx / 2
        when (fullLv) {
            in 1..2 -> 200
            in 3..4 -> 400
            in 5..6 -> 600
            in 7..8 -> 800
            in 9..10 -> 1000
            in 11..12 -> 1300
            in 13..14 -> 1600
            in 15..16 -> 1900
            in 17..18 -> 2200
            in 19..20 -> 2500
            in 21..22 -> 3000
            in 23..24 -> 3500
            in 25..26 -> 4000
            in 27..28 -> 4500
            in 29..30 -> 5000
            in 31..32 -> 6000
            in 33..34 -> 7000
            in 35..36 -> 8000
            in 37..38 -> 9000
            in 39..40 -> 10000
            in 41..42 -> 11000
            in 43..44 -> 12000
            in 45..46 -> 13000
            in 47..48 -> 14000
            else -> 15000 // Lv 49, 49.5
        }
    }

    private val candyTable: IntArray = IntArray(99) { idx ->
        val fullLv = 1 + idx / 2
        when (fullLv) {
            in 1..10 -> 1
            in 11..20 -> 2
            in 21..25 -> 3
            in 26..30 -> 4
            in 31..32 -> 6
            in 33..34 -> 8
            in 35..36 -> 10
            in 37..38 -> 12
            in 39..39 -> 15
            else -> 0 // Lv 40.0부터는 사탕 대신 사탕XL 사용
        }
    }

    private val candyXlTable: IntArray = IntArray(99) { idx ->
        val fullLv = 1 + idx / 2
        when (fullLv) {
            in 40..41 -> 10
            in 42..43 -> 12
            in 44..45 -> 15
            in 46..47 -> 17
            in 48..49 -> 20
            else -> 0
        }
    }

    // 40.0 -> 40.5는 index 78 (fullLv == 40)이고 사탕 0, 사탕XL 10이 필요.
    // 위 테이블 확인:
    // idx 78 (Lv 40.0): stardust 10000, candy 0, xl 10
    // idx 79 (Lv 40.5): stardust 10000, candy 0, xl 10
    // ...
    // idx 96 (Lv 49.0): stardust 15000, candy 0, xl 20
    // idx 97 (Lv 49.5): stardust 15000, candy 0, xl 20
    // 합산 XL: (10+12+15+17+20)*4 = 74*4 = 296 XL! (정확한 Pokémon GO 공식 값!)

    // 그림자(1.2배) / 정화(0.9배) / 반짝반짝(별의모래 50% 할인) 보정
    private fun adjustStardust(base: Int, isShadow: Boolean, isPurified: Boolean, isLucky: Boolean): Int {
        if (base <= 0) return 0
        var dust = when {
            isShadow -> ceil(base * 1.2).toInt()
            isPurified -> max(1, floor(base * 0.9).toInt())
            else -> base
        }
        if (isLucky) dust = max(1, ceil(dust * 0.5).toInt())
        return dust
    }

    private fun adjustCandy(base: Int, isShadow: Boolean, isPurified: Boolean): Int = when {
        base <= 0 -> 0
        isShadow -> ceil(base * 1.2).toInt()
        isPurified -> max(1, floor(base * 0.9).toInt())
        else -> base
    }

    private fun adjustXl(base: Int, isShadow: Boolean, isPurified: Boolean): Int = when {
        base <= 0 -> 0
        isShadow -> when (base) {
            10 -> 12
            12 -> 15
            15 -> 18
            17 -> 21
            20 -> 24
            else -> ceil(base * 1.2).toInt()
        }
        isPurified -> when (base) {
            10 -> 9
            12 -> 11
            15 -> 14
            17 -> 16
            20 -> 18
            else -> max(1, ceil(base * 0.9).toInt())
        }
        else -> base
    }

    /**
     * 현재 CP와 종족값/IV로부터 포켓몬의 추정 레벨(1.0~51.0, 0.5단위)을 역산한다.
     * 오차가 허용 범위(max(15, currentCp * 3%))를 벗어나면 null 반환.
     */
    fun estimateLevel(
        meta: PokemonMeta?,
        atk: Int,
        def: Int,
        sta: Int,
        currentCp: Int?
    ): Double? {
        if (meta == null || currentCp == null || currentCp < 10) return null
        val a = atk.coerceIn(0, 15)
        val d = def.coerceIn(0, 15)
        val s = sta.coerceIn(0, 15)
        var bestLevel = 1.0
        var bestDiff = Int.MAX_VALUE
        for (idx in 0 until IvRankCalculator.CPM.size) {
            val lv = IvRankCalculator.levelForIndex(idx)
            val cpVal = IvRankCalculator.cp(meta, a, d, s, lv)
            val diff = abs(cpVal - currentCp)
            if (diff < bestDiff) {
                bestDiff = diff
                bestLevel = lv
                if (diff == 0) return lv
            }
        }
        val tolerance = max(15, (currentCp * 0.03).roundToInt())
        return if (bestDiff <= tolerance) bestLevel else null
    }

    /** [fromLevel]에서 [toLevel]까지 강화하는 데 필요한 총 비용(0.5레벨 단위 누적). */
    fun costBetween(
        fromLevel: Double,
        toLevel: Double,
        isShadow: Boolean = false,
        isPurified: Boolean = false,
        isLucky: Boolean = false
    ): Cost {
        val start = fromLevel.coerceIn(1.0, 50.0)
        val end = toLevel.coerceIn(1.0, 50.0)
        if (end <= start) return Cost(0, 0, 0)
        val startIdx = ((start - 1.0) * 2.0).roundToInt().coerceIn(0, stardustTable.size)
        val endIdx = ((end - 1.0) * 2.0).roundToInt().coerceIn(0, stardustTable.size)
        var dust = 0
        var candy = 0
        var xl = 0
        for (idx in startIdx until endIdx) {
            dust += adjustStardust(stardustTable[idx], isShadow, isPurified, isLucky)
            candy += adjustCandy(candyTable[idx], isShadow, isPurified)
            xl += adjustXl(candyXlTable[idx], isShadow, isPurified)
        }
        return Cost(dust, candy, xl)
    }

    fun formatStardust(stardust: Int): String = when {
        stardust >= 10000 -> {
            val man = stardust / 10000.0
            if (abs(man - man.roundToInt()) < 0.05) "${man.roundToInt()}만"
            else String.format(Locale.US, "%.1f만", man)
        }
        stardust >= 1000 -> String.format(Locale.US, "%,d", stardust)
        else -> stardust.toString()
    }

    fun formatCostCompact(cost: Cost): String {
        if (cost.isZero) return "강화 완료"
        return buildString {
            append("모래 ").append(formatStardust(cost.stardust))
            if (cost.candy > 0) append(" · 사탕 ").append(cost.candy)
            if (cost.candyXl > 0) append(" · XL ").append(cost.candyXl)
        }
    }

    // ------------------------------------------------------------ nickname builder

    private val circledDigits = arrayOf(
        "⓪", "①", "②", "③", "④", "⑤", "⑥", "⑦",
        "⑧", "⑨", "⑩", "⑪", "⑫", "⑬", "⑭", "⑮"
    )

    fun circled(value: Int): String = circledDigits[value.coerceIn(0, 15)]

    /**
     * 포켓몬 GO 닉네임(최대 12자)용 문자열 생성.
     * - PvP 추천(슈퍼/하이퍼 순위 존재): `마릴리#31슈`
     * - 일반/레이드/100%: `망나뇽98⑮⑭⑮`
     * - 이로치(`★`), 그림자(`그림` 대신 `†`), 거다이(`G`) 선택 표시
     */
    fun buildNickname(
        baseName: String,
        atk: Int,
        def: Int,
        sta: Int,
        pvpRank: Int? = null,
        pvpLeagueShort: String? = null,
        isShiny: Boolean = false,
        isShadow: Boolean = false,
        isGigantamax: Boolean = false,
        isLucky: Boolean = false,
        maxLength: Int = 12
    ): String {
        val cleanName = baseName
            .replace("그림자 ", "")
            .replace("알로라 ", "알")
            .replace("가라르 ", "가")
            .replace("히스이 ", "히")
            .replace("팔데아 ", "팔")
            .replace("메가 ", "")
            .trim()
        val ivTotal = atk.coerceIn(0, 15) + def.coerceIn(0, 15) + sta.coerceIn(0, 15)
        val ivInt = (ivTotal / 45.0 * 100.0).roundToInt()
        val suffix = buildString {
            if (pvpRank != null && !pvpLeagueShort.isNullOrBlank()) {
                append("#").append(pvpRank).append(pvpLeagueShort.take(1))
            } else {
                append(if (ivInt == 100) "100" else ivInt.toString())
                append(circled(atk)).append(circled(def)).append(circled(sta))
            }
            if (isGigantamax) append("G")
            if (isShadow) append("S")
            if (isLucky) append("L")
            if (isShiny) append("★")
        }
        val availableForName = (maxLength - suffix.length).coerceAtLeast(1)
        val shortName = if (cleanName.length > availableForName) {
            cleanName.take(availableForName)
        } else {
            cleanName
        }
        return (shortName + suffix).take(maxLength)
    }
}
