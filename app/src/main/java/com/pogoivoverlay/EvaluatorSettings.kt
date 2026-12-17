package com.pogoivoverlay

import android.content.Context
import java.util.Locale
import kotlin.math.abs

/**
 * 사용자가 직접 조절하는 '추천 기준선'.
 *
 * 값을 하나도 바꾸지 않았을 때의 기본값은 예전(v2.1.0) 하드코딩 기준보다 조금 더 너그럽게 잡았다.
 * 특히 배틀리그 메타 최소 티어를 B까지, 개체값 순위를 #100까지 허용해 쓸 만한 PvP 개체를
 * 함부로 '박사행'으로 보내지 않는다.
 */
data class EvaluatorConfig(
    val minHighIvPercent: Int = DEFAULT_MIN_HIGH_IV_PERCENT,
    val maxPvpRank: Int = DEFAULT_MAX_PVP_RANK,
    val minPvpMetaTier: String = DEFAULT_MIN_PVP_META_TIER,
    val minRaidTier: String = DEFAULT_MIN_RAID_TIER,
    val protectShinyAndBackground: Boolean = DEFAULT_PROTECT_SHINY_AND_BACKGROUND
) {
    /** 고개체 기준선을 0..1 비율로. */
    val minHighIvFraction: Double get() = minHighIvPercent / 100.0

    /** 0..1 비율 기준으로 고개체인지. */
    fun isHighIv(fraction: Double): Boolean = fraction * 100.0 + 1e-9 >= minHighIvPercent

    /** 배틀리그(슈퍼·하이퍼·마스터) 메타 티어가 기준 이상인지. */
    fun allowsPvpTier(tier: String?): Boolean = tierPasses(tier, minPvpMetaTier)

    /** 레이드 티어가 기준 이상인지. */
    fun allowsRaidTier(tier: String?): Boolean = tierPasses(tier, minRaidTier)

    /** 리그 개체값 순위(#N)가 기준 안쪽인지. 순위 정보가 없으면 막지 않는다. */
    fun allowsPvpRank(rank: Int?): Boolean = rank == null || rank <= maxPvpRank

    companion object {
        const val DEFAULT_MIN_HIGH_IV_PERCENT = 82
        const val DEFAULT_MAX_PVP_RANK = 100
        const val DEFAULT_MIN_PVP_META_TIER = "B"
        const val DEFAULT_MIN_RAID_TIER = "B"
        const val DEFAULT_PROTECT_SHINY_AND_BACKGROUND = true

        /** 티어 문자열 길이 순서(S가 가장 높음). 알 수 없는 값은 9. */
        fun tierRank(tier: String): Int = PokemonDatabase.tierOrder(tier)

        /**
         * [minTier]가 "ALL"이면 모든 티어를 허용한다.
         * 티어 정보가 없는(null 또는 D) 포켓몬은 기준선이 무엇이든 통과시키지 않는다.
         */
        fun tierPasses(tier: String?, minTier: String): Boolean {
            if (tier == null) return false
            if (tier == "D") return false
            if (minTier == EvaluatorSettings.TIER_ALL) return true
            return tierRank(tier) <= tierRank(minTier)
        }
    }
}

/**
 * 추천 기준선 저장소 (SharedPreferences `evaluator_settings`).
 *
 * 순수 로직([fromMap] / [toMap] / [describe])은 안드로이드 없이 JVM 단위 테스트할 수 있도록
 * Context를 받지 않는다. 화면(Activity/Service)은 [load]로 한 번 읽어 [current]를 갱신하고,
 * 설정을 바꾸면 [save]로 즉시 저장한다.
 */
object EvaluatorSettings {

    const val PREFS_NAME = "evaluator_settings"
    const val TIER_ALL = "ALL"

    const val KEY_MIN_HIGH_IV = "minHighIvPercent"
    const val KEY_MAX_PVP_RANK = "maxPvpRank"
    const val KEY_MIN_PVP_TIER = "minPvpMetaTier"
    const val KEY_MIN_RAID_TIER = "minRaidTier"
    const val KEY_PROTECT = "protectShinyAndBackground"

    val HIGH_IV_OPTIONS: List<Int> = listOf(70, 75, 80, 82, 85, 87, 90, 91, 95, 96, 98, 100)
    val PVP_RANK_OPTIONS: List<Int> = listOf(20, 50, 100, 200, 300, 500)
    val TIER_OPTIONS: List<String> = listOf("S", "A", "B", "C", TIER_ALL)

    const val MIN_HIGH_IV = 70
    const val MAX_HIGH_IV = 100

    @Volatile
    private var cached: EvaluatorConfig = EvaluatorConfig()

    /** 현재 적용 중인 기준선(프로세스 공용). 기본값으로 시작한다. */
    fun current(): EvaluatorConfig = cached

