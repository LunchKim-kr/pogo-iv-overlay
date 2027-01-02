package com.pogoivoverlay

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 포켓몬 GO '쇼케이스(Showcase)' 예상 점수 계산기.
 *
 * 게임에서 쓰는 표준식:
 *  - 키 점수   = 800 × (개체 키 / 종 기준 키)
 *  - 몸무게 점수 = 150 × (개체 몸무게 / 종 기준 몸무게)
 *  - 개체값 점수 = 50 × (공+방+체 / 45)
 *  - XXL 보너스 = 178 (XXL일 때만)
 *  - 총점 = 키 + 몸무게 + 개체값 + XXL 보너스
 *
 * 순수 Kotlin이라 기기 없이 JVM 단위 테스트할 수 있다.
 */
object ShowcaseCalculator {

    const val HEIGHT_WEIGHT = 800.0
    const val WEIGHT_WEIGHT = 150.0
    const val IV_WEIGHT = 50.0
    const val XXL_BONUS = 178.0

    const val TAG_XXS = "XXS"
    const val TAG_XS = "XS"
    const val TAG_XL = "XL"
    const val TAG_XXL = "XXL"

    val SIZE_TAGS = listOf(TAG_XXL, TAG_XL, TAG_XS, TAG_XXS)

    /** 인식한 키/몸무게/사이즈 태그와 종 기준값으로 계산한 결과. */
    data class Breakdown(
        val total: Double,
        val heightScore: Double,
        val weightScore: Double,
        val ivScore: Double,
        val sizeBonus: Double,
        val sizeTag: String?,
        val heightM: Double?,
        val weightKg: Double?,
        val baseHeightM: Double,
        val baseWeightKg: Double,
        val atk: Int,
        val def: Int,
        val sta: Int
    ) {
        val hasHeight: Boolean get() = heightM != null && baseHeightM > 0.0
        val hasWeight: Boolean get() = weightKg != null && baseWeightKg > 0.0

        /** 키·몸무게를 모두 인식해 총점을 확정할 수 있는지. */
        val complete: Boolean get() = hasHeight && hasWeight

        val roundedTotal: Int get() = total.roundToInt()

        /** 카드에 표시할 한 줄. 예: "약 964점 (XL)" / "키·몸무게 일부 미인식". */
        fun label(): String {
            val tag = sizeTag?.let { " ($it)" } ?: ""
            val approx = if (complete) "약 " else "최소 "
            return "$approx${formatScore(total)}점$tag"
        }
    }

    /**
     * 쇼케이스 점수 계산.
     * 키나 몸무게를 모르면 해당 항목은 0으로 두고 [Breakdown.complete]가 false가 된다.
     */
    fun calculate(
        heightM: Double?,
        weightKg: Double?,
        sizeTag: String?,
        atk: Int,
        def: Int,
        sta: Int,
        baseHeightM: Double,
        baseWeightKg: Double
    ): Breakdown {
        val h = heightM?.takeIf { it > 0.0 && it.isFinite() }
        val w = weightKg?.takeIf { it > 0.0 && it.isFinite() }
        val baseH = baseHeightM.takeIf { it > 0.0 && it.isFinite() } ?: 0.0
        val baseW = baseWeightKg.takeIf { it > 0.0 && it.isFinite() } ?: 0.0
        val tag = normalizeTag(sizeTag)

        val heightScore = if (h != null && baseH > 0.0) HEIGHT_WEIGHT * (h / baseH) else 0.0
        val weightScore = if (w != null && baseW > 0.0) WEIGHT_WEIGHT * (w / baseW) else 0.0
        val a = atk.coerceIn(0, 15)
        val d = def.coerceIn(0, 15)
        val s = sta.coerceIn(0, 15)
        val ivScore = IV_WEIGHT * ((a + d + s) / 45.0)
        val sizeBonus = if (tag == TAG_XXL) XXL_BONUS else 0.0

        return Breakdown(
            total = heightScore + weightScore + ivScore + sizeBonus,
            heightScore = heightScore,
            weightScore = weightScore,
            ivScore = ivScore,
            sizeBonus = sizeBonus,
            sizeTag = tag,
            heightM = h,
            weightKg = w,
            baseHeightM = baseH,
            baseWeightKg = baseW,
            atk = a,
            def = d,
            sta = s
        )
    }

