package com.pogoivoverlay

/**
 * 저장된 기록들을 동일 포켓몬(또는 진화 계열)으로 묶어 비교하고,
 * 각 개체에 보관/1군/배틀리그/쇼케이스/교환/박사행 역할을 자동 부여한다.
 * 순수 Kotlin(android.* 의존 없음)으로 JVM 단위 테스트가 가능하다.
 */
object PokemonComparator {

    enum class KeepRole(val priority: Int, val badge: String, val isKeep: Boolean) {
        PERFECT(0, "👑 100% 보관", true),
        RAID_PRIMARY(1, "👑 레이드/마스터 1군", true),
        PVP_GREAT_BEST(2, "⚔️ 슈퍼리그 1등", true),
        PVP_ULTRA_BEST(3, "⚔️ 하이퍼리그 1등", true),
        MEGA_KEEP(4, "🧬 메가진화 보유", true),
        SHADOW_KEEP(5, "👤 그림자 핵심", true),
        SPECIAL_KEEP(6, "💎 특수개체 보관", true),
        SHOWCASE_BEST(7, "🏆 쇼케이스 1등", true),
        TRADE_CANDIDATE(8, "🤝 교환 추천", true),
        BACKUP_KEEP(9, "🌟 예비 보관", true),
        TRANSFER(10, "🗑️ 박사행 추천", false),
        /** 값이 미확정이라 비교하지 않은 기록. 확인 전까지 보관으로 취급하되 순위는 맨 뒤에 둔다. */
        NEEDS_CHECK(11, "⚠️ 확인 필요", true)
    }

    data class ComparedItem(
        val entry: HistoryEntry,
        val role: KeepRole,
        val reason: String,
        val tags: List<String>
    )

    data class SpeciesGroup(
        val groupKey: String,
        val title: String,
        val items: List<ComparedItem>,
        val keepCount: Int,
        val transferCount: Int,
        /** 종마다 하나씩 만든 검색어. 한 번에 합치면 다른 종의 같은 CP까지 걸린다. */
        val transferSearchQueries: List<String>,
        /** 보관 기록과 구분되지 않아 검색어에서 뺀 박사행 개체 수. */
        val transferQuerySkipped: Int
    ) {
        val transferSearchQuery: String? get() = transferSearchQueries.firstOrNull()
    }

    /** 보관함 그룹/개체 정렬 기준. */
    enum class GroupItemSort {
        ROLE_PRIORITY,
        SAVED_OLDEST,
        SAVED_NEWEST
    }

    /**
     * [entries]를 진화계열([groupByFamily]=true) 또는 동일 종([groupByFamily]=false)으로 묶고
     * 각 개체의 보관/박사행 역할을 판정한다.
     */
    fun groupAndCompare(
        entries: List<HistoryEntry>,
        groupByFamily: Boolean = true,
        config: EvaluatorConfig = EvaluatorSettings.current(),
        itemSort: GroupItemSort = GroupItemSort.ROLE_PRIORITY,
        /** 검색 필터를 적용하기 전 전체 기록(박사행 검색어가 보관 개체를 건드리지 않는지 확인용). */
        allEntries: List<HistoryEntry> = entries
    ): List<SpeciesGroup> {
        if (entries.isEmpty()) return emptyList()
        val cfg = EvaluatorSettings.sanitize(config)

        val buckets = LinkedHashMap<String, MutableList<HistoryEntry>>()
        val titles = HashMap<String, String>()

        for (e in entries) {
            val (key, title) = groupKeyAndTitle(e, groupByFamily)
            buckets.getOrPut(key) { ArrayList() }.add(e)
            if (key !in titles) titles[key] = title
        }

        val groups = ArrayList<SpeciesGroup>(buckets.size)
        for ((key, list) in buckets) {
            val compared = compareGroup(list, cfg, itemSort)
            val keepCount = compared.count { it.role.isKeep }
            val transferItems = compared.filter { !it.role.isKeep }.map { it.entry }
            val query = buildTransferSearchQueries(transferItems, allEntries)
            groups.add(
                SpeciesGroup(
                    groupKey = key,
                    title = titles[key] ?: list.first().name,
                    items = compared,
                    keepCount = keepCount,
                    transferCount = transferItems.size,
                    transferSearchQueries = query.queries,
                    transferQuerySkipped = query.skipped
                )
            )
        }

        return when (itemSort) {
            GroupItemSort.SAVED_OLDEST -> groups.sortedBy { g ->
                g.items.minOfOrNull { it.entry.timestamp } ?: 0L
            }
            GroupItemSort.SAVED_NEWEST -> groups.sortedByDescending { g ->
                g.items.maxOfOrNull { it.entry.timestamp } ?: 0L
            }
            GroupItemSort.ROLE_PRIORITY -> groups.sortedWith(
                compareByDescending<SpeciesGroup> { it.items.size >= 2 }
                    .thenByDescending { it.transferCount > 0 }
                    .thenByDescending { it.items.size }
                    .thenByDescending { it.items.maxOfOrNull { item -> item.entry.timestamp } ?: 0L }
            )
        }
    }

