package com.pogoivoverlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Daily automatic PvPoke ranking updater.
 *
 * Verified PvPoke raw sources (overall, "all" cup):
 *  - rankings-1500.json  (Great League)
 *  - rankings-2500.json  (Ultra League)
 *  - rankings-10000.json (Master League)
 *
 * Only `speciesId`, `score` and `rating` are kept (rank = array index + 1) and cached in
 * filesDir/pvpoke_rankings_cache.json with a `lastUpdated` timestamp. Falls back to the bundled
 * assets/rankings_default.json when offline.
 */
object RankingUpdater {

    const val CACHE_FILE = "pvpoke_rankings_cache.json"
    const val PREFS = "pogo_ranking_updater"
    const val KEY_LAST_ATTEMPT = "last_attempt"
    const val KEY_LAST_MESSAGE = "last_message"
    const val DAY_MS = 24L * 60L * 60L * 1000L

    val URLS: Map<String, String> = linkedMapOf(
        "1500" to "https://raw.githubusercontent.com/pvpoke/pvpoke/master/src/data/rankings/all/overall/rankings-1500.json",
        "2500" to "https://raw.githubusercontent.com/pvpoke/pvpoke/master/src/data/rankings/all/overall/rankings-2500.json",
        "10000" to "https://raw.githubusercontent.com/pvpoke/pvpoke/master/src/data/rankings/all/overall/rankings-10000.json"
    )

    data class UpdateOutcome(
        val success: Boolean,
        val skipped: Boolean,
        val message: String,
        val lastUpdatedMillis: Long?,
        val fromCache: Boolean
    )

    data class Status(
        val label: String?,
        val lastUpdatedMillis: Long?,
        val fromCache: Boolean,
        val message: String?
    )

    @Volatile
    private var updating = false

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun cacheFile(context: Context): File = File(context.filesDir, CACHE_FILE)