    fun calculate(
        heightM: Double?,
        weightKg: Double?,
        sizeTag: String?,
        atk: Int,
        def: Int,
        sta: Int,
        meta: PokemonMeta?
    ): Breakdown = calculate(
        heightM = heightM,
        weightKg = weightKg,
        sizeTag = sizeTag,
        atk = atk,
        def = def,
        sta = sta,
        baseHeightM = meta?.baseHeightM ?: 0.0,
        baseWeightKg = meta?.baseWeightKg ?: 0.0
    )

    fun formatScore(value: Double): String = String.format(Locale.US, "%,.0f", value)

    fun normalizeTag(raw: String?): String? {
        val v = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        return when (v) {
            TAG_XXL, TAG_XL, TAG_XS, TAG_XXS -> v
            else -> null
        }
    }

    // ------------------------------------------------------------ OCR parsing

    /**
     * 게임은 소수점 둘째 자리까지 적되 끝의 0은 지운다("98.63kg", "1.29m", "2.1m", "0.6m").
     * 소수점이 안 읽힌 숫자("129m", "09m")는 여러 뜻이 될 수 있어 따로 모았다가 종 기준값과 비교한다.
     */
    private const val HEIGHT_UNIT = """\s*(?:m|M|rn|미터)(?![a-zA-Z])"""
    private const val WEIGHT_UNIT = """\s*(?:[kK][gG9q]|킬로그램|킬로)"""
    private val heightRegex = Regex("""(?<![\d.,])(\d{1,2}[.,]\d{1,2})$HEIGHT_UNIT""")
    private val heightNoDotRegex = Regex("""(?<![\d.,])(\d{1,4})$HEIGHT_UNIT""")
    private val heightPlainRegex = Regex("""^(\d{1,2}[.,]\d{1,2})$""")
    private val weightRegex = Regex("""(?<![\d.,])((?:\d,\d{3}|\d{1,4})[.,]\d{1,2})$WEIGHT_UNIT""")
    private val weightNoDotRegex = Regex("""(?<![\d.,])(\d{1,6})$WEIGHT_UNIT""")
    /** "2.lm", "l.66m"처럼 숫자 1을 글자로 읽은 곳. */
    private val letterOneRegex = Regex("""(?<=\d[.,])[lI|]|(?<=\d[.,]\d)[lI|]|(?<![A-Za-z가-힣])[lI|](?=[.,]\d)""")

    // "사탕XL"의 XL은 크기 배지가 아니다.
    private val sizeTagRegex = Regex("""(?<![A-Za-z가-힣])(XXS|XXL|XS|XL)(?![A-Za-z])""")

    fun parseHeight(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        return readSizes(text).heights.firstOrNull()
    }

    /** 화면에서 읽은 키·몸무게 후보. 같은 값이 여러 번 읽혔으면 많이 읽힌 순서다. */
    data class SizeReadings(
        val heights: List<Double> = emptyList(),
        val weights: List<Double> = emptyList(),
        /** 소수점 없이 읽힌 숫자("129m" → "129"). 소수점이 빠졌거나 앞이 가려졌을 수 있다. */
        val rawHeights: List<String> = emptyList(),
        val rawWeights: List<String> = emptyList()
    )