    private fun groupKeyAndTitle(entry: HistoryEntry, groupByFamily: Boolean): Pair<String, String> {
        val meta = entry.speciesId?.let { sid ->
            PokemonDatabase.all.firstOrNull { it.speciesId == sid }
        }
        if (groupByFamily) {
            val famKey = entry.familyKey
                ?: meta?.familyId
                ?: meta?.baseKo
                ?: entry.speciesId?.removeSuffix("_shadow")
                ?: entry.name
            val label = meta?.let { familyDisplayTitle(it) } ?: entry.name
            return famKey to label
        }
        val speciesKey = entry.speciesId?.removeSuffix("_shadow") ?: entry.name
        val label = meta?.baseKo ?: entry.name.removePrefix("그림자 ").trim()
        return speciesKey to label
    }

    private fun familyDisplayTitle(meta: PokemonMeta): String {
        val famId = meta.familyId ?: return meta.baseKo
        val sameFam = PokemonDatabase.all.filter { it.familyId == famId && !it.shadow && !it.mega }
        val top = sameFam.maxWithOrNull(
            compareBy<PokemonMeta>({ it.evolutions.isEmpty() }, { it.baseAtk + it.baseDef + it.baseSta })
        )
        return if (sameFam.size > 1 && top != null) "${top.baseKo} 계열" else meta.baseKo
    }

