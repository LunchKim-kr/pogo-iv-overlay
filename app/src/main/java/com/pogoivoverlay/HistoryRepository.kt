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
    val raidTier: String? = null
) {
    val ivTotal: Int get() = atk + def + sta
    val ivPercentText: String get() = String.format(Locale.US, "%.1f%%", ivPercent)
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

    @Synchronized
    fun update(entry: HistoryEntry): Boolean {
        val idx = entries.indexOfFirst { it.id == entry.id }
        if (idx < 0) return false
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
        eval: Evaluation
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
            raidTier = master?.meta?.raidTier ?: meta?.raidTier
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
                        raidTier = o.stringOrNull("raidTier")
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
