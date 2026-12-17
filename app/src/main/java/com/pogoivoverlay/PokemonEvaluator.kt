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
     * 결과 카드의 폼 선택 칩에 넣을 후보들.
     * 같은 도감 번호에 일반/알로라/가라르/히스이/팔데아/그림자가 있으면 모두 모은다.
     */
    fun formOptions(meta: PokemonMeta): List<PokemonMeta> {
        ensureAutoLoaded()
        val sameDex = byDex[meta.dex] ?: return listOf(meta)
        val out = ArrayList<PokemonMeta>(6)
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
     * [formHint]가 주우면(예: 화면에 '알로라'가 보임) 같은 도감 번호의 해당 폼으로 바꿔 돌려준다.
     * [typeIds]가 있으면(화면에 보인 한국어 타입) 그 타입과 맞는 폼으로 자동으로 골라 준다.
     * [shadow]가 true면 같은 폼의 그림자 버전으로 바꿔 준다.
     */
    fun findByNameLines(
        rawLines: List<String>,
        formHint: String? = null,
        typeIds: List<String> = emptyList(),
        shadow: Boolean = false
    ): PokemonMeta? {
        val found0 = findByNameLinesExact(rawLines) ?: return null
        var found = formHint?.takeIf { it.isNotBlank() }?.let { formByLabel(found0, it) ?: found0 } ?: found0
        if (typeIds.isNotEmpty()) {
            matchFormByTypes(found, typeIds)?.let { found = it }
        }
        if (shadow) {
            shadowFormOf(found)?.let { found = it }
        }
        return found
    }

    private fun findByNameLinesExact(rawLines: List<String>): PokemonMeta? {
        if (_all.isEmpty()) ensureAutoLoaded()
        if (_all.isEmpty()) return null
        val normLines = ArrayList<String>()
        for (line in rawLines) {
            val t = line.trim()
            if (t.isEmpty()) continue
            val n = normalizeName(t)
            if (n.length >= 2) normLines.add(n)
        }
        if (normLines.isEmpty()) return null

        // Pass 1: exact full-line match.
        var best: MatchKey? = null
        for (norm in normLines) {
            for (key in matchKeys) {
                if (key.norm.length < norm.length) break
                if (key.norm.length == norm.length && key.norm == norm) {
                    if (best == null || key.priority < best.priority ||
                        (key.priority == best.priority && key.korean && !best.korean)
                    ) {
                        best = key
                    }
                    break
                }
            }
        }
        best?.let { return it.meta }

        // Pass 2: substring match (e.g. "CP3456망나뇽" or "망나뇽 수컷").
        best = null
        for (norm in normLines) {
            for (key in matchKeys) {
                if (best != null && key.norm.length < best.norm.length) break
                if (norm.contains(key.norm)) {
                    if (best == null || key.norm.length > best.norm.length ||
                        (key.norm.length == best.norm.length && key.priority < best.priority) ||
                        (key.norm.length == best.norm.length && key.priority == best.priority && key.korean && !best.korean)
                    ) {
                        best = key
                    }
                }
            }
        }
        best?.let { return it.meta }

        // Pass 3: fuzzy Levenshtein match (OCR typos like "망나룡").
        var bestMeta: PokemonMeta? = null
        var bestDist = Int.MAX_VALUE
        var bestLen = -1
        var bestPriority = Int.MAX_VALUE
        var bestKorean = false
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
                    val better = when {
                        dist < bestDist -> true
                        dist > bestDist -> false
                        key.norm.length > bestLen -> true
                        key.norm.length < bestLen -> false
                        key.priority < bestPriority -> true
                        key.priority > bestPriority -> false
                        key.korean && !bestKorean -> true
                        else -> false
                    }
                    if (better) {
                        bestDist = dist
                        bestLen = key.norm.length
                        bestPriority = key.priority
                        bestKorean = key.korean
                        bestMeta = key.meta
                    }
                }
            }
        }
        return bestMeta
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
    val formLabel: String? = null
) {
    val ivPercentText: String
        get() = String.format(Locale.US, "%.1f%%", ivPercent)

    /** 보관을 권하는 이유가 이로치/특별배경인지. */
    val protectedForRareFlag: Boolean get() = type == RecommendationType.SHINY_BACKGROUND

    /** 카드/기록에 붙는 배지 문자열(예: "✨ 이로치 · 🖼️ 배경"). 없으면 null. */
    val rareBadge: String?
        get() = buildString {
            if (isShiny) append("✨ 이로치")
            if (hasBackground) {
                if (isNotEmpty()) append(" · ")
                append("🖼️ 배경")
            }
        }.takeIf { it.isNotEmpty() }
}