    private fun compareGroup(
        group: List<HistoryEntry>,
        cfg: EvaluatorConfig,
        itemSort: GroupItemSort
    ): List<ComparedItem> {
        val assigned = HashMap<Long, Pair<KeepRole, String>>()
        // 0) 미확정 기록은 순위 계산에 넣지 않는다(잘못 읽은 값이 다른 개체를 박사행으로 밀어낼 수 있다).
        val (unchecked, list) = group.partition { it.needsCheck }
        for (e in unchecked) {
            val why = when {
                e.nameEstimated -> "포켓몬 이름 미확정"
                e.formUncertain -> "그림자·맥스 여부 미확정"
                else -> "개체값 미확정"
            }
            assigned[e.id] = KeepRole.NEEDS_CHECK to "$why · ✏️에서 확인하면 비교에 포함돼요"
        }
        val raidSorted = list.sortedWith(
            compareByDescending<HistoryEntry> { it.ivTotal == 45 }
                .thenByDescending { it.atk == 15 && it.ivTotal >= 43 }
                .thenByDescending { it.atk }
                .thenByDescending { it.ivTotal }
                .thenByDescending { it.cp ?: 0 }
        )

        // 1) 100% 개체 전부 보관
        for (e in list) {
            if (e.ivTotal == 45) {
                assigned[e.id] = KeepRole.PERFECT to "완벽 개체(15/15/15) · 최우선 보관"
            }
        }

        // 2) 레이드 / 마스터 1군 (100%가 없으면 최고 1마리, 96%+ 공15는 모두 최우선)
        val bestRaid = raidSorted.firstOrNull { !isShadowEntry(it) }
        for (e in raidSorted) {
            if (e.id in assigned) continue
            val isShadow = isShadowEntry(e)
            if (isShadow) continue
            val isTopPriority = e.atk == 15 && e.ivTotal >= 43 // 96~100%
            val isHighEnough = e.ivTotal >= 41 && cfg.isHighIv(e.ivPercent / 100.0) // 91%+
            when {
                isTopPriority -> {
                    assigned[e.id] = KeepRole.RAID_PRIMARY to "공15 · ${e.ivPercentText} 최우선 육성 개체"
                }
                bestRaid != null && e.id == bestRaid.id && isHighEnough -> {
                    assigned[e.id] = KeepRole.RAID_PRIMARY to "보유 중 최고 개체(${e.atk}/${e.def}/${e.sta} · ${e.ivPercentText})"
                }
                isHighEnough && (bestRaid == null || e.ivTotal >= bestRaid.ivTotal - 1) && assigned.values.count { it.first == KeepRole.BACKUP_KEEP } < 1 -> {
                    assigned[e.id] = KeepRole.BACKUP_KEEP to "고개체(${e.ivPercentText}) 예비 보관"
                }
            }
        }

        // 3) 슈퍼리그 1등 (함정 제외, 기준 순위·티어 통과)
        val greatBest = list
            .filter { e ->
                e.greatRank != null &&
                    !e.greatCpTrap &&
                    cfg.allowsPvpRank(e.greatRank) &&
                    cfg.allowsPvpTier(e.greatTier)
            }
            .minByOrNull { it.greatRank!! }
        if (greatBest != null && greatBest.id !in assigned) {
            assigned[greatBest.id] = KeepRole.PVP_GREAT_BEST to
                "슈퍼리그 #${greatBest.greatRank} · 그룹 내 1등"
        }

        // 4) 하이퍼리그 1등
        val ultraBest = list
            .filter { e ->
                e.ultraRank != null &&
                    !e.ultraCpTrap &&
                    cfg.allowsPvpRank(e.ultraRank) &&
                    cfg.allowsPvpTier(e.ultraTier)
            }
            .minByOrNull { it.ultraRank!! }
        if (ultraBest != null && ultraBest.id !in assigned) {
            assigned[ultraBest.id] = KeepRole.PVP_ULTRA_BEST to
                "하이퍼리그 #${ultraBest.ultraRank} · 그룹 내 1등"
        }

        // 4.5) 이미 메가진화한 개체 보유 보호
        for (e in list) {
            if (e.id in assigned) continue
            if (e.isMegaEvolved || e.formLabel == PokemonDatabase.FORM_MEGA) {
                assigned[e.id] = KeepRole.MEGA_KEEP to "🧬 이미 메가진화한 개체 · 메가 레벨 유지 보관"
            }
        }

        // 5) 그림자 핵심
        val shadows = list.filter { isShadowEntry(it) }.sortedWith(
            compareByDescending<HistoryEntry> { it.atk }
                .thenByDescending { it.ivTotal }
        )
        shadows.forEachIndexed { idx, s ->
            if (s.id in assigned) return@forEachIndexed
            if (idx == 0 || s.ivTotal >= 35 || (s.atk >= 12 && s.ivTotal >= 33)) {
                assigned[s.id] = KeepRole.SHADOW_KEEP to "그림자 공격 +20% · 정화 금지 보관"
            }
        }

        // 6) 쇼케이스 1등 (850점 이상 최고점)
        val showcaseBest = list
            .filter { (it.showcaseScore ?: 0) >= 850 }
            .maxByOrNull { it.showcaseScore!! }
        if (showcaseBest != null && showcaseBest.id !in assigned) {
            assigned[showcaseBest.id] = KeepRole.SHOWCASE_BEST to
                "쇼케이스 예상 ${showcaseBest.showcaseScore}점 · 그룹 내 1등"
        }

        // 7) 특수개체 보호 (거다이/다이맥스/의상/반짝반짝/20년 이전 포획/배경/이로치)
        for (e in list) {
            if (e.id in assigned) continue
            if (!cfg.protectShinyAndBackground) continue
            when {
                e.isOldCatch || cfg.isOldCatchYear(e.catchYear) -> {
                    val y = e.catchYear?.let { "${it}년" } ?: "~${cfg.oldCatchMaxYear}년"
                    assigned[e.id] = KeepRole.TRADE_CANDIDATE to "📅 $y 포획 · 확정 반짝교환용 보관"
                }
                e.isLucky -> assigned[e.id] = KeepRole.SPECIAL_KEEP to "🌟 반짝반짝 · 강화 모래 50% 할인"
                e.isGigantamax -> assigned[e.id] = KeepRole.SPECIAL_KEEP to "거다이맥스 소장/보관"
                e.isCostume -> assigned[e.id] = KeepRole.SPECIAL_KEEP to "🎀 의상 포켓몬 소장/보관"
                e.hasBackground -> assigned[e.id] = KeepRole.SPECIAL_KEEP to "스페셜 배경 소장/보관"
                e.isDynamax -> assigned[e.id] = KeepRole.SPECIAL_KEEP to "다이맥스 보관"
                e.isShiny -> assigned[e.id] = KeepRole.TRADE_CANDIDATE to "이로치 · 보관 또는 반짝교환 추천"
            }
        }

        // 8) 나머지 개체 → 박사행 추천 (구체적 사유 생성)
        val leaderDesc = bestRaid?.let {
            val cpPart = it.cp?.let { c -> "CP $c " } ?: ""
            "${cpPart}(${it.atk}/${it.def}/${it.sta})"
        }
        val items = group.map { e ->
            val tags = buildTags(e)
            val pair = assigned[e.id] ?: run {
                val reason = when {
                    e.greatCpTrap || e.ultraCpTrap -> "CP 상한 함정 · 상위 개체 보유로 박사행 추천"
                    leaderDesc != null && bestRaid.id != e.id ->
                        "$leaderDesc 보다 하위 호환 · 박사행 추천"
                    e.ivTotal <= 40 ->
                        "${e.ivPercentText} (89% 이하 일반 개체) · 박사행 추천"
                    else -> "중복/하위 개체 · 박사행 추천"
                }
                KeepRole.TRANSFER to reason
            }
            ComparedItem(entry = e, role = pair.first, reason = pair.second, tags = tags)
        }

        return when (itemSort) {
            GroupItemSort.SAVED_OLDEST -> items.sortedBy { it.entry.timestamp }
            GroupItemSort.SAVED_NEWEST -> items.sortedByDescending { it.entry.timestamp }
            GroupItemSort.ROLE_PRIORITY -> items.sortedWith(
                compareBy<ComparedItem> { it.role.priority }
                    .thenByDescending { it.entry.ivTotal }
                    .thenByDescending { it.entry.cp ?: 0 }
            )
        }
    }

