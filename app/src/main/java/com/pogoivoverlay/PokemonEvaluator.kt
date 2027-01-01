package com.pogoivoverlay

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One Pokémon species/form entry in the full Pokédex + PvPoke database. */
data class PokemonMeta(
    val speciesId: String,
    val dex: Int,
    val ko: String,
    val baseKo: String,
    val en: String,
    /** PvPoke 타입 id(예: ["grass", "poison"]). OCR로 읽은 타입과 맞춰 지역폼을 고를 때 쓴다. */
    val types: List<String> = emptyList(),
    val baseAtk: Int,
    val baseDef: Int,
    val baseSta: Int,
    /** 종(種) 기준 키(m). 쇼케이스 점수 계산에 쓴다. */
    val baseHeightM: Double = 1.0,
    /** 종(種) 기준 몸무게(kg). 쇼케이스 점수 계산에 쓴다. */
    val baseWeightKg: Double = 10.0,
    val familyId: String? = null,
    val parent: String? = null,
    val evolutions: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val shadow: Boolean = false,
    val mega: Boolean = false,
    val defaultForm: Boolean = true,
    val baseAliasPriority: Int = 0,
    val aliases: List<String> = emptyList(),
    /** 일반(0xRRGGBB) 대표색. 색으로 이로치를 추정할 때만 쓰며, 대개 색 차이가 큰 종에만 있다. */
    val normalRgb: Int? = null,
    /** 이로치(0xRRGGBB) 대표색. [shinyDistinct]가 true일 때만 채워진다. */
    val shinyRgb: Int? = null,
    /** 일반/이로치 대표색 차이가 커서 색으로 이로치를 추정해도 되는 종인지. */
    val shinyDistinct: Boolean = false
) {
    val displayName: String get() = ko
    val raidTier: String get() = PokemonDatabase.raidTierFor(baseAtk)
    val isLegendaryLike: Boolean
        get() = tags.any { it == "legendary" || it == "ultrabeast" || it == "mythical" }
    val isMegaOrPrimal: Boolean get() = mega || speciesId.contains("_primal")

    /** 결과 카드·기록에 쓰는 폼 이름: 일반 / 알로라 / 가라르 / 히스이 / 팔데아 / 그림자 / 메가. */
    val formLabel: String get() = PokemonDatabase.formLabelOf(this)
}

/** PvPoke meta ranking entry for one league. */
data class MetaRankInfo(
    val rank: Int,
    val score: Double,
    val rating: Int
) {
    val tier: String get() = tierForScore(score)

    companion object {
        fun tierForScore(score: Double): String = when {
            score >= 90.0 -> "S"
            score >= 80.0 -> "A"
            score >= 70.0 -> "B"
            score >= 60.0 -> "C"
            else -> "D"
        }
    }
}

enum class League(val key: String, val label: String, val cpCap: Int?) {
    GREAT(PokemonDatabase.LEAGUE_GREAT, "슈퍼리그", 1500),
    ULTRA(PokemonDatabase.LEAGUE_ULTRA, "하이퍼리그", 2500),
    MASTER(PokemonDatabase.LEAGUE_MASTER, "마스터리그", null)
}

data class LeagueStat(
    val league: League,
    val meta: PokemonMeta,
    val ivRank: IvRankCalculator.IvRankResult?,
    val metaRank: MetaRankInfo?,
    val ivPercent: Double
) {
    val metaTier: String? get() = metaRank?.tier
    val rankPercent: Double? get() = ivRank?.percentOfBest
}

data class CandidateResult(
    val meta: PokemonMeta,
    val great: LeagueStat,
    val ultra: LeagueStat,
    val master: LeagueStat
)

/** Full Pokédex database (all PvPoke gamemaster entries, 1,700+) + PvPoke rankings. */
object PokemonDatabase {

    const val LEAGUE_GREAT = "1500"
    const val LEAGUE_ULTRA = "2500"
    const val LEAGUE_MASTER = "10000"

    @Volatile private var _all: List<PokemonMeta> = emptyList()
    @Volatile private var byId: Map<String, PokemonMeta> = emptyMap()
    @Volatile private var byDex: Map<Int, List<PokemonMeta>> = emptyMap()
    @Volatile private var byParent: Map<String, List<PokemonMeta>> = emptyMap()
    @Volatile private var matchKeys: List<MatchKey> = emptyList()
    @Volatile private var keysByLength: Map<Int, List<MatchKey>> = emptyMap()
    @Volatile private var rankings: Map<String, Map<String, MetaRankInfo>> = emptyMap()
    @Volatile private var rankingsUpdated: String? = null
    @Volatile private var rankingsFromCache: Boolean = false
    @Volatile private var loaded: Boolean = false

    private data class MatchKey(
        val norm: String,
        val meta: PokemonMeta,
        val priority: Int,
        val korean: Boolean
    )

    val all: List<PokemonMeta>
        get() {
            ensureAutoLoaded()
            return _all
        }

    val rankingUpdatedLabel: String? get() = rankingsUpdated
    val isRankingFromCache: Boolean get() = rankingsFromCache

    /** Loads assets + cached/default rankings. Call once at app/service start. */
    fun ensureLoaded(context: android.content.Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val dbJson = context.assets.open("pokemon_db.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rankJson = RankingUpdater.activeRankingsJson(context)
            loadFromJson(dbJson, rankJson, fromCache = RankingUpdater.cacheFile(context).exists())
        }
    }

