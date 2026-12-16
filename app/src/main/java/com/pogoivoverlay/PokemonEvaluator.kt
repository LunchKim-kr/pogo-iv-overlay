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
    val baseAtk: Int,
    val baseDef: Int,
    val baseSta: Int,
    val familyId: String? = null,
    val parent: String? = null,
    val evolutions: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val shadow: Boolean = false,
    val mega: Boolean = false,
    val defaultForm: Boolean = true,
    val baseAliasPriority: Int = 0,
    val aliases: List<String> = emptyList()
) {
    val displayName: String get() = ko
    val raidTier: String get() = PokemonDatabase.raidTierFor(baseAtk)
    val isLegendaryLike: Boolean
        get() = tags.any { it == "legendary" || it == "ultrabeast" || it == "mythical" }
    val isMegaOrPrimal: Boolean get() = mega || speciesId.contains("_primal")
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
                list.add(
                    PokemonMeta(
                        speciesId = o.getString("speciesId"),
                        dex = o.optInt("dex"),
                        ko = o.optString("ko"),
                        baseKo = o.optString("baseKo").ifEmpty { o.optString("ko") },
                        en = o.optString("en"),
                        baseAtk = o.optInt("atk"),
                        baseDef = o.optInt("def"),
                        baseSta = o.optInt("sta"),
                        familyId = o.optString("familyId").takeIf { it.isNotBlank() && it != "null" },
                        parent = o.optString("parent").takeIf { it.isNotBlank() && it != "null" },
                        evolutions = evo,
                        tags = tagsArr,
                        shadow = o.optBoolean("shadow"),
                        mega = o.optBoolean("mega"),
                        defaultForm = o.optBoolean("defaultForm", true),
                        baseAliasPriority = o.optInt("baseAliasPriority", 1),
                        aliases = aliasArr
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
     */
    fun findByNameLines(rawLines: List<String>): PokemonMeta? {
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
    PERFECT, RAID_MASTER, PVP, TRANSFER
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
    val candidates: List<CandidateResult> = emptyList()
) {
    val ivPercentText: String
        get() = String.format(Locale.US, "%.1f%%", ivPercent)
}

object PokemonEvaluator {

    const val HEADLINE_PERFECT = "✨ 100% / 고개체 보관"
    const val HEADLINE_RAID = "🌟 보관 추천 (레이드 / 마스터리그)"
    const val HEADLINE_PVP = "⚔️ 배틀리그 유망주 (슈퍼 / 하이퍼리그)"
    const val HEADLINE_TRANSFER = "🔄 사탕 / 교환 / 박사행 추천"

    private val TOP_TIERS = setOf("S", "A")

    fun tierLabel(tier: String): String = when (tier) {
        "S", "A", "B", "C", "D" -> "${tier}티어"
        else -> "없음"
    }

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
     */
    fun evaluate(meta: PokemonMeta?, atkIn: Int, defIn: Int, staIn: Int): Evaluation {
        val atk = atkIn.coerceIn(0, 15)
        val def = defIn.coerceIn(0, 15)
        val sta = staIn.coerceIn(0, 15)
        val total = atk + def + sta
        val percent = total / 45.0 * 100.0
        val pctText = String.format(Locale.US, "%.1f%%", percent)

        if (meta == null) {
            return evaluateUnknown(atk, def, sta, total, percent, pctText)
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

        val raidTop = raidTier in TOP_TIERS
        val masterTop = masterTier in TOP_TIERS
        val greatTop = greatTier in TOP_TIERS
        val ultraTop = ultraTier in TOP_TIERS
        val pvpTop = greatTop || ultraTop

        val pvpTierBest = buildList {
            if (greatTop) add("슈퍼리그 ${tierLabel(greatTier!!)}")
            if (ultraTop) add("하이퍼리그 ${tierLabel(ultraTier!!)}")
        }.joinToString(" · ")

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
            candidates = candidates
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
            return result(HEADLINE_PERFECT, reason, RecommendationType.PERFECT)
        }

        // 2) Top PvP meta (Great/Ultra, including evolutions) + low attack / high bulk spread
        if (pvpTop && pvpSpread && !(masterTop && masterSpread)) {
            val target = if (greatTop && !ultraTop) bestGreat else if (ultraTop && !greatTop) bestUltra else bestGreat
            val reason = "$pvpTierBest · 저공고방체($atk/$def/$sta) 배틀용 개체!${evolvedSuffix(target)}"
            return result(HEADLINE_PVP, reason, RecommendationType.PVP)
        }

        // 3) Raid / Master League candidate
        if (raidTop || masterTop) {
            val raidOk = raidSpread ||
                (raidTop && total >= 30 && atk >= 10) ||
                (masterTop && total >= 33)
            if (raidOk) {
                val parts = buildList {
                    if (raidTop) add("레이드 ${tierLabel(raidTier)}")
                    if (masterTop) add("마스터리그 ${tierLabel(masterTier!!)}")
                }.joinToString(" · ")
                val tail = when {
                    atk >= 13 && total >= 37 -> "공${atk} 고개체라 강화 추천!${evolvedSuffix(bestMaster)}"
                    atk >= 10 -> "공${atk} 준수한 개체라 레이드 딜러로 추천!${evolvedSuffix(bestMaster)}"
                    else -> "개체값 ${total}/45로 충분히 활용 가능!"
                }
                return result(HEADLINE_RAID, "$parts · $tail", RecommendationType.RAID_MASTER)
            }
        }

        // 4) Known Pokémon outside the top tiers
        val decentRaid = raidTier == "B" && total >= 37
        val decentMaster = masterTier == "B" && masterSpread && total >= 37
        if (decentRaid || decentMaster) {
            val reason = if (decentRaid) {
                "레이드 B티어 · 고개체($total/45)라 서브 딜러로 활용 가능!"
            } else {
                "마스터리그 B티어 · 고개체($atk/$def/$sta)로 활용 가능!"
            }
            return result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER)
        }
        val reason = if (total >= 30) {
            "개체값 $total/45($pctText) · 레이드·배틀리그 티어가 낮아 교환·사탕 정리 추천"
        } else {
            "개체값 $total/45($pctText) · 활용도가 낮아 사탕·박사행 추천"
        }
        return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER)
    }

    private fun evaluateUnknown(
        atk: Int, def: Int, sta: Int, total: Int, percent: Double, pctText: String
    ): Evaluation {
        fun result(headline: String, reason: String, type: RecommendationType) = Evaluation(
            atk = atk, def = def, sta = sta,
            ivTotal = total, ivPercent = percent,
            headline = headline, reason = reason, tierLine = null,
            type = type, metaFound = false
        )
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
        if (raidSpread) {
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
        val reason = if (total >= 30) {
            "개체값 $total/45($pctText) · 레이드 주력으로는 아쉬워 교환·사탕 추천"
        } else {
            "개체값 $total/45($pctText) · 레이드·배틀 모두 애매해 사탕·교환 추천"
        }
        return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER)
    }
}