    private fun isShadowEntry(e: HistoryEntry): Boolean =
        e.formLabel == PokemonDatabase.FORM_SHADOW || (e.speciesId?.endsWith("_shadow") == true)

    private fun buildTags(e: HistoryEntry): List<String> {
        val out = ArrayList<String>(9)
        if (isShadowEntry(e)) out.add("👤 그림자")
        if (e.isPurified) out.add("💫 정화")
        if (e.isMegaEvolved || e.formLabel == PokemonDatabase.FORM_MEGA) out.add("🧬 메가")
        if (e.isGigantamax) out.add("🔥 거다이")
        else if (e.isDynamax) out.add("⚡ 다이맥스")
        if (e.isCostume) out.add("🎀 의상")
        if (e.isLucky) out.add("🌟 반짝")
        if (e.isOldCatch) out.add(e.catchYear?.let { "📅 ${it}년" } ?: "📅 ~2020")
        if (e.isShiny) out.add("✨ 이로치")
        if (e.hasBackground) out.add("🖼️ 배경")
        if (e.greatCpTrap || e.ultraCpTrap) out.add("⚠️ CP함정")
        e.showcaseScore?.let { out.add("🏆 ${it}점") }
        return out
    }

    data class SavedMatch(
        val item: ComparedItem,
        val group: SpeciesGroup,
        val rankInGroup: Int,
        val duplicateCpCount: Int
    )

    data class ComparisonSummary(
        val groupTitle: String,
        val groupSize: Int,
        val keepCount: Int,
        val transferCount: Int,
        val role: KeepRole,
        val reason: String,
        val rankInGroup: Int,
        val wasMerged: Boolean
    )

    /**
     * 화면 상단에서 읽은 [cp]와(가능하면) [meta]로 저장된 기록 중 일치하는 개체를 찾고,
     * 그룹 내 비교 역할과 순위를 함께 반환한다.
     */
    fun matchSavedSpecimen(
        entries: List<HistoryEntry>,
        cp: Int,
        meta: PokemonMeta?,
        config: EvaluatorConfig = EvaluatorSettings.current()
    ): SavedMatch? {
        if (entries.isEmpty() || cp <= 0) return null
        val sameCp = entries.filter { it.cp == cp }
        if (sameCp.isEmpty()) return null

        val matched = if (meta != null) {
            val targetBaseId = meta.speciesId.removeSuffix("_shadow")
            val exactSpecies = sameCp.filter { e ->
                e.speciesId?.removeSuffix("_shadow") == targetBaseId
            }
            if (exactSpecies.isNotEmpty()) {
                exactSpecies
            } else {
                sameCp.filter { e ->
                    val eMeta = e.speciesId?.let { sid ->
                        PokemonDatabase.all.firstOrNull { it.speciesId == sid }
                    }
                    (eMeta != null && eMeta.dex == meta.dex) ||
                        e.name.removePrefix("그림자 ").trim() == meta.baseKo
                }
            }
        } else {
            // 이름이 안 읽혔을 때는 CP가 완전히 유일할 때만 매칭한다(오인식 방지).
            if (sameCp.size == 1) sameCp else emptyList()
        }
        if (matched.isEmpty()) return null

        val matchedIds = matched.map { it.id }.toSet()
        val groups = groupAndCompare(entries, groupByFamily = true, config = config)
        var bestMatch: SavedMatch? = null
        for (g in groups) {
            g.items.forEachIndexed { idx, item ->
                if (item.entry.id in matchedIds) {
                    val candidate = SavedMatch(
                        item = item,
                        group = g,
                        rankInGroup = idx + 1,
                        duplicateCpCount = matched.size
                    )
                    if (bestMatch == null || item.role.priority < bestMatch!!.item.role.priority) {
                        bestMatch = candidate
                    }
                }
            }
        }
        return bestMatch
    }