    fun load(context: Context): EvaluatorConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = HashMap<String, String?>()
        for (key in listOf(KEY_MIN_HIGH_IV, KEY_MAX_PVP_RANK, KEY_MIN_PVP_TIER, KEY_MIN_RAID_TIER, KEY_PROTECT)) {
            map[key] = if (prefs.contains(key)) prefs.all[key]?.toString() else null
        }
        val config = fromMap(map)
        cached = config
        return config
    }

    fun save(context: Context, config: EvaluatorConfig): EvaluatorConfig {
        val clean = sanitize(config)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for ((key, value) in toMap(clean)) editor.putString(key, value)
        editor.apply()
        cached = clean
        return clean
    }

    fun reset(context: Context): EvaluatorConfig = save(context, EvaluatorConfig())

    /** 테스트/미리보기용. 저장소는 건드리지 않고 캐시만 바꾼다. */
    fun useForNow(config: EvaluatorConfig): EvaluatorConfig {
        val clean = sanitize(config)
        cached = clean
        return clean
    }

    // ------------------------------------------------------------ pure helpers

    fun sanitize(config: EvaluatorConfig): EvaluatorConfig = EvaluatorConfig(
        minHighIvPercent = clampPercent(config.minHighIvPercent),
        maxPvpRank = clampPvpRank(config.maxPvpRank),
        minPvpMetaTier = normalizeTier(config.minPvpMetaTier, EvaluatorConfig.DEFAULT_MIN_PVP_META_TIER),
        minRaidTier = normalizeTier(config.minRaidTier, EvaluatorConfig.DEFAULT_MIN_RAID_TIER),
        protectShinyAndBackground = config.protectShinyAndBackground
    )

    fun clampPercent(value: Int): Int = value.coerceIn(MIN_HIGH_IV, MAX_HIGH_IV)

    /** 저장된 순위 값이 목록에 없으면 가장 가까운 선택지로 맞춘다. */
    fun clampPvpRank(value: Int): Int {
        if (value in PVP_RANK_OPTIONS) return value
        if (value <= 0) return PVP_RANK_OPTIONS.first()
        return PVP_RANK_OPTIONS.minByOrNull { abs(it - value) } ?: EvaluatorConfig.DEFAULT_MAX_PVP_RANK
    }

    fun normalizeTier(value: String?, fallback: String): String {
        val v = value?.trim()?.uppercase(Locale.ROOT) ?: return fallback
        if (v.isEmpty()) return fallback
        return if (v in TIER_OPTIONS) v else fallback
    }

    fun toMap(config: EvaluatorConfig): Map<String, String> = linkedMapOf(
        KEY_MIN_HIGH_IV to config.minHighIvPercent.toString(),
        KEY_MAX_PVP_RANK to config.maxPvpRank.toString(),
        KEY_MIN_PVP_TIER to config.minPvpMetaTier,
        KEY_MIN_RAID_TIER to config.minRaidTier,
        KEY_PROTECT to config.protectShinyAndBackground.toString()
    )

    /** SharedPreferences 문자열 맵 -> 기준선. 없거나 깨진 값은 기본값으로 대체한다. */
    fun fromMap(map: Map<String, String?>): EvaluatorConfig {
        val def = EvaluatorConfig()
        val percent = map[KEY_MIN_HIGH_IV]?.trim()?.toIntOrNull() ?: def.minHighIvPercent
        val rank = map[KEY_MAX_PVP_RANK]?.trim()?.toIntOrNull() ?: def.maxPvpRank
        val pvpTier = normalizeTier(map[KEY_MIN_PVP_TIER], def.minPvpMetaTier)
        val raidTier = normalizeTier(map[KEY_MIN_RAID_TIER], def.minRaidTier)
        val protect = map[KEY_PROTECT]?.trim()?.toBooleanStrictOrNull() ?: def.protectShinyAndBackground
        return EvaluatorConfig(
            minHighIvPercent = clampPercent(percent),
            maxPvpRank = clampPvpRank(rank),
            minPvpMetaTier = pvpTier,
            minRaidTier = raidTier,
            protectShinyAndBackground = protect
        )
    }

    /** 사람이 읽는 현재 규칙 요약(설정 카드에 그대로 표시). */
    fun describe(config: EvaluatorConfig): String {
        val c = sanitize(config)
        val pvpTier = if (c.minPvpMetaTier == TIER_ALL) "모든 티어" else "${c.minPvpMetaTier}티어 이상"
        val raidTier = if (c.minRaidTier == TIER_ALL) "모든 티어" else "${c.minRaidTier}티어 이상"
        val sb = StringBuilder()
        sb.append("• 고개체 기준: 개체값 ").append(c.minHighIvPercent).append("% 이상\n")
        sb.append("• 배틀리그(슈퍼·하이퍼·마스터) 추천: ").append(pvpTier)
            .append(" + 개체값 순위 #").append(c.maxPvpRank).append(" 이내\n")
        sb.append("• 레이드 추천: 레이드 ").append(raidTier).append('\n')
        sb.append(
            if (c.protectShinyAndBackground) {
                "• ✨ 이로치 · 🖼️ 특별배경: 박사행 대신 항상 보관 추천"
            } else {
                "• 이로치·배경 보호 꺼짐: 개체값이 낮으면 박사행 추천 가능"
            }
        )
        return sb.toString()
    }

    /** 한 줄 요약(카드/토스트용). */
    fun summaryLine(config: EvaluatorConfig): String {
        val c = sanitize(config)
        val pvpTier = if (c.minPvpMetaTier == TIER_ALL) "전티어" else c.minPvpMetaTier
        val raidTier = if (c.minRaidTier == TIER_ALL) "전티어" else c.minRaidTier
        return "기준: 고개체 ${c.minHighIvPercent}% · 배틀 ${pvpTier}/#${c.maxPvpRank} · 레이드 $raidTier"
    }

    fun isDefault(config: EvaluatorConfig): Boolean = sanitize(config) == EvaluatorConfig()
}