    /** Cached rankings if present, otherwise the rankings bundled in assets. */
    fun activeRankingsJson(context: Context): String {
        val cache = cacheFile(context)
        if (cache.exists()) {
            try {
                val text = cache.readText(Charsets.UTF_8)
                if (text.isNotBlank()) return text
            } catch (_: Throwable) {
            }
        }
        return context.assets.open("rankings_default.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** Pure parser: JSON array of PvPoke rankings -> {"speciesId":{"rank":n,"score":s,"rating":r}} */
    fun parseLeagueRankings(raw: String): JSONObject {
        val arr = JSONArray(raw)
        val out = JSONObject()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sid = o.optString("speciesId")
            if (sid.isBlank() || !seen.add(sid)) continue
            val entry = JSONObject()
            entry.put("rank", i + 1)
            entry.put("score", o.optDouble("score", 0.0))
            entry.put("rating", o.optInt("rating", 0))
            out.put(sid, entry)
        }
        return out
    }

    /** Pure cache JSON builder used after downloading all three league files. */
    fun buildCacheJson(leagueObjects: Map<String, JSONObject>, now: Long): String {
        val root = JSONObject()
        root.put("lastUpdated", now)
        root.put("updated", formatDay(now))
        root.put("updatedAt", formatIsoUtc(now))
        root.put("source", "PvPoke overall rankings (pvpoke.com)")
        val leagues = JSONObject()
        for ((lg, obj) in leagueObjects) leagues.put(lg, obj)
        root.put("leagues", leagues)
        return root.toString()
    }

    fun formatDay(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    fun formatIsoUtc(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(millis))

    fun formatLocal(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREAN).format(Date(millis))

    /** Pure 24-hour due check: due when no data yet or 24h passed since the latest update/attempt. */
    fun isDue(lastUpdatedMillis: Long?, lastAttemptMillis: Long, now: Long): Boolean {
        if (lastUpdatedMillis == null) {
            if (lastAttemptMillis <= 0L) return true
            return now - lastAttemptMillis >= DAY_MS
        }
        return now - maxOf(lastUpdatedMillis, lastAttemptMillis) >= DAY_MS
    }

    fun lastUpdatedMillis(context: Context): Long? {
        val cache = cacheFile(context)
        if (!cache.exists()) return null
        return try {
            val text = cache.readText(Charsets.UTF_8)
            val root = JSONObject(text)
            if (root.has("lastUpdated")) root.optLong("lastUpdated") else cache.lastModified()
        } catch (_: Throwable) {
            cache.lastModified()
        }
    }

    fun status(context: Context): Status {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val message = prefs.getString(KEY_LAST_MESSAGE, null)
        val cache = cacheFile(context)
        if (cache.exists()) {
            val millis = lastUpdatedMillis(context)
            val label = millis?.let { formatLocal(it) } ?: formatDay(cache.lastModified())
            return Status(label, millis, true, message)
        }
        var label: String? = null
        try {
            val defaultJson = context.assets.open("rankings_default.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            label = JSONObject(defaultJson).optString("updated").takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
        }
        return Status(label, null, false, message)
    }

    fun isUpdating(): Boolean = updating

    /**
     * Checks once every 24h (or immediately when [force] = true) and downloads the three
     * PvPoke league files on a background thread. [callback] is invoked on the main thread.
     */
    fun updateIfDue(context: Context, force: Boolean = false, callback: ((UpdateOutcome) -> Unit)? = null) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastUpdated = lastUpdatedMillis(appContext)
        val lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        val hasCache = cacheFile(appContext).exists()

        if (!force && !isDue(lastUpdated, lastAttempt, now)) {
            val outcome = UpdateOutcome(
                success = true,
                skipped = true,
                message = "최근 24시간 안에 업데이트됨",
                lastUpdatedMillis = lastUpdated,
                fromCache = hasCache
            )
            postToMain(callback, outcome)
            return
        }
        if (updating) {
            val outcome = UpdateOutcome(
                success = false,
                skipped = true,
                message = "이미 업데이트 중입니다",
                lastUpdatedMillis = lastUpdated,
                fromCache = hasCache
            )
            postToMain(callback, outcome)
            return
        }
        updating = true
        Thread({
            try {
                val leagueObjects = LinkedHashMap<String, JSONObject>()
                for ((league, url) in URLS) {
                    val raw = httpGet(url)
                    leagueObjects[league] = parseLeagueRankings(raw)
                }
                val json = buildCacheJson(leagueObjects, System.currentTimeMillis())
                val dest = cacheFile(appContext)
                val tmp = File(appContext.filesDir, "$CACHE_FILE.tmp")
                tmp.writeText(json, Charsets.UTF_8)
                if (!tmp.renameTo(dest)) {
                    dest.writeText(json, Charsets.UTF_8)
                    tmp.delete()
                }
                prefs.edit()
                    .putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis())
                    .putString(KEY_LAST_MESSAGE, "업데이트 완료")
                    .apply()
                PokemonDatabase.loadRankingsJson(json, fromCache = true)
                postToMain(
                    callback,
                    UpdateOutcome(
                        success = true,
                        skipped = false,
                        message = "순위 데이터를 업데이트했어요",
                        lastUpdatedMillis = lastUpdatedMillis(appContext) ?: System.currentTimeMillis(),
                        fromCache = true
                    )
                )
            } catch (t: Throwable) {
                prefs.edit()
                    .putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis())
                    .putString(KEY_LAST_MESSAGE, "업데이트 실패 — 기존 데이터 사용 중")
                    .apply()
                postToMain(
                    callback,
                    UpdateOutcome(
                        success = false,
                        skipped = false,
                        message = "업데이트 실패(오프라인?) — 기존 순위 데이터를 사용해요",
                        lastUpdatedMillis = lastUpdatedMillis(appContext),
                        fromCache = cacheFile(appContext).exists()
                    )
                )
            } finally {
                updating = false
            }
        }, "pvpoke-ranking-updater").start()
    }

    private fun postToMain(callback: ((UpdateOutcome) -> Unit)?, outcome: UpdateOutcome) {
        if (callback == null) return
        try {
            mainHandler.post { callback.invoke(outcome) }
        } catch (_: Throwable) {
            callback.invoke(outcome)
        }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 20000
            setRequestProperty("User-Agent", "pogo-iv-overlay/2.0 (Android)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code for $urlString")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