    private fun ensureAutoLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            // JVM unit tests expose the assets folder on the test classpath.
            try {
                val stream = PokemonDatabase::class.java.classLoader?.getResourceAsStream("pokemon_db.json")
                if (stream != null) {
                    val dbJson = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val rankStream = PokemonDatabase::class.java.classLoader?.getResourceAsStream("rankings_default.json")
                    val rankJson = rankStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    loadFromJson(dbJson, rankJson, fromCache = false)
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun loadFromJson(dbJson: String, rankingsJson: String? = null, fromCache: Boolean = false) {
        synchronized(this) {
            val arr = JSONArray(dbJson)
            val list = ArrayList<PokemonMeta>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val evo = ArrayList<String>()
                o.optJSONArray("evolutions")?.let { ea ->
                    for (j in 0 until ea.length()) {
                        val s = ea.optString(j)
                        if (s.isNotBlank()) evo.add(s)
                    }
                }
                val tagsArr = ArrayList<String>()
                o.optJSONArray("tags")?.let { ta ->
                    for (j in 0 until ta.length()) {
                        val s = ta.optString(j)
                        if (s.isNotBlank()) tagsArr.add(s)
                    }
                }
                val aliasArr = ArrayList<String>()
                o.optJSONArray("aliases")?.let { aa ->
                    for (j in 0 until aa.length()) {
                        val s = aa.optString(j)
                        if (s.isNotBlank()) aliasArr.add(s)
                    }
                }
                val typeArr = ArrayList<String>()
                o.optJSONArray("types")?.let { ta ->
                    for (j in 0 until ta.length()) {
                        val s = ta.optString(j).lowercase(Locale.ROOT)
                        if (s.isNotBlank() && s != "none" && s != "null") typeArr.add(s)
                    }
                }
                list.add(
                    PokemonMeta(
                        speciesId = o.getString("speciesId"),
                        dex = o.optInt("dex"),
                        ko = o.optString("ko"),
                        baseKo = o.optString("baseKo").ifEmpty { o.optString("ko") },
                        en = o.optString("en"),
                        types = typeArr,
                        baseAtk = o.optInt("atk"),
                        baseDef = o.optInt("def"),
                        baseSta = o.optInt("sta"),
                        baseHeightM = o.optDouble("baseHeight", 1.0).takeIf { it > 0.0 } ?: 1.0,
                        baseWeightKg = o.optDouble("baseWeight", 10.0).takeIf { it > 0.0 } ?: 10.0,
                        familyId = o.optString("familyId").takeIf { it.isNotBlank() && it != "null" },
                        parent = o.optString("parent").takeIf { it.isNotBlank() && it != "null" },
                        evolutions = evo,
                        tags = tagsArr,
                        shadow = o.optBoolean("shadow"),
                        mega = o.optBoolean("mega"),
                        defaultForm = o.optBoolean("defaultForm", true),
                        baseAliasPriority = o.optInt("baseAliasPriority", 1),
                        aliases = aliasArr,
                        normalRgb = if (o.has("nRgb")) o.optInt("nRgb", -1).takeIf { it in 0..0xFFFFFF } else null,
                        shinyRgb = if (o.has("sRgb")) o.optInt("sRgb", -1).takeIf { it in 0..0xFFFFFF } else null,
                        shinyDistinct = o.optBoolean("shinyDistinct", false)
                    )
                )
            }
            _all = list
            byId = list.associateBy { it.speciesId }
            byDex = list.groupBy { it.dex }
            byParent = list.groupBy { it.parent ?: "" }
            buildMatchKeys(list)
            loadRankingsJsonInternal(rankingsJson, fromCache)
            loaded = true
        }
    }

    private fun buildMatchKeys(list: List<PokemonMeta>) {
        val keys = ArrayList<MatchKey>(list.size * 4)
        val seen = HashSet<String>()
        for (meta in list) {
            fun add(raw: String?, priority: Int) {
                if (raw.isNullOrBlank()) return
                val norm = normalizeName(raw)
                if (norm.length < 2) return
                val dedupe = norm + "|" + meta.speciesId
                if (!seen.add(dedupe)) return
                keys.add(MatchKey(norm, meta, priority, norm.any { it in '\uAC00'..'\uD7A3' }))
            }
            val fullPriority = if (meta.defaultForm) 0 else meta.baseAliasPriority
            add(meta.ko, fullPriority)
            add(meta.baseKo, meta.baseAliasPriority + (if (meta.defaultForm) 0 else 1))
            add(meta.en, fullPriority)
            val enBase = meta.en.substringBefore(" (")
            add(enBase, fullPriority)
            add(meta.speciesId.replace('_', ' '), fullPriority)
            for (alias in meta.aliases) add(alias, 0)
        }
        keys.sortWith(
            compareByDescending<MatchKey> { it.norm.length }
                .thenBy { it.priority }
                .thenBy { if (it.korean) 0 else 1 }
        )
        matchKeys = keys
        keysByLength = keys.groupBy { it.norm.length }
    }

    /** Loads ranking JSON (default bundle or downloaded cache). */
    fun loadRankingsJson(json: String?, fromCache: Boolean = false) {
        synchronized(this) {
            loadRankingsJsonInternal(json, fromCache)
        }
    }

    private fun loadRankingsJsonInternal(json: String?, fromCache: Boolean) {
        if (json.isNullOrBlank()) return
        try {
            val root = JSONObject(json)
            val updated = root.optString("updatedAt").ifBlank { root.optString("updated") }
            val leaguesObj = root.optJSONObject("leagues") ?: return
            val map = HashMap<String, Map<String, MetaRankInfo>>()
            for (lg in listOf(LEAGUE_GREAT, LEAGUE_ULTRA, LEAGUE_MASTER)) {
                val lo = leaguesObj.optJSONObject(lg) ?: continue
                val inner = HashMap<String, MetaRankInfo>()
                val it = lo.keys()
                while (it.hasNext()) {
                    val sid = it.next()
                    val o = lo.optJSONObject(sid) ?: continue
                    inner[sid] = MetaRankInfo(
                        rank = o.optInt("rank"),
                        score = o.optDouble("score", 0.0),
                        rating = o.optInt("rating")
                    )
                }
                map[lg] = inner
            }
            rankings = map
            rankingsUpdated = updated.takeIf { it.isNotBlank() }
            rankingsFromCache = fromCache
        } catch (_: Throwable) {
        }
    }

    fun getRanking(leagueKey: String, speciesId: String): MetaRankInfo? =
        rankings[leagueKey]?.get(speciesId)

    fun ranking(league: League, speciesId: String): MetaRankInfo? = getRanking(league.key, speciesId)

    fun rankingUpdatedAtLabel(): String? = rankingsUpdated

    fun raidTierFor(baseAtk: Int): String = when {
        baseAtk >= 270 -> "S"
        baseAtk >= 240 -> "A"
        baseAtk >= 210 -> "B"
        baseAtk >= 180 -> "C"
        else -> "D"
    }

    fun tierLabel(tier: String?): String = when (tier) {
        "S", "A", "B", "C", "D" -> "${tier}티어"
        else -> "정보 없음"
    }

    fun tierOrder(tier: String?): Int = when (tier) {
        "S" -> 0
        "A" -> 1
        "B" -> 2
        "C" -> 3
        "D" -> 4
        else -> 9
    }

    // ------------------------------------------------------------ forms

    /** 지역폼 이름(한국어 표기 그대로). */
    val REGION_FORM_LABELS = listOf("알로라", "가라르", "히스이", "팔데아")

    const val FORM_NORMAL = "일반"
    const val FORM_SHADOW = "그림자"
    const val FORM_MEGA = "메가"
    const val FORM_OTHER = "폼"

    /**
     * 포켓몬 이름으로 폼을 읽는다: 일반 / 알로라 / 가라르 / 히스이 / 팔데아 / 그림자 / 메가.
     * (이름에 드러나지 않는 다른 폼은 "폼")
     */
    fun formLabelOf(meta: PokemonMeta): String {
        if (meta.mega) return FORM_MEGA
        if (meta.ko.startsWith(FORM_SHADOW)) return FORM_SHADOW
        for (region in REGION_FORM_LABELS) {
            if (meta.ko.startsWith("$region ")) return region
        }
        return if (meta.defaultForm) FORM_NORMAL else FORM_OTHER
    }

    /**
     * 결과 카드 칩에 표시할 세분화된 폼 이름(메가 X / 메가 Y / 원시 구분).
     * 기존 [formLabelOf]는 저장 호환성 및 테스트 호환성을 위해 그대로 유지한다.
     */
    fun formChipLabelOf(meta: PokemonMeta): String = when {
        meta.speciesId.endsWith("_mega_x") -> "메가 X"
        meta.speciesId.endsWith("_mega_y") -> "메가 Y"
        meta.speciesId.contains("_primal") -> "원시"
        meta.mega -> FORM_MEGA
        else -> formLabelOf(meta)
    }

    /**
     * 그림자·메가·원시 폼을 기본 폼(일반 또는 동일 지역폼)으로 되돌린다.
     * 다이맥스/거다이맥스/정화/메가 전환 시 사용한다.
     */
    fun nonShadowFormOf(meta: PokemonMeta): PokemonMeta? {
        if (!meta.shadow && !meta.isMegaOrPrimal) return meta
        ensureAutoLoaded()
        val sameDex = byDex[meta.dex] ?: return null
        val regionPrefix = REGION_FORM_LABELS.firstOrNull { meta.ko.contains("$it ") }
        return if (regionPrefix != null) {
            sameDex.firstOrNull { !it.shadow && !it.isMegaOrPrimal && it.ko.startsWith("$regionPrefix ") }
        } else {
            sameDex.firstOrNull { !it.shadow && !it.isMegaOrPrimal && it.defaultForm && formLabelOf(it) == FORM_NORMAL }
                ?: sameDex.firstOrNull { !it.shadow && !it.isMegaOrPrimal && formLabelOf(it) == FORM_NORMAL }
        }
    }

    /**
     * 결과 카드의 폼 선택 칩에 넣을 후보들.
     * 같은 도감 번호에 일반/알로라/가라르/히스이/팔데아/그림자가 있으면 모두 모은다.
     * [includeMega]가 true면 메가/원시 폼도 포함한다.
     */
    fun formOptions(meta: PokemonMeta, includeMega: Boolean = false): List<PokemonMeta> {
        ensureAutoLoaded()
        val sameDex = byDex[meta.dex] ?: return listOf(meta)
        val out = ArrayList<PokemonMeta>(8)
        fun addIf(candidate: PokemonMeta?) {
            if (candidate == null) return
            if (out.any { it.speciesId == candidate.speciesId }) return
            out.add(candidate)
        }
        val regionPrefix = REGION_FORM_LABELS.firstOrNull { meta.ko.startsWith("$it ") }
        addIf(
            sameDex.firstOrNull { it.defaultForm && !it.shadow && !it.mega && formLabelOf(it) == FORM_NORMAL }
                ?: sameDex.firstOrNull { !it.shadow && !it.mega && formLabelOf(it) == FORM_NORMAL }
        )
        for (region in REGION_FORM_LABELS) {
            addIf(sameDex.firstOrNull { it.ko.startsWith("$region ") && !it.shadow && !it.mega })
        }
        val shadowName = if (regionPrefix != null) "$FORM_SHADOW $regionPrefix ${meta.baseKo}" else "$FORM_SHADOW ${meta.baseKo}"
        val shadow = sameDex.firstOrNull { it.shadow && it.ko == shadowName }
            ?: sameDex.firstOrNull {
                it.shadow && !it.mega &&
                    (regionPrefix == null || it.ko.startsWith("$FORM_SHADOW $regionPrefix "))
            }
        addIf(shadow)
        if (includeMega) {
            sameDex.filter { it.isMegaOrPrimal && !it.shadow }
                .sortedBy { it.speciesId }
                .forEach { addIf(it) }
        }
        // 특수 폼(오리진폼 등)은 카드에서 현재 폼을 유지할 수 있게 맨 앞에 둔다.
        if (out.none { it.speciesId == meta.speciesId }) out.add(0, meta)
        return out
    }

    /** 같은 도감 번호에서 주어진 폼 이름의 포켓몬을 찾는다(없으면 null). */
    fun formByLabel(meta: PokemonMeta, label: String): PokemonMeta? =
        formOptions(meta).firstOrNull { formLabelOf(it) == label }

    /**
     * OCR로 읽은 타입 목록과 정확히 일치하는 같은 도감 번호의 폼을 찾는다.
     * 예) '식스테일'로 읽혔지만 화면 타입이 얼음이면 알로라 식스테일,
     *     '나옹'인데 타입이 악이면 알로라 나옹, 강철이면 가라르 나옹.
     * 메가·그림자 폼은 타입이 달라질 수 있어 후보에서 빼고, 현재 폼 → 지역폼 → 기본폼 순으로 고른다.
     * 일치하는 폼이 없으면 null(현재 폼 유지).
     */
    fun matchFormByTypes(meta: PokemonMeta, typeIds: List<String>): PokemonMeta? {
        if (typeIds.isEmpty()) return null
        ensureAutoLoaded()
        val target = typeIds.map { it.lowercase(Locale.ROOT) }.filter { it.isNotBlank() && it != "none" }.toSet()
        if (target.isEmpty()) return null
        val sameDex = byDex[meta.dex] ?: return null
        val candidates = sameDex.filter { !it.mega && !it.shadow && it.types.isNotEmpty() }
        val matches = candidates.filter { it.types.toSet() == target }
        if (matches.isEmpty()) return null
        val regionPrefix = REGION_FORM_LABELS.firstOrNull { meta.ko.contains("$it ") }
        val chosen = matches.firstOrNull { it.speciesId == meta.speciesId }
            ?: matches.firstOrNull { regionPrefix != null && formLabelOf(it) == regionPrefix }
            ?: matches.firstOrNull { it.defaultForm && formLabelOf(it) == FORM_NORMAL }
            ?: matches.firstOrNull { formLabelOf(it) != FORM_OTHER }
            ?: matches.first()
        return if (meta.shadow) shadowFormOf(chosen) ?: chosen else chosen
    }

    /**
     * 같은 도감 번호의 그림자 폼(예: 이상해씨 → 그림자 이상해씨, 알로라 식스테일 → 그림자 알로라 식스테일).
     * 그림자 폼이 데이터에 없거나 메가 폼이면 null.
     */
    fun shadowFormOf(meta: PokemonMeta): PokemonMeta? {
        if (meta.shadow) return meta
        if (meta.mega) return null
        ensureAutoLoaded()
        val sameDex = byDex[meta.dex] ?: return null
        val regionPrefix = REGION_FORM_LABELS.firstOrNull { meta.ko.startsWith("$it ") }
        val shadowName = if (regionPrefix != null) "$FORM_SHADOW $regionPrefix ${meta.baseKo}" else "$FORM_SHADOW ${meta.baseKo}"
        return sameDex.firstOrNull { it.shadow && !it.mega && it.ko == shadowName }
            ?: sameDex.firstOrNull {
                it.shadow && !it.mega &&
                    (regionPrefix == null || it.ko.startsWith("$FORM_SHADOW $regionPrefix "))
            }
    }

    // ------------------------------------------------------------ name matching

    private val NOISE_WORDS = listOf("그림자", "정화된", "정화", "shadow", "purified")

    private val UI_NOISE = listOf(
        "평가", "조사", "별의모래", "별의 모래", "사탕", "공격", "방어", "체력", "포켓몬",
        "레벨", "최대", "강화", "진화", "기술", "타입", "체중", "신장", "교환", "선물",
        "트레이너", "배틀", "리그", "이전", "닫기"
    )

    /** Pass 1·2·3 모두에서 제외할 사탕/메가에너지/버튼 줄 키워드 (예: '파이리의 사탕', '리자몽의 메가 에너지'). */
    private val RESOURCE_LINE_NOISE = listOf(
        "사탕", "메가에너지", "메가 에너지", "원시에너지", "원시 에너지", "에너지",
        "별의모래", "별의 모래", "진화", "강화", "정화", "새로운기술", "새로운 기술",
        "해방", "맥스기술", "맥스 기술",
        "candy", "mega energy", "megaenergy", "primal energy", "primalenergy",
        "stardust", "evolve", "power up", "powerup", "purify", "new attack"
    )

    private val appraisalBubbleKoRegex =
        Regex("이\\s+([가-힣a-zA-Z0-9\\s\\-'.·]+?)\\s*(?:\\(을\\)를|\\(을\\)|\\(를\\)|을|를)\\s*잡은")
    private val appraisalBubbleEnRegex =
        Regex("(?i)this\\s+([a-z0-9\\s\\-'.]+?)\\s+was\\s+caught")
    private val hpTrailRegex = Regex("\\s*\\d+\\s*/\\s*\\d+\\s*(?:HP)?\\s*$", RegexOption.IGNORE_CASE)
    private val badgeTrailRegex = Regex("\\s*(?:XXS|XXL|XS|XL)\\s*$")

    /**
     * 평가 말풍선("이 리자드(을)를 잡은 날과 장소는..." / "This Charmeleon was caught...")에서
     * 실제 종 이름을 추출한다. 별명이나 사탕/메가에너지 텍스트보다 항상 정확하다.
     */
    fun extractAppraisalBubbleName(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val flattened = text.replace('\n', ' ').replace('\r', ' ').replace(Regex("\\s+"), " ")
        appraisalBubbleKoRegex.find(flattened)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return it
        }
        appraisalBubbleEnRegex.find(flattened)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return it
        }
        return null
    }

    private fun isResourceNoiseLine(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        val compact = lower.filterNot { it.isWhitespace() }
        // 단, '정화된 리자몽' 처럼 이름 앞에 붙는 경우는 정화 키워드를 제거한 후 별도 판별하므로 제외하지 않는다.
        val cleanedForPurify = lower
            .replace("정화된", " ")
            .replace("정화됨", " ")
            .replace("정화되", " ")
        val compactCleaned = cleanedForPurify.filterNot { it.isWhitespace() }
        return RESOURCE_LINE_NOISE.any { kw ->
            val kwCompact = kw.filterNot { it.isWhitespace() }
            if (kw == "정화" || kw == "purify") {
                cleanedForPurify.contains(kw) || compactCleaned.contains(kwCompact)
            } else {
                lower.contains(kw) || compact.contains(kwCompact)
            }
        }
    }

    private fun sanitizeNameCandidateLines(rawLines: List<String>): List<String> {
        val out = ArrayList<String>(rawLines.size)
        val seen = HashSet<String>()
        for (line in rawLines) {
            val t = line.trim()
            if (t.isEmpty()) continue
            if (isResourceNoiseLine(t)) continue
            val n = normalizeName(t)
            if (n.length >= 2 && seen.add(n)) out.add(n)
            val stripped = t.replace(hpTrailRegex, "").replace(badgeTrailRegex, "").trim()
            if (stripped != t && stripped.isNotEmpty()) {
                val ns = normalizeName(stripped)
                if (ns.length >= 2 && seen.add(ns)) out.add(ns)
            }
        }
        return out
    }

    /**
     * Normalizes OCR text for name matching: strips gender/favorite symbols, shadow/purified
     * words and all whitespace/punctuation (keeps letters & digits, lowercased).
     */
    fun normalizeName(raw: String): String {
        var s = raw.lowercase(Locale.ROOT)
        for (w in NOISE_WORDS) s = s.replace(w, " ")
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString()
    }

    fun findByKoreanName(name: String): PokemonMeta? {
        ensureAutoLoaded()
        val n = normalizeName(name)
        if (n.isEmpty()) return null
        val candidates = _all.filter { m ->
            normalizeName(m.ko) == n ||
                normalizeName(m.baseKo) == n ||
                normalizeName(m.en) == n ||
                m.aliases.any { normalizeName(it) == n }
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareBy<PokemonMeta>(
                { if (normalizeName(it.ko) == n) 0 else 1 },
                { it.baseAliasPriority },
                { if (it.defaultForm) 0 else 1 },
                { if (it.shadow) 1 else 0 },
                { it.dex }
            )
        ).first()
    }

    /** Finds a Pokémon in the local database by Korean or English name inside OCR text. */
    fun findByName(ocrText: String): PokemonMeta? {
        if (ocrText.isBlank()) return null
        ensureAutoLoaded()
        return findByNameLines(ocrText.split('\n'))
    }

    /**
     * Line-based OCR matching: exact match first, then substring match, then fuzzy Levenshtein
     * matching against all Korean/English names (and aliases).
     *
     * [formHint]가 주어지면(예: 화면에 '알로라'가 보임) 같은 도감 번호의 해당 폼으로 바꿔 돌려준다.
     * [typeIds]가 있으면(화면에 보인 한국어 타입) 그 타입과 맞는 폼으로 자동으로 골라 준다.
     * [shadow]가 true면 같은 폼의 그림자 버전으로 바꿔 준다.
     */
    fun findByNameLines(
        rawLines: List<String>,
        formHint: String? = null,
        typeIds: List<String> = emptyList(),
        shadow: Boolean = false
    ): PokemonMeta? = findByNameRanked(
        allLines = rawLines,
        nameBandLines = emptyList(),
        fullText = rawLines.joinToString("\n"),
        formHint = formHint,
        typeIds = typeIds,
        shadow = shadow
    )

    /**
     * 다단계 진화체/유사종 정밀 매칭:
     *  - Stage 0: 평가 말풍선("이 리자드(을)를 잡은...") 최우선
     *  - Stage 1: 이름 영역(y = 25%..58%) 줄 매칭 (사탕/메가에너지/버튼 줄 제외)
     *  - Stage 2: 전체 줄 매칭 (사탕/메가에너지/버튼 줄 제외)
     * 동점/복수 후보일 때는 CP 상한 타당성 및 타입 일치 여부로 진화 단계를 구분한다.
     */
    fun findByNameRanked(
        allLines: List<String>,
        nameBandLines: List<String> = emptyList(),
        fullText: String? = null,
        formHint: String? = null,
        typeIds: List<String> = emptyList(),
        shadow: Boolean = false,
        cp: Int? = null,
        atk: Int? = null,
        def: Int? = null,
        sta: Int? = null
    ): PokemonMeta? {
        if (_all.isEmpty()) ensureAutoLoaded()
        if (_all.isEmpty()) return null

        val combinedText = fullText ?: allLines.joinToString("\n")
        val bubbleName = extractAppraisalBubbleName(combinedText)
        val found0 = (if (bubbleName != null) {
            findByNameLinesExact(listOf(bubbleName), cp, atk, def, sta, typeIds)
        } else null)
            ?: (if (nameBandLines.isNotEmpty()) {
                findByNameLinesExact(nameBandLines, cp, atk, def, sta, typeIds)
            } else null)
            ?: findByNameLinesExact(allLines, cp, atk, def, sta, typeIds)
            ?: return null

        var found = formHint?.takeIf { it.isNotBlank() }?.let { formByLabel(found0, it) ?: found0 } ?: found0
        if (typeIds.isNotEmpty()) {
            matchFormByTypes(found, typeIds)?.let { found = it }
        }
        if (shadow) {
            shadowFormOf(found)?.let { found = it }
        }
        return found
    }

    private fun plausibilityScore(
        meta: PokemonMeta,
        cp: Int?,
        atk: Int?,
        def: Int?,
        sta: Int?,
        typeIds: List<String>
    ): Int {
        var score = 0
        if (cp != null && cp >= 10) {
            val maxCp51 = IvRankCalculator.cp(meta, 15, 15, 15, 51.0)
            if (cp > maxCp51 + 5) {
                score -= 30
            } else if (atk != null && def != null && sta != null) {
                if (PowerUpCalculator.estimateLevel(meta, atk, def, sta, cp) != null) {
                    score += 20
                }
            }
        }
        if (typeIds.isNotEmpty() && meta.types.isNotEmpty()) {
            val target = typeIds.map { it.lowercase(Locale.ROOT) }.toSet()
            val mTypes = meta.types.toSet()
            score += if (mTypes == target) 12 else -8
        }
        return score
    }

    private fun findByNameLinesExact(
        rawLines: List<String>,
        cp: Int? = null,
        atk: Int? = null,
        def: Int? = null,
        sta: Int? = null,
        typeIds: List<String> = emptyList()
    ): PokemonMeta? {
        if (_all.isEmpty()) ensureAutoLoaded()
        if (_all.isEmpty()) return null
        val normLines = sanitizeNameCandidateLines(rawLines)
        if (normLines.isEmpty()) return null

        val hasDisambigContext = (cp != null && cp >= 10) || typeIds.isNotEmpty()

        // Pass 1: exact full-line match.
        val exactHits = ArrayList<MatchKey>()
        val exactSeen = HashSet<String>()
        for (norm in normLines) {
            for (key in matchKeys) {
                if (key.norm.length < norm.length) break
                if (key.norm.length == norm.length && key.norm == norm) {
                    if (exactSeen.add(key.meta.speciesId)) exactHits.add(key)
                    break
                }
            }
        }
        if (exactHits.isNotEmpty()) {
            return exactHits.sortedWith(
                compareByDescending<MatchKey> {
                    if (hasDisambigContext) plausibilityScore(it.meta, cp, atk, def, sta, typeIds) else 0
                }
                    .thenBy { it.priority }
                    .thenBy { if (it.korean) 0 else 1 }
            ).first().meta
        }

        // Pass 2: substring match (e.g. "CP3456망나뇽" or "망나뇽 수컷").
        val subHits = ArrayList<MatchKey>()
        val subSeen = HashSet<String>()
        for (norm in normLines) {
            for (key in matchKeys) {
                if (norm.contains(key.norm)) {
                    if (subSeen.add(key.meta.speciesId)) subHits.add(key)
                }
            }
        }
        if (subHits.isNotEmpty()) {
            val maxLen = subHits.maxOf { it.norm.length }
            // CP/타입 판별 근거가 있으면 충분히 긴 후보들 전체를 비교해 진화 단계를 구분한다.
            val pool = if (hasDisambigContext) {
                subHits.filter { it.norm.length >= maxOf(2, maxLen - 1) }
            } else {
                subHits.filter { it.norm.length == maxLen }
            }
            return pool.sortedWith(
                compareByDescending<MatchKey> {
                    if (hasDisambigContext) plausibilityScore(it.meta, cp, atk, def, sta, typeIds) else 0
                }
                    .thenByDescending { it.norm.length }
                    .thenBy { it.priority }
                    .thenBy { if (it.korean) 0 else 1 }
            ).first().meta
        }

        // Pass 3: fuzzy Levenshtein match (OCR typos like "망나룡", "리자트").
        data class FuzzyHit(val meta: PokemonMeta, val dist: Int, val len: Int, val priority: Int, val korean: Boolean)
        val fuzzyHits = ArrayList<FuzzyHit>()
        var minDistFound = Int.MAX_VALUE
        for (norm in normLines) {
            if (norm.any { it.isDigit() }) continue
            if (norm.length < 3 || norm.length > 24) continue
            if (UI_NOISE.any { norm.contains(normalizeName(it)) }) continue
            val minLen = maxOf(2, norm.length - 2)
            val maxLen = norm.length + 2
            for (len in minLen..maxLen) {
                val bucket = keysByLength[len] ?: continue
                for (key in bucket) {
                    if (key.norm.length < 3) continue
                    val maxDist = when {
                        key.norm.length <= 4 && norm.length <= 4 -> 1
                        key.norm.length <= 5 && norm.length <= 5 -> 1
                        else -> 2
                    }
                    val dist = levenshtein(norm, key.norm, maxDist)
                    if (dist > maxDist) continue
                    if (dist < minDistFound) minDistFound = dist
                    fuzzyHits.add(FuzzyHit(key.meta, dist, key.norm.length, key.priority, key.korean))
                }
            }
        }
        if (fuzzyHits.isEmpty()) return null
        val topFuzzy = fuzzyHits.filter { it.dist == minDistFound }
        return topFuzzy.sortedWith(
            compareByDescending<FuzzyHit> {
                if (hasDisambigContext) plausibilityScore(it.meta, cp, atk, def, sta, typeIds) else 0
            }
                .thenByDescending { it.len }
                .thenBy { it.priority }
                .thenBy { if (it.korean) 0 else 1 }
        ).first().meta
    }

    private fun levenshtein(a: String, b: String, max: Int): Int {
        if (Math.abs(a.length - b.length) > max) return max + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > max) return max + 1
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }

    /** Searchable name picker results. Blank query returns default forms ordered by Pokédex number. */
    fun search(query: String, limit: Int = 80): List<PokemonMeta> {
        ensureAutoLoaded()
        val q = normalizeName(query)
        if (q.isEmpty()) {
            return _all.filter { it.defaultForm && !it.shadow }
                .sortedWith(compareBy({ it.dex }, { if (it.mega) 1 else 0 }, { it.ko }))
                .take(limit)
        }
        val scored = ArrayList<Pair<Int, PokemonMeta>>()
        for (m in _all) {
            if (m.shadow) continue
            var best = Int.MAX_VALUE
            val keys = ArrayList<String>(4)
            keys.add(m.ko)
            keys.add(m.baseKo)
            keys.add(m.en)
            keys.addAll(m.aliases)
            for (k in keys) {
                val n = normalizeName(k)
                if (n.isEmpty()) continue
                val sc = when {
                    n == q -> 0
                    n.startsWith(q) -> 1
                    n.contains(q) -> 2
                    q.length >= 3 && n.length <= q.length + 2 && levenshtein(q, n, 1) <= 1 -> 3
                    else -> -1
                }
                if (sc in 0 until best) best = sc
            }
            if (best != Int.MAX_VALUE) scored.add(best to m)
        }
        return scored.sortedWith(
            compareBy<Pair<Int, PokemonMeta>>(
                { it.first },
                { if (it.second.defaultForm) 0 else 1 },
                { if (it.second.mega) 1 else 0 },
                { it.second.baseAliasPriority },
                { it.second.dex },
                { it.second.ko }
            )
        ).map { it.second }.take(limit)
    }

    // ------------------------------------------------------------ evolutions

    /**
     * Scanned species + all evolution descendants (BFS through PvPoke family.evolutions) +
     * Mega/Primal forms of any of those species. The scanned species always comes first.
     */
    fun evolutionCandidates(meta: PokemonMeta): List<PokemonMeta> {
        ensureAutoLoaded()
        val result = LinkedHashMap<String, PokemonMeta>()
        result[meta.speciesId] = meta
        val queue = ArrayDeque<PokemonMeta>()
        queue.add(meta)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val next = ArrayList<PokemonMeta>()
            for (evoId in cur.evolutions) {
                byId[evoId]?.let { next.add(it) }
            }
            // Some families are linked by parent -> child only.
            byParent[cur.speciesId]?.forEach { child ->
                if (!child.shadow && !child.mega) next.add(child)
            }
            for (n in next) {
                if (n.shadow) continue
                if (result.putIfAbsent(n.speciesId, n) == null) queue.add(n)
            }
        }
        // Add Mega/Primal forms for collected non-mega species.
        val baseList = result.values.toList()
        for (b in baseList) {
            val sameDex = byDex[b.dex] ?: continue
            for (f in sameDex) {
                if (f.shadow) continue
                if (f.mega && f.speciesId.startsWith(b.speciesId + "_")) {
                    result.putIfAbsent(f.speciesId, f)
                }
            }
        }
        return result.values.toList()
    }
}