    fun readSizes(raw: String?): SizeReadings {
        if (raw.isNullOrBlank()) return SizeReadings()
        val text = letterOneRegex.replace(raw, "1")
        fun ranked(values: List<Double>, range: ClosedFloatingPointRange<Double>): List<Double> =
            values.filter { it in range }.groupingBy { it }.eachCount().entries
                .sortedByDescending { it.value }.map { it.key }
        fun digits(regex: Regex): List<String> =
            regex.findAll(text).map { it.groupValues[1] }.toList().groupingBy { it }.eachCount().entries
                .sortedByDescending { it.value }.map { it.key }
        return SizeReadings(
            heights = ranked(heightRegex.findAll(text).mapNotNull { toDouble(it.groupValues[1]) }.toList(), 0.1..25.0),
            weights = ranked(weightRegex.findAll(text).mapNotNull { toDouble(it.groupValues[1]) }.toList(), 0.05..2500.0),
            rawHeights = digits(heightNoDotRegex),
            rawWeights = digits(weightNoDotRegex)
        )
    }

    data class ResolvedSize(val heightM: Double?, val weightKg: Double?, /** 가려진 앞자리를 종 기준값으로 채웠는지. */ val heightEstimated: Boolean)

    /** 게임에서 나올 수 있는 키 배율(XXS~XXL)보다 조금 넓은 범위. */
    private val heightRatio = 0.4..2.1

    /** 종 기준값에 비춰 말이 되는 키·몸무게를 고르고, 가려진 키의 앞자리는 확실할 때만 채운다. */
    fun resolve(readings: SizeReadings, meta: PokemonMeta?, sizeTag: String?): ResolvedSize {
        if (meta == null || meta.baseHeightM <= 0.0 || meta.baseWeightKg <= 0.0) {
            return ResolvedSize(readings.heights.firstOrNull(), readings.weights.firstOrNull(), false)
        }
        val readHeight = readings.heights.firstOrNull { it / meta.baseHeightM in heightRatio }
        val weight = readings.weights.firstOrNull { it / meta.baseWeightKg in 0.05..5.5 }
            ?: readings.rawWeights.firstNotNullOfOrNull { restoreWeight(it, meta, readHeight) }
        if (readHeight != null) return ResolvedSize(readHeight, weight, false)

        val expected = when (normalizeTag(sizeTag)) {
            TAG_XXL -> 1.65
            TAG_XL -> 1.35
            TAG_XS -> 0.65
            TAG_XXS -> 0.48
            else -> 1.0
        }
        /** 값이 작을수록 그럴듯하다(로그 우도의 부호를 바꾼 값). */
        fun cost(h: Double): Double {
            val r = h / meta.baseHeightM
            val a = (r - expected) / 0.16
            // 게임의 몸무게 배율은 대략 (키 배율)^2에 ±0.15 정도의 차이가 더해진다.
            val b = if (weight != null) (weight / meta.baseWeightKg - r * r) / 0.25 else 0.0
            return (a * a + b * b) / 2
        }
        for (raw in readings.rawHeights) {
            val n = raw.toInt()
            // 숫자 그대로("2m"), 소수점이 빠진 값("21m" = 2.1m), 앞자리가 가려진 값("09m" = ?.09m).
            val hiddenFront = when (raw.length) {
                1 -> n / 10.0
                2 -> n / 100.0
                else -> null
            }
            val options = (
                listOfNotNull(n.toDouble().takeIf { !raw.startsWith("0") }, n / 10.0, (n / 100.0).takeIf { raw.length >= 3 }) +
                    (if (hiddenFront != null) (1..24).map { it + hiddenFront } else emptyList())
                ).map { Math.round(it * 100) / 100.0 }.distinct()
                .filter { it / meta.baseHeightM in heightRatio }.sortedBy { cost(it) }
            val best = options.firstOrNull() ?: continue
            // 둘 이상이 그럴듯하면 점수를 틀리게 보여 주느니 비워 둔다.
            val clear = options.size == 1 || cost(options[1]) - cost(best) >= 3.0
            if (clear && cost(best) <= 6.0) return ResolvedSize(best, weight, true)
        }
        return ResolvedSize(null, weight, false)
    }

    /** 소수점 없이 읽힌 몸무게. 세 자리 이상일 때만 소수점을 되살리고, 짧으면 읽힌 그대로일 때만 쓴다. */
    private fun restoreWeight(raw: String, meta: PokemonMeta, heightM: Double?): Double? {
        val n = raw.toInt()
        val r = (heightM ?: meta.baseHeightM) / meta.baseHeightM
        val options = if (raw.length >= 3) listOf(n.toDouble(), n / 10.0, n / 100.0) else listOf(n.toDouble())
        return options.filter { abs(it / meta.baseWeightKg - r * r) <= 0.75 }
            .minByOrNull { abs(it / meta.baseWeightKg - r * r) }
    }