object PokemonEvaluator {

    const val HEADLINE_PERFECT = "✨ 100% / 고개체 보관"
    const val HEADLINE_RAID = "🌟 보관 추천 (레이드 / 마스터리그)"
    const val HEADLINE_PVP = "⚔️ 배틀리그 유망주 (슈퍼 / 하이퍼리그)"
    const val HEADLINE_TRANSFER = "🔄 사탕 / 교환 / 박사행 추천"
    const val HEADLINE_SHINY_KEEP = "✨ 이로치 / 배경 보관 추천"

    fun tierLabel(tier: String): String = when (tier) {
        "S", "A", "B", "C", "D" -> "${tier}티어"
        else -> "없음"
    }

    private fun thresholdTierLabel(tier: String): String =
        if (tier == EvaluatorSettings.TIER_ALL) "전체 티어" else "${tier}티어 이상"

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
        // Prefer species that actually have PvPoke meta ranking data, sorted by tier -> rank.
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
        // No meta ranking data: highest IV rank percent (or scanned species).
        return stats.sortedWith(
            compareByDescending<LeagueStat> { it.rankPercent ?: -1.0 }
                .thenBy { it.meta.baseAliasPriority }
        ).first()
    }

    /**
     * Evaluates IV spread against Great/Ultra/Master leagues (exact stat product rank +
     * PvPoke meta rank/tier) including evolution candidates.
     *
     * [config]의 기준선(고개체 %, PvP 순위/티어, 레이드 티어)을 그대로 적용하고,
     * [isShiny] / [hasBackground]가 켜져 있고 보호 설정이 켜져 있으면 절대 박사행을 권하지 않는다.
     */
    fun evaluate(
        meta: PokemonMeta?,
        atkIn: Int,
        defIn: Int,
        staIn: Int,
        config: EvaluatorConfig = EvaluatorSettings.current(),
        isShiny: Boolean = false,
        hasBackground: Boolean = false
    ): Evaluation {
        val cfg = EvaluatorSettings.sanitize(config)
        val atk = atkIn.coerceIn(0, 15)
        val def = defIn.coerceIn(0, 15)
        val sta = staIn.coerceIn(0, 15)
        val total = atk + def + sta
        val percent = total / 45.0 * 100.0
        val pctText = String.format(Locale.US, "%.1f%%", percent)
        val highIv = cfg.isHighIv(percent / 100.0)

        if (meta == null) {
            return protectRare(
                evaluateUnknown(atk, def, sta, total, percent, pctText, cfg),
                cfg, isShiny, hasBackground, meta, total, pctText
            )
        }

        val candidates = PokemonDatabase.evolutionCandidates(meta).map { c ->
            CandidateResult(
                meta = c,
                great = leagueStatFor(c, League.GREAT, atk, def, sta, percent),
                ultra = leagueStatFor(c, League.ULTRA, atk, def, sta, percent),
                master = leagueStatFor(c, League.MASTER, atk, def, sta, percent)
            )
        }
        val great = pickBest(candidates, League.GREAT)
        val ultra = pickBest(candidates, League.ULTRA)
        val master = pickBest(candidates, League.MASTER)

        val bestGreat = great!!
        val bestUltra = ultra!!
        val bestMaster = master!!
        val greatTier = bestGreat.metaTier
        val ultraTier = bestUltra.metaTier
        val masterTier = bestMaster.metaTier
        val raidTier = PokemonDatabase.raidTierFor(bestMaster.meta.baseAtk)

        val tierLine = buildString {
            append("레이드 ${tierLabel(raidTier)}")
            append(" · 슈퍼 ${tierLabel(greatTier ?: "-")}")
            append(" · 하이퍼 ${tierLabel(ultraTier ?: "-")}")
            append(" · 마스터 ${tierLabel(masterTier ?: "-")}")
        }

        val raidTop = cfg.allowsRaidTier(raidTier)
        val masterTop = cfg.allowsPvpTier(masterTier)
        // 슈퍼·하이퍼 중 '기준 티어'와 '기준 개체값 순위'를 모두 통과한 가장 좋은 리그를 PvP 대상으로 삼는다.
        val pvpTarget = listOf(bestGreat, bestUltra)
            .filter { cfg.allowsPvpTier(it.metaTier) && cfg.allowsPvpRank(it.ivRank?.rank) }
            .minWithOrNull(
                compareBy<LeagueStat>(
                    { PokemonDatabase.tierOrder(it.metaTier) },
                    { it.metaRank?.rank ?: Int.MAX_VALUE },
                    { -(it.rankPercent ?: -1.0) }
                )
            )
        val pvpTop = pvpTarget != null

        val pvpTierBest = pvpTarget?.let { "${it.league.label} ${tierLabel(it.metaTier!!)}" }.orEmpty()

        fun evolvedSuffix(stat: LeagueStat): String =
            if (stat.meta.speciesId != meta.speciesId) " (진화 후 ${stat.meta.ko})" else ""

        val lowAttack = atk <= 5
        val strongBulk = def >= 12 && sta >= 12
        val pvpSpread = (lowAttack && def + sta >= 22) || (atk <= 8 && strongBulk)
        val raidSpread = total >= 37 || (atk >= 13 && total >= 33)
        val masterSpread = atk >= 13 && def >= 12 && sta >= 12

        fun result(headline: String, reason: String, type: RecommendationType) = Evaluation(
            atk = atk, def = def, sta = sta,
            ivTotal = total, ivPercent = percent,
            headline = headline, reason = reason, tierLine = tierLine,
            type = type, metaFound = true,
            great = bestGreat, ultra = bestUltra, master = bestMaster,
            candidates = candidates,
            formLabel = meta.formLabel
        )

        // 1) 100%
        if (total == 45) {
            val reason = when {
                raidTop || masterTop -> {
                    val parts = buildList {
                        if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                        if (masterTop) add("마스터리그 ${tierLabel(masterTier!!)}")
                    }.joinToString(" · ")
                    "100% 개체! $parts${evolvedSuffix(bestMaster)} · 최우선 강화 추천!"
                }
                pvpTop -> "100% 개체! ${pvpTierBest}에서도 최상급이라 소중히 보관 추천!"
                else -> "100% 개체값! 희소한 완벽 개체라 소중히 보관하세요."
            }
            return protectRare(
                result(HEADLINE_PERFECT, reason, RecommendationType.PERFECT),
                cfg, isShiny, hasBackground, meta, total, pctText
            )
        }

        // 2) Top PvP meta (Great/Ultra, including evolutions) + low attack / high bulk spread
        if (pvpTop && pvpSpread && !(masterTop && masterSpread)) {
            val target = pvpTarget!!
            val rankPart = target.ivRank?.let {
                "${target.league.label} 개체값 #${it.rank} (기준 #${cfg.maxPvpRank} 이내)"
            } ?: "개체값 순위 정보 없음"
            val reason = "$pvpTierBest · $rankPart · 저공고방체($atk/$def/$sta) 배틀용 개체!${evolvedSuffix(target)}"
            return protectRare(
                result(HEADLINE_PVP, reason, RecommendationType.PVP),
                cfg, isShiny, hasBackground, meta, total, pctText
            )
        }

        // 3) Raid / Master League candidate (설정한 레이드·메타 티어 기준)
        val tierOk = raidTop || masterTop
        val raidOk = tierOk && (
            (raidTop && raidSpread) ||
                (raidTop && atk >= 13 && total >= 30) ||
                (masterTop && masterSpread && total >= 33) ||
                (highIv && total >= 33)
            )
        if (raidOk) {
            val parts = buildList {
                if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                if (masterTop) add("마스터리그 ${tierLabel(masterTier!!)}")
            }.joinToString(" · ")
            val tail = when {
                atk >= 13 && total >= 37 -> "공${atk} 고개체라 강화 추천!${evolvedSuffix(bestMaster)}"
                atk >= 10 -> "공${atk} 준수한 개체라 레이드 딜러로 추천!${evolvedSuffix(bestMaster)}"
                else -> "개체값 $total/45로 충분히 활용 가능!"
            }
            return protectRare(
                result(HEADLINE_RAID, "$parts · $tail", RecommendationType.RAID_MASTER),
                cfg, isShiny, hasBackground, meta, total, pctText
            )
        }

        // 4) 기준보다 낮은 티어지만 고개체면 서브 딜러로 남겨 둘 만하다고 알려 준다.
        //    (사용자가 기준을 A/S로 올렸을 때 B티어 고개체를 완전히 버리지 않도록)
        val stricterRaid = EvaluatorConfig.tierRank(cfg.minRaidTier) < PokemonDatabase.tierOrder("B") &&
            cfg.minRaidTier != EvaluatorSettings.TIER_ALL
        val stricterPvp = EvaluatorConfig.tierRank(cfg.minPvpMetaTier) < PokemonDatabase.tierOrder("B") &&
            cfg.minPvpMetaTier != EvaluatorSettings.TIER_ALL
        val decentRaid = stricterRaid && raidTier == "B" && highIv
        val decentMaster = stricterPvp && masterTier == "B" && masterSpread && highIv
        if (decentRaid || decentMaster) {
            val reason = if (decentRaid) {
                "레이드 B티어 · 고개체($total/45)라 서브 딜러로 활용 가능! (레이드 기준 ${thresholdTierLabel(cfg.minRaidTier)})"
            } else {
                "마스터리그 B티어 · 고개체($atk/$def/$sta)로 활용 가능! (배틀 기준 ${thresholdTierLabel(cfg.minPvpMetaTier)})"
            }
            return protectRare(
                result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER),
                cfg, isShiny, hasBackground, meta, total, pctText
            )
        }

        val thresholdLine = "기준: 고개체 ${cfg.minHighIvPercent}% · 레이드 ${thresholdTierLabel(cfg.minRaidTier)} · " +
            "배틀 ${thresholdTierLabel(cfg.minPvpMetaTier)}/개체값 #${cfg.maxPvpRank}"
        val reason = if (highIv) {
            "개체값 $total/45($pctText) · $thresholdLine 에 못 미쳐 교환·사탕 정리 추천"
        } else {
            "개체값 $total/45($pctText) · 고개체 기준(${cfg.minHighIvPercent}%) 미만이라 교환·사탕 정리 추천"
        }
        return protectRare(
            result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER),
            cfg, isShiny, hasBackground, meta, total, pctText
        )
    }

    private fun evaluateUnknown(
        atk: Int, def: Int, sta: Int, total: Int, percent: Double, pctText: String, cfg: EvaluatorConfig
    ): Evaluation {
        fun result(headline: String, reason: String, type: RecommendationType) = Evaluation(
            atk = atk, def = def, sta = sta,
            ivTotal = total, ivPercent = percent,
            headline = headline, reason = reason, tierLine = null,
            type = type, metaFound = false
        )
        val highIv = cfg.isHighIv(percent / 100.0)
        val lowAttack = atk <= 5
        val strongBulk = def >= 12 && sta >= 12
        val pvpSpread = (lowAttack && def + sta >= 22) || (atk <= 8 && strongBulk)
        val raidSpread = total >= 37 || (atk >= 13 && total >= 33)
        if (total == 45) {
            return result(HEADLINE_PERFECT, "100% 개체값! 희소한 완벽 개체라 소중히 보관하세요.", RecommendationType.PERFECT)
        }
        if (lowAttack && def + sta >= 22 && total >= 24) {
            return result(HEADLINE_PVP, "저공고방체($atk/$def/$sta) · 슈퍼·하이퍼리그 배틀용 후보!", RecommendationType.PVP)
        }
        if (raidSpread && highIv) {
            val reason = if (atk >= 13) {
                "고개체($total/45) · 공${atk}로 레이드·마스터리그에서 활약 가능!"
            } else {
                "고개체($total/45) · 레이드·마스터리그용으로 준수!"
            }
            return result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER)
        }
        if (pvpSpread) {
            return result(HEADLINE_PVP, "저공고방체($atk/$def/$sta) · 슈퍼·하이퍼리그 배틀용 후보!", RecommendationType.PVP)
        }
        val reason = if (highIv) {
            "개체값 $total/45($pctText) · 레이드 주력으로는 아쉬워 교환·사탕 추천"
        } else {
            "개체값 $total/45($pctText) · 고개체 기준(${cfg.minHighIvPercent}%) 미만이라 사탕·교환 추천"
        }
        return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER)
    }

    /**
     * 이로치·특별배경 보호: 보호 설정이 켜져 있으면 박사행/교환 추천을
     * "✨ 이로치 / 배경 보관 추천"으로 바꾼다.
     */
    private fun protectRare(
        eval: Evaluation,
        cfg: EvaluatorConfig,
        isShiny: Boolean,
        hasBackground: Boolean,
        meta: PokemonMeta?,
        total: Int,
        pctText: String
    ): Evaluation {
        val flagged = eval.copy(
            isShiny = isShiny,
            hasBackground = hasBackground,
            formLabel = eval.formLabel ?: meta?.formLabel
        )
        if (!cfg.protectShinyAndBackground) return flagged
        if (!(isShiny || hasBackground)) return flagged
        if (flagged.type != RecommendationType.TRANSFER) return flagged
        val tag = buildString {
            if (isShiny) append("✨ 이로치")
            if (hasBackground) {
                if (isNotEmpty()) append(" · ")
                append("🖼️ 특별배경")
            }
        }
        val reason = "$tag 보호 중! 개체값 $total/45($pctText) · 박사행 대신 보관 추천 (${flagged.reason})"
        return flagged.copy(
            headline = HEADLINE_SHINY_KEEP,
            reason = reason,
            type = RecommendationType.SHINY_BACKGROUND
        )
    }
}
