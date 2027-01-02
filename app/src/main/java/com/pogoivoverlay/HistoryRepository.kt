package com.pogoivoverlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** One saved appraisal record (persisted to filesDir/appraisal_history.json). */
data class HistoryEntry(
    val id: Long,
    val timestamp: Long,
    val speciesId: String?,
    val name: String,
    val enName: String?,
    val cp: Int?,
    val atk: Int,
    val def: Int,
    val sta: Int,
    val ivPercent: Double,
    val greatRank: Int? = null,
    val greatPercent: Double? = null,
    val greatLevel: Double? = null,
    val greatCp: Int? = null,
    val greatMetaRank: Int? = null,
    val greatTier: String? = null,
    val greatSpecies: String? = null,
    val ultraRank: Int? = null,
    val ultraPercent: Double? = null,
    val ultraLevel: Double? = null,
    val ultraCp: Int? = null,
    val ultraMetaRank: Int? = null,
    val ultraTier: String? = null,
    val ultraSpecies: String? = null,
    val masterMetaRank: Int? = null,
    val masterTier: String? = null,
    val masterSpecies: String? = null,
    val raidTier: String? = null,
    /** ✨ 이로치 표시(자동 추정 또는 사용자 토글). */
    val isShiny: Boolean = false,
    /** 🖼️ 특별배경 표시(자동 추정 또는 사용자 토글). */
    val hasBackground: Boolean = false,
    /** 폼 이름: 일반 / 알로라 / 가라르 / 히스이 / 팔데아 / 그림자 / 메가. */
    val formLabel: String? = null,
    /** 🏆 쇼케이스 예상 점수(키·몸무게를 알 때만). */
    val showcaseScore: Int? = null,
    /** 💫 정화됨 표시. */
    val isPurified: Boolean = false,
    /** ⚡ 다이맥스 표시. */
    val isDynamax: Boolean = false,
    /** 🔥 거다이맥스 표시. */
    val isGigantamax: Boolean = false,
    /** 🌟 반짝반짝 포켓몬 표시. */
    val isLucky: Boolean = false,
    /** 📅 포획 연도 및 20년 이전(오래된 포획) 여부. */
    val catchYear: Int? = null,
    val isOldCatch: Boolean = false,
    /** 🎀 의상(코스튬) 포켓몬 표시. */
    val isCostume: Boolean = false,
    /** 🧬 이미 메가진화한 포켓몬 보유 표시. */
    val isMegaEvolved: Boolean = false,
    /** 사용자가 카드에서 직접 수정한 기록인지(재스캔 시 수정값 자동 보존). */
    val manuallyEdited: Boolean = false,
    /** CP 상한 함정 여부(슈퍼/하이퍼). */
    val greatCpTrap: Boolean = false,
    val ultraCpTrap: Boolean = false,
    /** 진화 계열 묶기용 키. */
    val familyKey: String? = null,
    /** 판정 요약. */
    val verdictType: String? = null,
    val verdictHeadline: String? = null,
    /** IV 확인 여부: true=확실하게 읽었거나 사용자가 확정, false=미확정, null=v3.3.0 이전 기록. */
    val ivVerified: Boolean? = null,
    /** 그림자/맥스 여부를 화면만으로 정하지 못해 사용자의 선택이 필요한 기록인지. */
    val formUncertain: Boolean = false,
    /** 화면의 이름이 별명이라 종을 '예상'으로만 정한 기록인지. */
    val nameEstimated: Boolean = false,
    /** 사용자가 고치기 전 자동 인식 원본(재스캔 때 같은 오독을 알아보는 지문). */
    val rawSpeciesId: String? = null,
    val rawCp: Int? = null,
    val rawAtk: Int? = null,
    val rawDef: Int? = null,
    val rawSta: Int? = null
) {
    val ivTotal: Int get() = atk + def + sta

    /**
     * 값이 확정되지 않아 순위 비교·박사행 추천·일괄 삭제에서 빼야 하는 기록인지.
     * 구버전은 막대 인식에 실패해도 0/0/0으로 저장했고 진짜 0%와 구분할 수 없어 함께 확인을 요청한다.
     * (manuallyEdited는 태그만 고쳐도 켜지므로 IV를 확인했다는 근거가 되지 못한다.)
     */
    val needsCheck: Boolean
        get() = formUncertain || nameEstimated || ivVerified == false || (ivVerified == null && ivTotal == 0)
    val ivPercentText: String get() = String.format(Locale.US, "%.1f%%", ivPercent)

    /** 목록에 붙일 배지(예: "알로라 · 🔥 거다이 · ✨ 이로치 · 🖼️ 배경 · 🏆 964점"). */
    val tagLine: String?
        get() = buildString {
            val form = formLabel?.takeIf { it.isNotBlank() && it != PokemonDatabase.FORM_NORMAL && it != PokemonDatabase.FORM_OTHER }
            if (form != null) append(form)
            if (isPurified) {
                if (isNotEmpty()) append(" · ")
                append("💫 정화")
            }
            if (isMegaEvolved || formLabel == PokemonDatabase.FORM_MEGA) {
                if (isNotEmpty()) append(" · ")
                append("🧬 메가")
            }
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
            if (showcaseScore != null) {
                if (isNotEmpty()) append(" · ")
                append("🏆 ").append(showcaseScore).append("점")
            }
        }.takeIf { it.isNotEmpty() }

    companion object {
        /** 직접 입력으로 받을 수 있는 CP 범위. */
        val CP_RANGE = 10..9999
    }
}