    /**
     * 크기 배지. 키를 확실히 읽었으면 키 배율로 확인하고, 배지를 못 읽었으면 배율로 정한다.
     * (XXL 1.5배 이상, XL 1.25배 이상, XS 0.75배 이하, XXS 0.5배 이하. 경계 근처는 정하지 않는다.)
     */
    fun sizeTagFor(readTag: String?, heightM: Double?, heightEstimated: Boolean, meta: PokemonMeta?): String? {
        val tag = normalizeTag(readTag)
        // 호박 계열(호바귀·펌킨인)은 크기별로 기준 키가 달라 배율로 판단할 수 없다.
        if (heightM == null || heightEstimated || meta == null || meta.baseHeightM <= 0.0 || meta.dex in 710..711) return tag
        val r = heightM / meta.baseHeightM
        // 키를 소수 둘째 자리까지만 알려 주므로 작은 포켓몬은 배율이 조금 흔들린다.
        val slack = 0.02 + 0.005 / meta.baseHeightM
        fun possible(t: String?) = when (t) {
            TAG_XXL -> r >= 1.5 - slack
            TAG_XL -> r in (1.25 - slack)..(1.5 + slack)
            TAG_XS -> r in (0.5 - slack)..(0.75 + slack)
            TAG_XXS -> r <= 0.5 + slack
            else -> r in (0.75 - slack)..(1.25 + slack)
        }
        if (tag != null && possible(tag)) return tag
        return listOf(TAG_XXL, TAG_XL, null, TAG_XS, TAG_XXS).filter { possible(it) }.singleOrNull()
    }

    /** 단위가 잘린 OCR("0.85")도 높이로 인정한다(줄 전체가 숫자일 때만). */
    fun parseHeightLoose(text: String?): Double? {
        parseHeight(text)?.let { return it }
        val t = text?.trim() ?: return null
        val v = heightPlainRegex.find(t)?.let { toDouble(it.groupValues[1]) } ?: return null
        return if (v in 0.1..20.0) v else null
    }

    fun parseWeight(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        return readSizes(text).weights.firstOrNull()
    }

    fun parseSizeTag(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val found = sizeTagRegex.findAll(text.uppercase(Locale.ROOT)).map { it.groupValues[1] }.toList()
        if (found.isEmpty()) return null
        // XXL > XL > XS > XXS 순으로 강한 신호를 고른다.
        return listOf(TAG_XXL, TAG_XL, TAG_XS, TAG_XXS).firstOrNull { it in found }
    }

    /**
     * OCR 전체 텍스트에서 키·몸무게·사이즈 태그를 한 번에 뽑는다.
     * (평가 화면의 '신장 0.85 m / 체중 12.34 kg' 표기와 'XXL' 배지를 모두 처리)
     */
    data class Parsed(
        val heightM: Double?,
        val weightKg: Double?,
        val sizeTag: String?
    ) {
        val hasAny: Boolean get() = heightM != null || weightKg != null || sizeTag != null
    }

    fun parseFromText(text: String?): Parsed {
        if (text.isNullOrBlank()) return Parsed(null, null, null)
        return Parsed(
            heightM = parseHeight(text),
            weightKg = parseWeight(text),
            sizeTag = parseSizeTag(text)
        )
    }

    /** 마지막 구분 기호가 소수점이고, 그 앞의 쉼표는 천 단위 구분이다. */
    private fun toDouble(raw: String): Double? {
        val dot = raw.indexOfLast { it == '.' || it == ',' }
        if (dot < 0) return raw.toDoubleOrNull()
        return (raw.take(dot).filter { it.isDigit() } + "." + raw.drop(dot + 1)).toDoubleOrNull()
    }
}