/** Final recommendation type shown on the floating result card. */
enum class RecommendationType {
    PERFECT, RAID_MASTER, PVP, TRANSFER,

    /** ✨ 이로치 / 🖼️ 특별배경이라 박사행 대신 보관을 권하는 경우. */
    SHINY_BACKGROUND
}

data class Evaluation(
    val atk: Int,
    val def: Int,
    val sta: Int,
    val ivTotal: Int,
    val ivPercent: Double,
    val headline: String,
    val reason: String,
    val tierLine: String?,
    val type: RecommendationType,
    val metaFound: Boolean,
    val great: LeagueStat? = null,
    val ultra: LeagueStat? = null,
    val master: LeagueStat? = null,
    val candidates: List<CandidateResult> = emptyList(),
    val isShiny: Boolean = false,
    val hasBackground: Boolean = false,
    val formLabel: String? = null,
    val isShadow: Boolean = false,
    val isPurified: Boolean = false,
    val isDynamax: Boolean = false,
    val isGigantamax: Boolean = false,
    val isLucky: Boolean = false,
    val catchYear: Int? = null,
    val isOldCatch: Boolean = false,
    val isCostume: Boolean = false,
    val isMegaEvolved: Boolean = false,
    val actionTag: String = "",
    val shadowAdvice: String? = null,
    val legacyAdvice: String? = null,
    val cpTrapWarning: String? = null,
    val oldCatchAdvice: String? = null,
    val isTopPriorityRaid: Boolean = false
) {
    val ivPercentText: String
        get() = String.format(Locale.US, "%.1f%%", ivPercent)

    /** 보관을 권하는 이유가 특수개체(이로치/반짝/구년산/배경/다이맥스/거다이맥스/의상/메가)인지. */
    val protectedForRareFlag: Boolean get() = type == RecommendationType.SHINY_BACKGROUND

    /** 카드/기록에 붙는 배지 문자열. 없으면 null. */
    val rareBadge: String?
        get() = buildString {
            if (isMegaEvolved) append("🧬 메가")
            if (isGigantamax) {
                if (isNotEmpty()) append(" · ")
                append("🔥 거다이")
            } else if (isDynamax) {
                if (isNotEmpty()) append(" · ")
                append("⚡ 다이맥스")
            }
            if (isCostume) {
                if (isNotEmpty()) append(" · ")
                append("🎀 의상")
            }
            if (isLucky) {
                if (isNotEmpty()) append(" · ")
                append("🌟 반짝")
            }
            if (isOldCatch) {
                if (isNotEmpty()) append(" · ")
                append(catchYear?.let { "📅 ${it}년" } ?: "📅 ~2020")
            }
            if (isShiny) {
                if (isNotEmpty()) append(" · ")
                append("✨ 이로치")
            }
            if (hasBackground) {
                if (isNotEmpty()) append(" · ")
                append("🖼️ 배경")
            }
            if (isPurified) {
                if (isNotEmpty()) append(" · ")
                append("💫 정화")
            }
        }.takeIf { it.isNotEmpty() }

    /** 카드 경고/안내 박스 문구 리스트 (있을 때만 노출). */
    val alertLines: List<String>
        get() = buildList {
            oldCatchAdvice?.takeIf { it.isNotBlank() }?.let { add(it) }
            shadowAdvice?.takeIf { it.isNotBlank() }?.let { add(it) }
            cpTrapWarning?.takeIf { it.isNotBlank() }?.let { add(it) }
            legacyAdvice?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
}

object PokemonEvaluator {

    const val HEADLINE_PERFECT = "👑 100% 완벽 개체 보관"
    const val HEADLINE_RAID_TOP = "👑 최우선 육성 (공15 · 96%+)"
    const val HEADLINE_RAID = "🌟 보관 추천 (레이드 / 마스터)"
    const val HEADLINE_SHADOW_RAID = "👤 그림자 육성 추천 (공격 +20%)"
    const val HEADLINE_PVP = "⚔️ 배틀리그 유망주"
    const val HEADLINE_TRANSFER = "🗑️ 박사행 / 교환 추천"
    const val HEADLINE_SHINY_KEEP = "💎 특수개체 보관 / 교환 추천"

    fun tierLabel(tier: String): String = when (tier) {
        "S", "A", "B", "C", "D" -> "${tier}티어"
        else -> "없음"
    }

    private fun thresholdTierLabel(tier: String): String =
        if (tier == EvaluatorSettings.TIER_ALL) "전체" else "${tier}티어+"

    private fun formatLv(value: Double): String =
        if (Math.abs(value - Math.round(value)) < 0.01) Math.round(value).toInt().toString()
        else String.format(Locale.US, "%.1f", value)

    private fun leagueStatFor(meta: PokemonMeta, league: League, atk: Int, def: Int, sta: Int, ivPercent: Double): LeagueStat {
        val rank = if (league.cpCap != null) {
            IvRankCalculator.rankForCap(meta, atk, def, sta, league.cpCap)
        } else {
            null
        }
        return LeagueStat(
            league = league,
            meta = meta,
            ivRank = rank,
            metaRank = PokemonDatabase.ranking(league, meta.speciesId),
            ivPercent = ivPercent
        )
    }

    private fun pickBest(candidates: List<CandidateResult>, league: League): LeagueStat? {
        if (candidates.isEmpty()) return null
        val stats = candidates.map {
            when (league) {
                League.GREAT -> it.great
                League.ULTRA -> it.ultra
                League.MASTER -> it.master
            }
        }
        val ranked = stats.filter { it.metaRank != null }
        if (ranked.isNotEmpty()) {
            return ranked.sortedWith(
                compareBy<LeagueStat>(
                    { PokemonDatabase.tierOrder(it.metaTier) },
                    { it.metaRank!!.rank },
                    { -(it.rankPercent ?: -1.0) }
                )
            ).first()
        }
        return stats.sortedWith(
            compareByDescending<LeagueStat> { it.rankPercent ?: -1.0 }
                .thenBy { it.meta.baseAliasPriority }
        ).first()
    }

    private fun buildShadowAdvice(
        meta: PokemonMeta,
        atk: Int,
        def: Int,
        sta: Int,
        raidTop: Boolean,
        pvpMetaUseful: Boolean
    ): String? {
        if (!meta.shadow) return null
        val total = atk + def + sta
        val pA = minOf(15, atk + 2)
        val pD = minOf(15, def + 2)
        val pS = minOf(15, sta + 2)
        val pTotal = pA + pD + pS
        val pPct = String.format(Locale.US, "%.1f%%", pTotal / 45.0 * 100.0)
        return buildString {
            if (raidTop || pvpMetaUseful) {
                append("🚫 정화 금지 (그림자 공격 +20% 유지)")
            } else {
                append("👤 그림자 개체")
            }
            if (pTotal == 45 && total < 45) {
                append(" · ✨ 정화 시 100% 가능 (성능 유지 vs 도감 100% 선택)")
            } else if (total < 45) {
                append("\n⚠️ 정화해도 100% 불가 (정화 시 ${pA}/${pD}/${pS} · ${pPct})")
            }
        }
    }

    private fun buildCpTrapWarning(stats: List<LeagueStat>, cfg: EvaluatorConfig): String? {
        val trap = stats.firstOrNull { st ->
            val r = st.ivRank ?: return@firstOrNull false
            r.isCpCapTrap && cfg.allowsPvpTier(st.metaTier)
        } ?: return null
        val r = trap.ivRank!!
        val pct = String.format(Locale.US, "%.1f%%", r.percentOfBest)
        val nextCp = r.nextLevelCp ?: return null
        return "⚠️ CP 상한 함정: ${trap.league.label} Lv ${formatLv(r.level)} CP ${r.cp} 멈춤 (+0.5Lv CP $nextCp 초과 · 효율 $pct)"
    }

    private fun isPvpSpread(atk: Int, def: Int, sta: Int, stat: LeagueStat): Boolean {
        val r = stat.ivRank
        if (r?.isXlSpecies == true) {
            return r.percentOfBest >= 96.5
        }
        val lowAttack = atk <= 5 && def + sta >= 22
        val midLowHighBulk = atk <= 7 && def >= 13 && sta >= 13 && (r?.percentOfBest ?: 0.0) >= 98.0
        return lowAttack || midLowHighBulk
    }

    /**
     * v3.0.0 정밀 평가:
     * - 100%: PERFECT
     * - 공격 15 + 96~100% (43~45/45): 최우선 육성 (RAID_MASTER, isTopPriorityRaid=true)
     * - 배틀리그: 티어 + 순위 + 실제 스탯 효율(percentOfBest) + CP 상한 함정 감별 + 저공격 우선 (XL 예외)
     * - 그림자: 레이드 유효 종 보정 + 정화 금지/정화 100% 불가 경고
     * - 89% 이하(<=40/45) 일반 개체: 박사행 (TRANSFER)
     * - 특수개체(거다이/다이맥스/스페셜배경/이로치): 보호 ON 시 박사행 차단 + 소장/교환 태그
     * - 특전기술(레거시): 미진화 단계 시 진화 보류 알림
     */
    fun evaluate(
        meta: PokemonMeta?,
        atkIn: Int,
        defIn: Int,
        staIn: Int,
        config: EvaluatorConfig = EvaluatorSettings.current(),
        isShiny: Boolean = false,
        hasBackground: Boolean = false,
        isPurified: Boolean = false,
        isDynamax: Boolean = false,
        isGigantamax: Boolean = false,
        isLucky: Boolean = false,
        catchYear: Int? = null,
        isOldCatch: Boolean = false,
        isCostume: Boolean = false,
        isMegaEvolved: Boolean = false
    ): Evaluation {
        val cfg = EvaluatorSettings.sanitize(config)
        val atk = atkIn.coerceIn(0, 15)
        val def = defIn.coerceIn(0, 15)
        val sta = staIn.coerceIn(0, 15)
        val total = atk + def + sta
        val percent = total / 45.0 * 100.0
        val pctText = String.format(Locale.US, "%.1f%%", percent)
        val highIv = cfg.isHighIv(percent / 100.0)
        val effectiveOldCatch = isOldCatch || cfg.isOldCatchYear(catchYear)
        val effectiveMegaEvolved = isMegaEvolved || (meta?.isMegaOrPrimal == true)

        if (meta == null) {
            return protectRare(
                evaluateUnknown(atk, def, sta, total, percent, pctText, cfg),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        val isShadow = meta.shadow && !isPurified
        val candidates = PokemonDatabase.evolutionCandidates(meta).map { c ->
            CandidateResult(
                meta = c,
                great = leagueStatFor(c, League.GREAT, atk, def, sta, percent),
                ultra = leagueStatFor(c, League.ULTRA, atk, def, sta, percent),
                master = leagueStatFor(c, League.MASTER, atk, def, sta, percent)
            )
        }
        val great = pickBest(candidates, League.GREAT)!!
        val ultra = pickBest(candidates, League.ULTRA)!!
        val master = pickBest(candidates, League.MASTER)!!

        val greatTier = great.metaTier
        val ultraTier = ultra.metaTier
        val masterTier = master.metaTier
        val raidTier = PokemonDatabase.raidTierFor(master.meta.baseAtk)

        val tierLine = "레이드 ${tierLabel(raidTier)} · 슈퍼 ${tierLabel(greatTier ?: "-")} · 하이퍼 ${tierLabel(ultraTier ?: "-")} · 마스터 ${tierLabel(masterTier ?: "-")}"

        val raidTop = cfg.allowsRaidTier(raidTier)
        val masterTop = cfg.allowsPvpTier(masterTier)
        val pvpMetaUseful = cfg.allowsPvpTier(greatTier) || cfg.allowsPvpTier(ultraTier)

        val cpTrapWarning = buildCpTrapWarning(listOf(great, ultra), cfg)
        val shadowAdvice = if (isShadow) buildShadowAdvice(meta, atk, def, sta, raidTop, pvpMetaUseful) else null
        val legacyAdvice = LegacyMoveDatabase.findAdvice(meta)?.compactLine

        // 배틀리그 정밀판정: 티어 + 순위 + 실제 스탯 효율 + CP 함정 배제 + 저공격 우선 (XL 종 예외)
        val pvpTarget = listOf(great, ultra)
            .filter { st ->
                val r = st.ivRank
                cfg.allowsPvpTier(st.metaTier) &&
                    cfg.allowsPvpRank(r?.rank) &&
                    cfg.allowsPvpStatPct(r?.percentOfBest) &&
                    r?.isCpCapTrap != true &&
                    isPvpSpread(atk, def, sta, st)
            }
            .minWithOrNull(
                compareBy<LeagueStat>(
                    { PokemonDatabase.tierOrder(it.metaTier) },
                    { it.metaRank?.rank ?: Int.MAX_VALUE },
                    { -(it.rankPercent ?: -1.0) }
                )
            )
        val pvpTop = pvpTarget != null

        fun evolvedSuffix(stat: LeagueStat): String =
            if (stat.meta.speciesId != meta.speciesId) " (진화 후 ${stat.meta.ko})" else ""

        fun result(
            headline: String,
            reason: String,
            type: RecommendationType,
            actionTag: String,
            isTopPriorityRaid: Boolean = false
        ) = Evaluation(
            atk = atk, def = def, sta = sta,
            ivTotal = total, ivPercent = percent,
            headline = headline, reason = reason, tierLine = tierLine,
            type = type, metaFound = true,
            great = great, ultra = ultra, master = master,
            candidates = candidates,
            formLabel = meta.formLabel,
            isShadow = isShadow,
            isPurified = isPurified,
            isDynamax = isDynamax,
            isGigantamax = isGigantamax,
            actionTag = actionTag,
            shadowAdvice = shadowAdvice,
            legacyAdvice = legacyAdvice,
            cpTrapWarning = cpTrapWarning,
            isTopPriorityRaid = isTopPriorityRaid
        )

        // 1) 100% 완벽 개체
        if (total == 45) {
            val reason = when {
                raidTop || masterTop -> {
                    val parts = buildList {
                        if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                        if (masterTop) add("마스터 ${tierLabel(masterTier!!)}")
                    }.joinToString(" · ")
                    "100% 완벽 개체! $parts${evolvedSuffix(master)}"
                }
                pvpTop -> "100% 완벽 개체! 최우선 보관 추천"
                else -> "희소한 100% 완벽 개체 · 무조건 보관"
            }
            return protectRare(
                result(HEADLINE_PERFECT, reason, RecommendationType.PERFECT, "최우선 보관", isTopPriorityRaid = true),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        // 2) 최우선 레이드/마스터 개체: 공격 15 + 96~100% (43~44/45)
        if (atk == 15 && total >= 43) {
            val tierText = buildList {
                if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                if (masterTop) add("마스터 ${tierLabel(masterTier!!)}")
            }.joinToString(" · ").ifEmpty { "레이드 ${tierLabel(raidTier)}" }
            val reason = "$tierText · 공15 고효율($total/45 · $pctText) 최우선 육성!${evolvedSuffix(master)}"
            return protectRare(
                result(HEADLINE_RAID_TOP, reason, RecommendationType.RAID_MASTER, "최우선 육성", isTopPriorityRaid = true),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        // 3) 배틀리그 정밀판정 통과 (슈퍼/하이퍼, 함정 제외, 저공격 우선)
        if (pvpTop) {
            val target = pvpTarget!!
            val r = target.ivRank
            val rankStr = r?.let {
                val eff = String.format(Locale.US, "%.1f%%", it.percentOfBest)
                "${target.league.label} #${it.rank} (효율 $eff)"
            } ?: target.league.label
            val spreadLabel = if (r?.isXlSpecies == true) "XL 고효율" else "저공고방체"
            val reason = "${tierLabel(target.metaTier!!)} · $rankStr · $spreadLabel($atk/$def/$sta)${evolvedSuffix(target)}"
            return protectRare(
                result(HEADLINE_PVP, reason, RecommendationType.PVP, "배틀리그"),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        // 4) 그림자 레이드 보정: 공격 +20% 효율이므로 낮은 개체값도 일반 고개체보다 우수
        if (isShadow && raidTop && ((atk >= 12 && total >= 35) || total >= 37)) {
            val reason = "그림자 공격 +20% · 레이드 ${tierLabel(raidTier)} ($atk/$def/$sta · $pctText)${evolvedSuffix(master)}"
            return protectRare(
                result(HEADLINE_SHADOW_RAID, reason, RecommendationType.RAID_MASTER, "그림자 육성"),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        // 5) 일반 레이드/마스터 보관 (기본 91%+, 89% 이하 일반 개체 박사행)
        val tierOk = raidTop || masterTop
        val normalHighKeep = tierOk && highIv && total >= 41 && (atk >= 13 || total >= 42)
        if (normalHighKeep) {
            val parts = buildList {
                if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                if (masterTop) add("마스터 ${tierLabel(masterTier!!)}")
            }.joinToString(" · ")
            val reason = "$parts · 공$atk ($total/45 · $pctText) 예비 육성/보관${evolvedSuffix(master)}"
            return protectRare(
                result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER, "보관 추천"),
                cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
            )
        }

        // 6) 박사행 / 교환
        val reason = when {
            cpTrapWarning != null && total <= 40 -> "$pctText ($total/45) · 89% 이하 일반 개체 (CP 상한 함정) · 박사행/교환 추천"
            cpTrapWarning != null -> "CP 상한 함정 개체 ($atk/$def/$sta · $pctText) · 정리 권장"
            total <= 40 -> "$pctText ($total/45) · 89% 이하 일반 개체 · 박사행/교환 추천"
            highIv && !tierOk -> "$pctText ($total/45) · 레이드/배틀 티어 기준 미달 · 정리 추천"
            else -> "$pctText ($total/45) · 공15·고개체 기준(${cfg.minHighIvPercent}%) 미달"
        }
        return protectRare(
            result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER, "박사행"),
            cfg, isShiny, hasBackground, isPurified, isDynamax, isGigantamax, isLucky, catchYear, effectiveOldCatch, isCostume, effectiveMegaEvolved, meta, total, pctText
        )
    }

    private fun evaluateUnknown(
        atk: Int, def: Int, sta: Int, total: Int, percent: Double, pctText: String, cfg: EvaluatorConfig
    ): Evaluation {
        fun result(headline: String, reason: String, type: RecommendationType, tag: String, top: Boolean = false) =
            Evaluation(
                atk = atk, def = def, sta = sta,
                ivTotal = total, ivPercent = percent,
                headline = headline, reason = reason, tierLine = null,
                type = type, metaFound = false, actionTag = tag, isTopPriorityRaid = top
            )
        val highIv = cfg.isHighIv(percent / 100.0)
        if (total == 45) {
            return result(HEADLINE_PERFECT, "희소한 100% 완벽 개체 · 무조건 보관", RecommendationType.PERFECT, "최우선 보관", true)
        }
        if (atk == 15 && total >= 43) {
            return result(HEADLINE_RAID_TOP, "공15 · $pctText 최우선 육성 구간", RecommendationType.RAID_MASTER, "최우선 육성", true)
        }
        if (atk <= 5 && def + sta >= 22 && total >= 24) {
            return result(HEADLINE_PVP, "저공고방체($atk/$def/$sta) · 배틀리그 후보", RecommendationType.PVP, "배틀리그")
        }
        if (highIv && total >= 41 && (atk >= 13 || total >= 42)) {
            return result(HEADLINE_RAID, "고개체($total/45 · $pctText) · 보관 추천", RecommendationType.RAID_MASTER, "보관 추천")
        }
        val reason = if (total <= 40) {
            "$pctText ($total/45) · 89% 이하 일반 개체 · 박사행/교환 추천"
        } else {
            "$pctText ($total/45) · 기준(${cfg.minHighIvPercent}%) 미달"
        }
        return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER, "박사행")
    }

    /**
     * 특수개체 예외 보호: 메가진화 보유 / 거다이맥스 / 다이맥스 / 의상 / 반짝반짝 / ~2020 포획 / 스페셜 배경 / 이로치.
     * 보호 설정이 ON이고 판정이 박사행이면 보관/소장/반짝교환용으로 전환한다.
     */
    private fun protectRare(
        eval: Evaluation,
        cfg: EvaluatorConfig,
        isShiny: Boolean,
        hasBackground: Boolean,
        isPurified: Boolean,
        isDynamax: Boolean,
        isGigantamax: Boolean,
        isLucky: Boolean,
        catchYear: Int?,
        isOldCatch: Boolean,
        isCostume: Boolean,
        isMegaEvolved: Boolean,
        meta: PokemonMeta?,
        total: Int,
        pctText: String
    ): Evaluation {
        val oldCatchAdvice = if (isOldCatch) {
            val yLabel = catchYear?.let { "${it}년" } ?: "~${cfg.oldCatchMaxYear}년"
            "📅 $yLabel 포획! 확정 반짝반짝 교환용 · 절대 박사행 금지"
        } else {
            null
        }
        val flagged = eval.copy(
            isShiny = isShiny,
            hasBackground = hasBackground,
            isPurified = isPurified,
            isDynamax = isDynamax,
            isGigantamax = isGigantamax,
            isLucky = isLucky,
            catchYear = catchYear,
            isOldCatch = isOldCatch,
            isCostume = isCostume,
            isMegaEvolved = isMegaEvolved,
            oldCatchAdvice = oldCatchAdvice,
            formLabel = eval.formLabel ?: meta?.formLabel
        )
        if (!cfg.protectShinyAndBackground) return flagged
        val hasSpecial = isShiny || hasBackground || isDynamax || isGigantamax || isLucky || isOldCatch || isCostume || isMegaEvolved
        if (!hasSpecial) return flagged
        if (flagged.type != RecommendationType.TRANSFER) return flagged

        val yearLabel = catchYear?.let { "${it}년" } ?: "~${cfg.oldCatchMaxYear}년"
        val tags = buildList {
            if (isMegaEvolved) add("🧬 메가진화 보유")
            if (isGigantamax) add("🔥 거다이맥스")
            else if (isDynamax) add("⚡ 다이맥스")
            if (isCostume) add("🎀 의상")
            if (isLucky) add("🌟 반짝반짝")
            if (isOldCatch) add("📅 $yearLabel 포획")
            if (hasBackground) add("🖼️ 스페셜 배경")
            if (isShiny) add("✨ 이로치")
        }.joinToString(" · ")

        val actionTag = when {
            isMegaEvolved -> "메가 보유"
            isOldCatch -> "반짝교환용"
            isLucky -> "소장/육성"
            isGigantamax || isCostume || hasBackground -> "소장/보관"
            isShiny -> "보관/교환"
            else -> "보관 추천"
        }
        val headline = when {
            isMegaEvolved -> "🧬 메가진화 보유 개체 보관"
            isOldCatch -> "📅 $yearLabel 포획 보관 (반짝교환용)"
            isLucky -> "🌟 반짝반짝 보관 추천 (모래 50% 할인)"
            isGigantamax -> "🔥 거다이맥스 보관 추천"
            isDynamax -> "⚡ 다이맥스 보관 추천"
            isCostume -> "🎀 의상 포켓몬 소장 추천"
            hasBackground -> "🖼️ 스페셜 배경 소장 추천"
            else -> "✨ 이로치 보관 / 교환 추천"
        }
        val reason = "$tags 보호 중 · 개체값 $total/45 ($pctText) · 박사행 대신 $actionTag"
        return flagged.copy(
            headline = headline,
            reason = reason,
            type = RecommendationType.SHINY_BACKGROUND,
            actionTag = actionTag
        )
    }
}
