package com.pogoivoverlay

import android.content.Context
import java.util.Locale
import kotlin.math.abs

/**
 * 사용자가 직접 조절하는 '추천 기준선' + 오버레이/인식 옵션.
 *
 * v3.0.0 기본값:
 *  - 고개체 기준: 91% 이상 (89% 이하 일반 개체는 박사행, 공격 15 + 96~100% 최우선 육성)
 *  - 배틀리그 순위: #100 이내 + 실제 스탯 효율(percentOfBest) 97.0% 이상
 *  - 특수개체(이로치·배경·다이맥스·거다이맥스) 보호: ON
 *  - IV 버튼 길게 눌러 오버레이 끄기: OFF (실수 종료 방지)
 */
data class EvaluatorConfig(
    val minHighIvPercent: Int = DEFAULT_MIN_HIGH_IV_PERCENT,
    val maxPvpRank: Int = DEFAULT_MAX_PVP_RANK,
    val minPvpMetaTier: String = DEFAULT_MIN_PVP_META_TIER,
    val minRaidTier: String = DEFAULT_MIN_RAID_TIER,
    val protectShinyAndBackground: Boolean = DEFAULT_PROTECT_SHINY_AND_BACKGROUND,
    val minPvpStatProductPercent: Double = DEFAULT_MIN_PVP_STAT_PCT,
    val enableColorShinyDetection: Boolean = DEFAULT_ENABLE_COLOR_SHINY,
    val miniCardMode: Boolean = DEFAULT_MINI_CARD_MODE,
    val longPressStopsOverlay: Boolean = DEFAULT_LONG_PRESS_STOPS,
    val autoRecognizeSaved: Boolean = DEFAULT_AUTO_RECOGNIZE_SAVED,
    val oldCatchMaxYear: Int = DEFAULT_OLD_CATCH_MAX_YEAR
) {
    /** 오래된 포획(확정 반짝반짝 교환 보호 대상) 연도인지. */
    fun isOldCatchYear(year: Int?): Boolean = year != null && year in 2016..oldCatchMaxYear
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

    /** 실제 스탯 효율(Rank 1 대비 %)이 기준 이상인지. 정보가 없으면 막지 않는다. */
    fun allowsPvpStatPct(percentOfBest: Double?): Boolean =
        percentOfBest == null || percentOfBest + 1e-6 >= minPvpStatProductPercent

    companion object {
        const val DEFAULT_MIN_HIGH_IV_PERCENT = 91
        const val DEFAULT_MAX_PVP_RANK = 100
        const val DEFAULT_MIN_PVP_META_TIER = "B"
        const val DEFAULT_MIN_RAID_TIER = "B"
        const val DEFAULT_PROTECT_SHINY_AND_BACKGROUND = true
        const val DEFAULT_MIN_PVP_STAT_PCT = 97.0
        const val DEFAULT_ENABLE_COLOR_SHINY = true
        const val DEFAULT_MINI_CARD_MODE = false
        const val DEFAULT_LONG_PRESS_STOPS = false
        const val DEFAULT_AUTO_RECOGNIZE_SAVED = true
        const val DEFAULT_OLD_CATCH_MAX_YEAR = 2020

        /** 티어 문자열 순서(S가 가장 높음). 알 수 없는 값은 9. */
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
 * 추천 기준선 및 오버레이 옵션 저장소 (SharedPreferences `evaluator_settings`).
 * 순수 로직([fromMap] / [toMap] / [describe])은 Context 없이 JVM 단위 테스트 가능하다.
 */
object EvaluatorSettings {

    const val PREFS_NAME = "evaluator_settings"
    const val TIER_ALL = "ALL"

    const val KEY_MIN_HIGH_IV = "minHighIvPercent"
    const val KEY_MAX_PVP_RANK = "maxPvpRank"
    const val KEY_MIN_PVP_TIER = "minPvpMetaTier"
    const val KEY_MIN_RAID_TIER = "minRaidTier"
    const val KEY_PROTECT = "protectShinyAndBackground"
    const val KEY_MIN_PVP_STAT_PCT = "minPvpStatProductPercent"
    const val KEY_COLOR_SHINY = "enableColorShinyDetection"
    const val KEY_MINI_CARD = "miniCardMode"
    const val KEY_LONG_PRESS_STOPS = "longPressStopsOverlay"
    const val KEY_AUTO_RECOGNIZE_SAVED = "autoRecognizeSaved"
    const val KEY_OLD_CATCH_YEAR = "oldCatchMaxYear"

    val HIGH_IV_OPTIONS: List<Int> = listOf(70, 75, 80, 82, 85, 87, 89, 91, 93, 96, 98, 100)
    val PVP_RANK_OPTIONS: List<Int> = listOf(20, 50, 100, 200, 300, 500)
    val PVP_STAT_PCT_OPTIONS: List<Double> = listOf(95.0, 96.5, 97.0, 98.0, 99.0)
    val OLD_CATCH_YEAR_OPTIONS: List<Int> = listOf(2018, 2019, 2020, 2021)
    val TIER_OPTIONS: List<String> = listOf("S", "A", "B", "C", TIER_ALL)

    const val MIN_HIGH_IV = 70
    const val MAX_HIGH_IV = 100

    private val ALL_KEYS = listOf(
        KEY_MIN_HIGH_IV,
        KEY_MAX_PVP_RANK,
        KEY_MIN_PVP_TIER,
        KEY_MIN_RAID_TIER,
        KEY_PROTECT,
        KEY_MIN_PVP_STAT_PCT,
        KEY_COLOR_SHINY,
        KEY_MINI_CARD,
        KEY_LONG_PRESS_STOPS,
        KEY_AUTO_RECOGNIZE_SAVED,
        KEY_OLD_CATCH_YEAR
    )

    @Volatile
    private var cached: EvaluatorConfig = EvaluatorConfig()

    /** 현재 적용 중인 기준선(프로세스 공용). */
    fun current(): EvaluatorConfig = cached

    fun load(context: Context): EvaluatorConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = HashMap<String, String?>()
        for (key in ALL_KEYS) {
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
        protectShinyAndBackground = config.protectShinyAndBackground,
        minPvpStatProductPercent = clampPvpStatPct(config.minPvpStatProductPercent),
        enableColorShinyDetection = config.enableColorShinyDetection,
        miniCardMode = config.miniCardMode,
        longPressStopsOverlay = config.longPressStopsOverlay,
        autoRecognizeSaved = config.autoRecognizeSaved,
        oldCatchMaxYear = clampOldCatchYear(config.oldCatchMaxYear)
    )

    fun clampOldCatchYear(year: Int): Int =
        if (year in OLD_CATCH_YEAR_OPTIONS) year
        else OLD_CATCH_YEAR_OPTIONS.minByOrNull { abs(it - year) } ?: EvaluatorConfig.DEFAULT_OLD_CATCH_MAX_YEAR

    fun clampPercent(value: Int): Int = value.coerceIn(MIN_HIGH_IV, MAX_HIGH_IV)

    /** 저장된 순위 값이 목록에 없으면 가장 가까운 선택지로 맞춘다. */
    fun clampPvpRank(value: Int): Int {
        if (value in PVP_RANK_OPTIONS) return value
        if (value <= 0) return PVP_RANK_OPTIONS.first()
        return PVP_RANK_OPTIONS.minByOrNull { abs(it - value) } ?: EvaluatorConfig.DEFAULT_MAX_PVP_RANK
    }

    fun clampPvpStatPct(value: Double): Double {
        if (!value.isFinite()) return EvaluatorConfig.DEFAULT_MIN_PVP_STAT_PCT
        return PVP_STAT_PCT_OPTIONS.minByOrNull { abs(it - value) } ?: EvaluatorConfig.DEFAULT_MIN_PVP_STAT_PCT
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
        KEY_PROTECT to config.protectShinyAndBackground.toString(),
        KEY_MIN_PVP_STAT_PCT to String.format(Locale.US, "%.1f", config.minPvpStatProductPercent),
        KEY_COLOR_SHINY to config.enableColorShinyDetection.toString(),
        KEY_MINI_CARD to config.miniCardMode.toString(),
        KEY_LONG_PRESS_STOPS to config.longPressStopsOverlay.toString(),
        KEY_AUTO_RECOGNIZE_SAVED to config.autoRecognizeSaved.toString(),
        KEY_OLD_CATCH_YEAR to config.oldCatchMaxYear.toString()
    )

    /** SharedPreferences 문자열 맵 -> 기준선. 없거나 깨진 값은 기본값으로 대체한다. */
    fun fromMap(map: Map<String, String?>): EvaluatorConfig {
        val def = EvaluatorConfig()
        val percent = map[KEY_MIN_HIGH_IV]?.trim()?.toIntOrNull() ?: def.minHighIvPercent
        val rank = map[KEY_MAX_PVP_RANK]?.trim()?.toIntOrNull() ?: def.maxPvpRank
        val pvpTier = normalizeTier(map[KEY_MIN_PVP_TIER], def.minPvpMetaTier)
        val raidTier = normalizeTier(map[KEY_MIN_RAID_TIER], def.minRaidTier)
        val protect = map[KEY_PROTECT]?.trim()?.toBooleanStrictOrNull() ?: def.protectShinyAndBackground
        val statPct = map[KEY_MIN_PVP_STAT_PCT]?.trim()?.toDoubleOrNull() ?: def.minPvpStatProductPercent
        val colorShiny = map[KEY_COLOR_SHINY]?.trim()?.toBooleanStrictOrNull() ?: def.enableColorShinyDetection
        val miniCard = map[KEY_MINI_CARD]?.trim()?.toBooleanStrictOrNull() ?: def.miniCardMode
        val longPress = map[KEY_LONG_PRESS_STOPS]?.trim()?.toBooleanStrictOrNull() ?: def.longPressStopsOverlay
        val autoSaved = map[KEY_AUTO_RECOGNIZE_SAVED]?.trim()?.toBooleanStrictOrNull() ?: def.autoRecognizeSaved
        val oldYear = map[KEY_OLD_CATCH_YEAR]?.trim()?.toIntOrNull() ?: def.oldCatchMaxYear
        return EvaluatorConfig(
            minHighIvPercent = clampPercent(percent),
            maxPvpRank = clampPvpRank(rank),
            minPvpMetaTier = pvpTier,
            minRaidTier = raidTier,
            protectShinyAndBackground = protect,
            minPvpStatProductPercent = clampPvpStatPct(statPct),
            enableColorShinyDetection = colorShiny,
            miniCardMode = miniCard,
            longPressStopsOverlay = longPress,
            autoRecognizeSaved = autoSaved,
            oldCatchMaxYear = clampOldCatchYear(oldYear)
        )
    }

    /** 사람이 읽는 현재 규칙 요약(설정 카드에 표시). */
    fun describe(config: EvaluatorConfig): String {
        val c = sanitize(config)
        val pvpTier = if (c.minPvpMetaTier == TIER_ALL) "모든 티어" else "${c.minPvpMetaTier}티어 이상"
        val raidTier = if (c.minRaidTier == TIER_ALL) "모든 티어" else "${c.minRaidTier}티어 이상"
        val statPctStr = String.format(Locale.US, "%.1f%%", c.minPvpStatProductPercent)
        return buildString {
            append("• 고개체 기준: ").append(c.minHighIvPercent).append("% 이상 (공15·96%+ 최우선)\n")
            append("• 배틀리그: ").append(pvpTier)
                .append(" · #").append(c.maxPvpRank)
                .append(" 이내 · 효율 ").append(statPctStr).append("+\n")
            append("• 레이드: ").append(raidTier).append('\n')
            append(
                if (c.protectShinyAndBackground) {
                    "• 특수개체(이로치·반짝·~${c.oldCatchMaxYear}년·배경·맥스) 보호 ON"
                } else {
                    "• 특수개체 보호 OFF (저개체 박사행 추천 가능)"
                }
            )
        }
    }

    /** 한 줄 요약. */
    fun summaryLine(config: EvaluatorConfig): String {
        val c = sanitize(config)
        val pvpTier = if (c.minPvpMetaTier == TIER_ALL) "전티어" else c.minPvpMetaTier
        val raidTier = if (c.minRaidTier == TIER_ALL) "전티어" else c.minRaidTier
        return "기준: ${c.minHighIvPercent}%+ · 배틀 $pvpTier/#${c.maxPvpRank} · 레이드 $raidTier"
    }

    fun isDefault(config: EvaluatorConfig): Boolean = sanitize(config) == EvaluatorConfig()
}