object HistoryRepository {

    const val FILE_NAME = "appraisal_history.json"

    private var file: File? = null
    private var entries: MutableList<HistoryEntry> = ArrayList()
    private var loaded: Boolean = false

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        val f = File(context.filesDir, FILE_NAME)
        file = f
        entries = try {
            if (f.exists()) parseJson(f.readText(Charsets.UTF_8)).toMutableList() else ArrayList()
        } catch (_: Throwable) {
            ArrayList()
        }
        loaded = true
    }

    @Synchronized
    fun all(): List<HistoryEntry> = entries.toList()

    @Synchronized
    fun add(entry: HistoryEntry): HistoryEntry {
        entries.add(0, entry)
        persist()
        return entry
    }

    /**
     * 같은 포켓몬(종·CP·공/방/체·폼·특수태그 동일)을 여러 번 스캔했을 때
     * 중복 생성 대신 기존 기록을 갱신한다.
     * 또한 사용자가 직접 수정 저장해 둔 개체([HistoryEntry.manuallyEdited])가 다시 스캔되면
     * 자동 인식 결과로 덮어쓰지 않고 사용자의 마지막 수정 상태를 보존한다.
     * (반환: Pair<최종 엔트리, 병합 여부>)
     */
    @Synchronized
    fun addOrMerge(entry: HistoryEntry): Pair<HistoryEntry, Boolean> {
        val exact = entries.indices.filter { i -> isSameSpecimen(entries[i], entry) }
        val dupIdx = exact.firstOrNull { entry.manuallyEdited || !entries[it].manuallyEdited } ?: -1
        if (dupIdx >= 0) {
            val existing = entries[dupIdx]
            val merged = entry.copy(
                id = existing.id,
                timestamp = existing.timestamp,
                showcaseScore = entry.showcaseScore ?: existing.showcaseScore,
                manuallyEdited = existing.manuallyEdited || entry.manuallyEdited,
                // 값이 같으므로 한쪽에서라도 확인된 사실은 유지한다.
                ivVerified = if (entry.ivVerified == true) true else existing.ivVerified,
                formUncertain = entry.formUncertain && !isFormProven(existing),
                nameEstimated = entry.nameEstimated && existing.nameEstimated,
                rawSpeciesId = if (existing.rawCp != null) existing.rawSpeciesId else entry.rawSpeciesId,
                rawCp = existing.rawCp ?: entry.rawCp,
                rawAtk = if (existing.rawCp != null) existing.rawAtk else entry.rawAtk,
                rawDef = if (existing.rawCp != null) existing.rawDef else entry.rawDef,
                rawSta = if (existing.rawCp != null) existing.rawSta else entry.rawSta
            )
            entries.removeAt(dupIdx)
            entries.add(0, merged)
            persist()
            return merged to true
        }
        if (!entry.manuallyEdited) {
            // 같은 값의 수정 기록이 여러 개면 어느 개체인지 알 수 없으므로 자동 복원하지 않는다.
            val editedMatches = exact.take(1).ifEmpty { entries.indices.filter { i ->
                entries[i].manuallyEdited &&
                    (isSameEditedSpecimen(entries[i], entry) || matchesRawScan(entries[i], entry))
            } }
            if (editedMatches.size == 1) {
                val editedIdx = editedMatches.first()
                val existing = entries[editedIdx]
                val sameIv = existing.atk == entry.atk && existing.def == entry.def && existing.sta == entry.sta
                val preserved = existing.copy(
                    showcaseScore = existing.showcaseScore ?: entry.showcaseScore,
                    // 미확정으로 남겨 둔 값이 이번에 확실히 읽혔으면 확인된 것으로 본다.
                    ivVerified = if (sameIv && entry.ivVerified == true) true else existing.ivVerified,
                    formUncertain = existing.formUncertain || (entry.formUncertain && !isFormProven(existing)),
                    nameEstimated = existing.nameEstimated &&
                        (entry.nameEstimated || entry.speciesId != existing.speciesId),
                    manuallyEdited = true
                )
                entries.removeAt(editedIdx)
                entries.add(0, preserved)
                persist()
                return preserved to true
            }
        }
        entries.add(0, entry)
        persist()
        return entry to false
    }

    /**
     * 그림자/맥스 여부가 확인된 기록인지. v3.3.0 이전 기록은 이로치 같은 다른 태그만 고쳐도
     * manuallyEdited가 켜지므로, 폼 자체가 표시돼 있을 때만 확인된 것으로 본다.
     */
    private fun isFormProven(e: HistoryEntry): Boolean = !e.formUncertain && (
        e.ivVerified != null || e.isDynamax || e.isGigantamax || e.isPurified ||
            e.speciesId?.endsWith("_shadow") == true
        )

    /**
     * 막대를 확실히 읽지 못한 스캔에서 불러오기를 제안할 기록.
     * 종과 CP(또는 고치기 전 원본)가 같은 확인된 기록이 정확히 하나일 때만 돌려준다.
     * IV를 비교하지 못했으므로 자동으로 합치지 않고 사용자가 고르게 한다.
     */
    @Synchronized
    fun findSavedMatch(speciesId: String?, cp: Int?): HistoryEntry? {
        if (speciesId == null || cp == null) return null
        return entries.filter { e ->
            !e.needsCheck && ((e.speciesId == speciesId && e.cp == cp) || (e.rawSpeciesId == speciesId && e.rawCp == cp))
        }.singleOrNull()
    }

    /**
     * 보관함에서 고친 기록의 확인 상태. 사용자가 확인했다고 표시했거나 해당 값을 직접 바꿨을 때만
     * '확인 필요'를 푼다(CP만 고쳤는데 개체값·폼까지 확인된 것으로 보지 않는다).
     */
    fun withReviewState(original: HistoryEntry, edited: HistoryEntry, confirmed: Boolean): HistoryEntry {
        val ivChanged = edited.atk != original.atk || edited.def != original.def || edited.sta != original.sta
        val formChanged = edited.formLabel != original.formLabel ||
            edited.isDynamax != original.isDynamax ||
            edited.isGigantamax != original.isGigantamax ||
            edited.isPurified != original.isPurified
        return edited.copy(
            ivVerified = if (confirmed || ivChanged || !original.needsCheck) true else original.ivVerified,
            formUncertain = original.formUncertain && !confirmed && !formChanged,
            nameEstimated = original.nameEstimated && !confirmed && edited.speciesId == original.speciesId
        )
    }

    /** 사용자가 수동 수정 저장해 둔 물리 개체와 재스캔 결과가 같은 개체인지 판별. */
    fun isSameEditedSpecimen(existing: HistoryEntry, incoming: HistoryEntry): Boolean {
        if (existing.cp == null || incoming.cp == null || existing.cp != incoming.cp) return false
        if (existing.atk != incoming.atk || existing.def != incoming.def || existing.sta != incoming.sta) return false
        if (existing.speciesId == null || incoming.speciesId == null) return true
        val eBase = existing.speciesId.removeSuffix("_shadow")
        val iBase = incoming.speciesId.removeSuffix("_shadow")
        if (eBase == iBase) return true
        if (!existing.familyKey.isNullOrBlank() && existing.familyKey == incoming.familyKey) return true
        val eDex = PokemonDatabase.all.firstOrNull { it.speciesId == existing.speciesId }?.dex
        val iDex = PokemonDatabase.all.firstOrNull { it.speciesId == incoming.speciesId }?.dex
        return eDex != null && iDex != null && eDex == iDex
    }

    /**
     * [incoming]이 [existing]을 수정하기 전의 자동 인식 원본과 완전히 같은지.
     * 종·CP·IV가 모두 읽힌 경우에만 비교한다(빠진 값이 있으면 다른 개체일 수 있다).
     */
    fun matchesRawScan(existing: HistoryEntry, incoming: HistoryEntry): Boolean {
        if (existing.rawSpeciesId == null || existing.rawCp == null || existing.rawAtk == null) return false
        if (incoming.speciesId == null || incoming.cp == null || incoming.ivVerified != true) return false
        return existing.rawSpeciesId == incoming.speciesId &&
            existing.rawCp == incoming.cp &&
            existing.rawAtk == incoming.atk &&
            existing.rawDef == incoming.def &&
            existing.rawSta == incoming.sta
    }

    fun isSameSpecimen(a: HistoryEntry, b: HistoryEntry): Boolean {
        if (a.speciesId == null || b.speciesId == null) return false
        return a.speciesId == b.speciesId &&
            a.cp == b.cp &&
            a.atk == b.atk &&
            a.def == b.def &&
            a.sta == b.sta &&
            a.formLabel == b.formLabel &&
            a.isShiny == b.isShiny &&
            a.hasBackground == b.hasBackground &&
            a.isPurified == b.isPurified &&
            a.isDynamax == b.isDynamax &&
            a.isGigantamax == b.isGigantamax &&
            a.isLucky == b.isLucky &&
            a.isOldCatch == b.isOldCatch &&
            a.isCostume == b.isCostume &&
            a.isMegaEvolved == b.isMegaEvolved
    }

    @Synchronized
    fun update(entry: HistoryEntry): Boolean {
        val idx = entries.indexOfFirst { it.id == entry.id }
        if (idx < 0) return false
        entries[idx] = entry
        persist()
        return true
    }

    /**
     * 저장된 기록이 [expected]와 같을 때만 [entry]로 바꾼다.
     * 그사이 다른 화면에서 수정·삭제했다면 false를 돌려주고 아무것도 바꾸지 않는다.
     */
    @Synchronized
    fun updateIfUnchanged(expected: HistoryEntry, entry: HistoryEntry): Boolean {
        val idx = entries.indexOfFirst { it.id == expected.id }
        if (idx < 0 || entries[idx] != expected) return false
        if (entries[idx] == entry) return true
        entries[idx] = entry
        persist()
        return true
    }

    @Synchronized
    fun delete(id: Long): Boolean {
        val removed = entries.removeAll { it.id == id }
        if (removed) persist()
        return removed
    }

    @Synchronized
    fun deleteMany(ids: Collection<Long>): Int {
        val set = ids.toSet()
        val before = entries.size
        entries.removeAll { it.id in set }
        val removed = before - entries.size
        if (removed > 0) persist()
        return removed
    }

    @Synchronized
    internal fun replaceAllForTest(list: List<HistoryEntry>, file: File? = null) {
        entries = list.toMutableList()
        this.file = file
        this.loaded = true
    }

    @Synchronized
    internal fun resetForTest() {
        entries = ArrayList()
        file = null
        loaded = false
    }

    private fun persist() {
        val f = file ?: return
        try {
            val json = toJson(entries)
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                f.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    fun buildEntry(
        id: Long,
        timestamp: Long,
        meta: PokemonMeta?,
        cp: Int?,
        eval: Evaluation,
        isShiny: Boolean = eval.isShiny,
        hasBackground: Boolean = eval.hasBackground,
        formLabel: String? = meta?.formLabel ?: eval.formLabel,
        showcaseScore: Int? = null,
        isPurified: Boolean = eval.isPurified,
        isDynamax: Boolean = eval.isDynamax,
        isGigantamax: Boolean = eval.isGigantamax,
        isLucky: Boolean = eval.isLucky,
        catchYear: Int? = eval.catchYear,
        isOldCatch: Boolean = eval.isOldCatch,
        isCostume: Boolean = eval.isCostume,
        isMegaEvolved: Boolean = eval.isMegaEvolved,
        manuallyEdited: Boolean = false
    ): HistoryEntry {
        val great = eval.great
        val ultra = eval.ultra
        val master = eval.master
        return HistoryEntry(
            id = id,
            timestamp = timestamp,
            speciesId = meta?.speciesId,
            name = meta?.ko ?: "이름 미인식",
            enName = meta?.en,
            cp = cp,
            atk = eval.atk,
            def = eval.def,
            sta = eval.sta,
            ivPercent = eval.ivPercent,
            greatRank = great?.ivRank?.rank,
            greatPercent = great?.ivRank?.percentOfBest,
            greatLevel = great?.ivRank?.level,
            greatCp = great?.ivRank?.cp,
            greatMetaRank = great?.metaRank?.rank,
            greatTier = great?.metaTier,
            greatSpecies = great?.meta?.ko,
            ultraRank = ultra?.ivRank?.rank,
            ultraPercent = ultra?.ivRank?.percentOfBest,
            ultraLevel = ultra?.ivRank?.level,
            ultraCp = ultra?.ivRank?.cp,
            ultraMetaRank = ultra?.metaRank?.rank,
            ultraTier = ultra?.metaTier,
            ultraSpecies = ultra?.meta?.ko,
            masterMetaRank = master?.metaRank?.rank,
            masterTier = master?.metaTier,
            masterSpecies = master?.meta?.ko,
            raidTier = master?.meta?.raidTier ?: meta?.raidTier,
            isShiny = isShiny,
            hasBackground = hasBackground,
            formLabel = formLabel,
            showcaseScore = showcaseScore,
            isPurified = isPurified,
            isDynamax = isDynamax,
            isGigantamax = isGigantamax,
            isLucky = isLucky,
            catchYear = catchYear,
            isOldCatch = isOldCatch,
            isCostume = isCostume,
            isMegaEvolved = isMegaEvolved,
            manuallyEdited = manuallyEdited,
            greatCpTrap = great?.ivRank?.isCpCapTrap ?: false,
            ultraCpTrap = ultra?.ivRank?.isCpCapTrap ?: false,
            familyKey = meta?.familyId ?: meta?.baseKo,
            verdictType = eval.type.name,
            verdictHeadline = eval.headline
        )
    }

    // ------------------------------------------------------------ JSON

    fun toJson(list: List<HistoryEntry>): String {
        val arr = JSONArray()
        for (e in list) {
            val o = JSONObject()
            o.put("id", e.id)
            o.put("timestamp", e.timestamp)
            o.put("speciesId", e.speciesId ?: JSONObject.NULL)
            o.put("name", e.name)
            o.put("enName", e.enName ?: JSONObject.NULL)
            o.put("cp", e.cp ?: JSONObject.NULL)
            o.put("atk", e.atk)
            o.put("def", e.def)
            o.put("sta", e.sta)
            o.put("ivPercent", e.ivPercent)
            o.put("greatRank", e.greatRank ?: JSONObject.NULL)
            o.put("greatPercent", e.greatPercent ?: JSONObject.NULL)
            o.put("greatLevel", e.greatLevel ?: JSONObject.NULL)
            o.put("greatCp", e.greatCp ?: JSONObject.NULL)
            o.put("greatMetaRank", e.greatMetaRank ?: JSONObject.NULL)
            o.put("greatTier", e.greatTier ?: JSONObject.NULL)
            o.put("greatSpecies", e.greatSpecies ?: JSONObject.NULL)
            o.put("ultraRank", e.ultraRank ?: JSONObject.NULL)
            o.put("ultraPercent", e.ultraPercent ?: JSONObject.NULL)
            o.put("ultraLevel", e.ultraLevel ?: JSONObject.NULL)
            o.put("ultraCp", e.ultraCp ?: JSONObject.NULL)
            o.put("ultraMetaRank", e.ultraMetaRank ?: JSONObject.NULL)
            o.put("ultraTier", e.ultraTier ?: JSONObject.NULL)
            o.put("ultraSpecies", e.ultraSpecies ?: JSONObject.NULL)
            o.put("masterMetaRank", e.masterMetaRank ?: JSONObject.NULL)
            o.put("masterTier", e.masterTier ?: JSONObject.NULL)
            o.put("masterSpecies", e.masterSpecies ?: JSONObject.NULL)
            o.put("raidTier", e.raidTier ?: JSONObject.NULL)
            o.put("isShiny", e.isShiny)
            o.put("hasBackground", e.hasBackground)
            o.put("formLabel", e.formLabel ?: JSONObject.NULL)
            o.put("showcaseScore", e.showcaseScore ?: JSONObject.NULL)
            o.put("isPurified", e.isPurified)
            o.put("isDynamax", e.isDynamax)
            o.put("isGigantamax", e.isGigantamax)
            o.put("isLucky", e.isLucky)
            o.put("catchYear", e.catchYear ?: JSONObject.NULL)
            o.put("isOldCatch", e.isOldCatch)
            o.put("isCostume", e.isCostume)
            o.put("isMegaEvolved", e.isMegaEvolved)
            o.put("manuallyEdited", e.manuallyEdited)
            o.put("greatCpTrap", e.greatCpTrap)
            o.put("ultraCpTrap", e.ultraCpTrap)
            o.put("familyKey", e.familyKey ?: JSONObject.NULL)
            o.put("verdictType", e.verdictType ?: JSONObject.NULL)
            o.put("verdictHeadline", e.verdictHeadline ?: JSONObject.NULL)
            o.put("ivVerified", e.ivVerified ?: JSONObject.NULL)
            o.put("formUncertain", e.formUncertain)
            o.put("nameEstimated", e.nameEstimated)
            o.put("rawSpeciesId", e.rawSpeciesId ?: JSONObject.NULL)
            o.put("rawCp", e.rawCp ?: JSONObject.NULL)
            o.put("rawAtk", e.rawAtk ?: JSONObject.NULL)
            o.put("rawDef", e.rawDef ?: JSONObject.NULL)
            o.put("rawSta", e.rawSta ?: JSONObject.NULL)
            arr.put(o)
        }
        return arr.toString()
    }

    fun parseJson(json: String?): List<HistoryEntry> {
        if (json.isNullOrBlank()) return emptyList()
        val result = ArrayList<HistoryEntry>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                result.add(
                    HistoryEntry(
                        id = o.optLong("id", 0L),
                        timestamp = o.optLong("timestamp", 0L),
                        speciesId = o.stringOrNull("speciesId"),
                        name = o.optString("name", "이름 미인식"),
                        enName = o.stringOrNull("enName"),
                        cp = o.intOrNull("cp"),
                        atk = o.optInt("atk", 0),
                        def = o.optInt("def", 0),
                        sta = o.optInt("sta", 0),
                        ivPercent = o.optDouble("ivPercent", 0.0),
                        greatRank = o.intOrNull("greatRank"),
                        greatPercent = o.doubleOrNull("greatPercent"),
                        greatLevel = o.doubleOrNull("greatLevel"),
                        greatCp = o.intOrNull("greatCp"),
                        greatMetaRank = o.intOrNull("greatMetaRank"),
                        greatTier = o.stringOrNull("greatTier"),
                        greatSpecies = o.stringOrNull("greatSpecies"),
                        ultraRank = o.intOrNull("ultraRank"),
                        ultraPercent = o.doubleOrNull("ultraPercent"),
                        ultraLevel = o.doubleOrNull("ultraLevel"),
                        ultraCp = o.intOrNull("ultraCp"),
                        ultraMetaRank = o.intOrNull("ultraMetaRank"),
                        ultraTier = o.stringOrNull("ultraTier"),
                        ultraSpecies = o.stringOrNull("ultraSpecies"),
                        masterMetaRank = o.intOrNull("masterMetaRank"),
                        masterTier = o.stringOrNull("masterTier"),
                        masterSpecies = o.stringOrNull("masterSpecies"),
                        raidTier = o.stringOrNull("raidTier"),
                        isShiny = o.optBoolean("isShiny", false),
                        hasBackground = o.optBoolean("hasBackground", false),
                        formLabel = o.stringOrNull("formLabel"),
                        showcaseScore = o.intOrNull("showcaseScore"),
                        isPurified = o.optBoolean("isPurified", false),
                        isDynamax = o.optBoolean("isDynamax", false),
                        isGigantamax = o.optBoolean("isGigantamax", false),
                        isLucky = o.optBoolean("isLucky", false),
                        catchYear = o.intOrNull("catchYear"),
                        isOldCatch = o.optBoolean("isOldCatch", false),
                        isCostume = o.optBoolean("isCostume", false),
                        isMegaEvolved = o.optBoolean("isMegaEvolved", false),
                        manuallyEdited = o.optBoolean("manuallyEdited", false),
                        greatCpTrap = o.optBoolean("greatCpTrap", false),
                        ultraCpTrap = o.optBoolean("ultraCpTrap", false),
                        familyKey = o.stringOrNull("familyKey"),
                        verdictType = o.stringOrNull("verdictType"),
                        verdictHeadline = o.stringOrNull("verdictHeadline"),
                        ivVerified = if (!o.has("ivVerified") || o.isNull("ivVerified")) null else o.optBoolean("ivVerified"),
                        formUncertain = o.optBoolean("formUncertain", false),
                        nameEstimated = o.optBoolean("nameEstimated", false),
                        rawSpeciesId = o.stringOrNull("rawSpeciesId"),
                        rawCp = o.intOrNull("rawCp"),
                        rawAtk = o.intOrNull("rawAtk"),
                        rawDef = o.intOrNull("rawDef"),
                        rawSta = o.intOrNull("rawSta")
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.intOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun JSONObject.doubleOrNull(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key)
}