    /** 스캔/수정된 특정 기록([entryId])이 보관함 그룹 내에서 어떤 위치인지 요약한다. */
    fun summarizeForEntry(
        entries: List<HistoryEntry>,
        entryId: Long,
        wasMerged: Boolean = false,
        config: EvaluatorConfig = EvaluatorSettings.current()
    ): ComparisonSummary? {
        if (entries.isEmpty()) return null
        val groups = groupAndCompare(entries, groupByFamily = true, config = config)
        for (g in groups) {
            val idx = g.items.indexOfFirst { it.entry.id == entryId }
            if (idx >= 0) {
                val item = g.items[idx]
                return ComparisonSummary(
                    groupTitle = g.title,
                    groupSize = g.items.size,
                    keepCount = g.keepCount,
                    transferCount = g.transferCount,
                    role = item.role,
                    reason = item.reason,
                    rankInGroup = idx + 1,
                    wasMerged = wasMerged
                )
            }
        }
        return null
    }

    /** 결과 카드 보관함 비교 섹션용 문구. */
    fun formatCardBanner(summary: ComparisonSummary): String {
        val header = if (summary.wasMerged) {
            "📦 이미 저장된 개체 (${summary.groupTitle} ${summary.groupSize}마리 중 #${summary.rankInGroup})"
        } else {
            "📦 보관함 비교 (${summary.groupTitle} ${summary.groupSize}마리 중 #${summary.rankInGroup})"
        }
        return "$header\n${summary.role.badge} · 보관 ${summary.keepCount} / 박사행 ${summary.transferCount}"
    }

    data class TransferQueries(val queries: List<String>, val skipped: Int)

    /**
     * 포켓몬 GO 검색창에 붙여넣을 박사행 검색어를 종마다 하나씩 만든다(예: `미뇽&cp512,cp641`).
     *  - 종이 섞이면 이름과 CP의 짝이 깨져 엉뚱한 개체가 걸리므로 절대 합치지 않는다.
     *  - 이름을 모르는 기록은 CP만으로 검색하게 되므로 제외한다.
     *  - [allEntries]의 박사행이 아닌 기록이 같은 검색어에 걸릴 수 있으면 그 CP를 제외한다.
     */
    fun buildTransferSearchQueries(
        transferEntries: List<HistoryEntry>,
        allEntries: List<HistoryEntry> = transferEntries
    ): TransferQueries {
        val transferIds = transferEntries.mapTo(HashSet()) { it.id }
        val others = allEntries.filter { it.id !in transferIds && it.cp != null }
        val cpsByName = LinkedHashMap<String, MutableSet<Int>>()
        var skipped = 0
        for (e in transferEntries) {
            val name = searchNameOf(e)
            val cp = e.cp
            // 게임 검색은 이름 일부만 같아도 걸린다(예: '뮤' → '뮤츠').
            val collides = others.any { o ->
                o.cp == cp && (o.speciesId == null || searchNameOf(o)?.contains(name.orEmpty()) != false)
            }
            if (name == null || cp == null || cp <= 0 || collides) {
                skipped++
                continue
            }
            cpsByName.getOrPut(name) { sortedSetOf() }.add(cp)
        }
        return TransferQueries(
            queries = cpsByName.map { (name, cps) -> "$name&" + cps.joinToString(",") { "cp$it" } },
            skipped = skipped
        )
    }

    private fun searchNameOf(e: HistoryEntry): String? {
        if (e.speciesId == null) return null
        return e.name.removePrefix("그림자 ").trim().takeIf { it.isNotEmpty() }
    }

    /** 삭제 확인을 누른 시점의 최신 기록으로 다시 판정해, 여전히 박사행인 [ids]만 돌려준다. */
    fun stillTransferable(
        ids: Collection<Long>,
        entries: List<HistoryEntry>,
        groupByFamily: Boolean,
        config: EvaluatorConfig = EvaluatorSettings.current()
    ): List<Long> {
        val wanted = ids.toSet()
        return groupAndCompare(entries, groupByFamily, config)
            .flatMap { it.items }
            .filter { it.role == KeepRole.TRANSFER && it.entry.id in wanted }
            .map { it.entry.id }
    }
}
