package com.pogoivoverlay

import java.util.Locale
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

    /** "0.85m", "0.85 m", "085m", "0.85미터" 같은 표기를 미터로 읽는다. */
    private val heightRegex = Regex(
        """(\d{1,2}(?:[.,]\d{1,2})?)\s*(?:m|M|미터)(?![a-zA-Z])"""
    )
    private val heightPlainRegex = Regex("""^(\d{1,2}[.,]\d{1,2})$""")

    /** "12.34kg", "12.34 kg", "12,34KG" 같은 표기를 kg으로 읽는다. */
    private val weightRegex = Regex(
        """(\d{1,4}(?:[.,]\d{1,2})?)\s*(?:kg|KG|Kg|킬로그램|킬로)"""
    )

    private val sizeTagRegex = Regex("""(?<![A-Za-z])(XXS|XXL|XS|XL)(?![A-Za-z])""")

    fun parseHeight(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        for (m in heightRegex.findAll(text)) {
            val v = toDouble(m.groupValues[1]) ?: continue
            if (v in 0.1..20.0) return v
        }
        return null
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
        for (m in weightRegex.findAll(text)) {
            val v = toDouble(m.groupValues[1]) ?: continue
            if (v in 0.1..999.9) return v
        }
        return null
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

    private fun toDouble(raw: String): Double? =
        raw.replace(',', '.').toDoubleOrNull()
}
