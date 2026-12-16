package com.pogoivoverlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app APK auto-updater.
 *
 * 1. Downloads `version.json` from the repository's `main` branch in a background thread.
 * 2. Compares its `versionCode` with the installed package's long version code.
 * 3. When the remote version is newer, asks the user and downloads the latest APK from the
 *    `latest-build` GitHub Release (following 301/302/… redirects across hosts, since GitHub
 *    Releases redirect to `objects.githubusercontent.com`).
 * 4. Verifies the downloaded file (> 1,000,000 bytes) and hands it to the system package
 *    installer via [androidx.core.content.FileProvider].
 */
object AppUpdater {

    const val VERSION_URL =
        "https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json"
    const val APK_URL =
        "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk"

    const val PREFS = "pogo_app_updater"
    const val KEY_LAST_CHECK = "last_check"
    const val AUTO_CHECK_INTERVAL_MS = 60L * 60L * 1000L

    const val MIN_APK_BYTES = 1_000_000L
    const val UPDATE_DIR = "updates"
    const val UPDATE_FILE_NAME = "pogo-iv-overlay-update.apk"
    const val CONNECT_TIMEOUT_MS = 10_000
    const val READ_TIMEOUT_MS = 20_000
    const val MAX_REDIRECTS = 5

    data class ManifestInfo(
        val versionCode: Long,
        val versionName: String,
        val apkUrl: String,
        val notes: String
    )

    data class CheckOutcome(
        val success: Boolean,
        val skipped: Boolean = false,
        val manifest: ManifestInfo? = null,
        val installedVersionCode: Long = 0L,
        val installedVersionName: String = "",
        val updateAvailable: Boolean = false,
        val message: String = ""
    )

    data class DownloadOutcome(
        val success: Boolean,
        val file: File? = null,
        val message: String = ""
    )

    @Volatile
    private var checking = false

    @Volatile
    private var downloading = false

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    // ------------------------------------------------------------ pure helpers (unit-tested)

    /** Parses `version.json`. Returns null when required fields are missing or malformed. */
    fun parseManifest(raw: String): ManifestInfo? {
        return try {
            val o = JSONObject(raw)
            val versionCode = o.optLong("versionCode", -1L)
            val versionName = o.optString("versionName", "").trim()
            val apkUrl = o.optString("apkUrl", "").trim()
            if (versionCode <= 0L || versionName.isEmpty() || !isHttpUrl(apkUrl)) return null
            ManifestInfo(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                notes = o.optString("notes", "").trim()
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun isNewer(remoteVersionCode: Long, installedVersionCode: Long): Boolean =
        remoteVersionCode > installedVersionCode

    /** Automatic startup checks run at most once per hour. */
    fun isAutoCheckDue(lastCheckMillis: Long, now: Long): Boolean =
        lastCheckMillis <= 0L || now - lastCheckMillis >= AUTO_CHECK_INTERVAL_MS

    fun isRedirect(code: Int): Boolean =
        code == HttpURLConnection.HTTP_MOVED_PERM ||
            code == HttpURLConnection.HTTP_MOVED_TEMP ||
            code == HttpURLConnection.HTTP_SEE_OTHER ||
            code == 307 ||
            code == 308

    /** Resolves a redirect `Location` header against the URL that returned it. */
    fun resolveRedirect(currentUrl: String, location: String): String {
        val loc = location.trim()
        if (isHttpUrl(loc)) return loc
        return try {
            URL(URL(currentUrl), loc).toString()
        } catch (_: Throwable) {
            loc
        }
    }

    /** The downloaded APK must exist and be larger than 1,000,000 bytes. */
    fun isAcceptableApk(file: File?): Boolean =
        file != null && file.exists() && file.isFile && file.length() > MIN_APK_BYTES

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://") || value.startsWith("http://")

    // ------------------------------------------------------------ Android state

    fun updateFile(context: Context): File =
        File(File(context.cacheDir, UPDATE_DIR), UPDATE_FILE_NAME)

    fun installedVersionCode(context: Context): Long {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            PackageInfoCompat.getLongVersionCode(info)
        } catch (_: Throwable) {
            0L
        }
    }

    fun installedVersionName(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun isChecking(): Boolean = checking

    fun isDownloading(): Boolean = downloading

    /**
     * Fetches `version.json` on a background thread and compares its versionCode with the
     * installed app. Automatic checks ([force] = false) are throttled to once per hour; manual
     * checks always run. [callback] is invoked on the main thread.
     */
    fun checkForUpdate(context: Context, force: Boolean, callback: (CheckOutcome) -> Unit) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val installedCode = installedVersionCode(appContext)
        val installedName = installedVersionName(appContext)

        if (!force && !isAutoCheckDue(prefs.getLong(KEY_LAST_CHECK, 0L), now)) {
            postToMain {
                callback(
                    CheckOutcome(
                        success = true,
                        skipped = true,
                        installedVersionCode = installedCode,
                        installedVersionName = installedName
                    )
                )
            }
            return
        }
        if (checking) {
            postToMain {
                callback(
                    CheckOutcome(
                        success = false,
                        skipped = true,
                        installedVersionCode = installedCode,
                        installedVersionName = installedName,
                        message = "이미 업데이트를 확인 중입니다"
                    )
                )
            }
            return
        }
        checking = true
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        Thread({
            val outcome = try {
                val manifest = parseManifest(httpGetText(VERSION_URL, READ_TIMEOUT_MS))
                    ?: throw IOException("version.json 형식이 올바르지 않습니다")
                val available = isNewer(manifest.versionCode, installedCode)
                CheckOutcome(
                    success = true,
                    skipped = false,
                    manifest = manifest,
                    installedVersionCode = installedCode,
                    installedVersionName = installedName,
                    updateAvailable = available,
                    message = if (available) "새 버전 v${manifest.versionName}" else "최신 버전입니다"
                )
            } catch (t: Throwable) {
                CheckOutcome(
                    success = false,
                    skipped = false,
                    installedVersionCode = installedCode,
                    installedVersionName = installedName,
                    message = "업데이트 확인 실패: ${t.message ?: "네트워크 오류"}"
                )
            }
            checking = false
            postToMain { callback(outcome) }
        }, "pogo-app-update-check").start()
    }

    /**
     * Downloads the update APK into `cacheDir/updates/pogo-iv-overlay-update.apk`, following
     * redirects manually (GitHub Releases redirects cross-host to objects.githubusercontent.com).
     * [onProgress] receives 0..100, or -1 when the total size is unknown.
     */
    fun downloadUpdate(
        context: Context,
        manifest: ManifestInfo,
        onProgress: (Int) -> Unit,
        callback: (DownloadOutcome) -> Unit
    ) {
        val appContext = context.applicationContext
        if (downloading) {
            postToMain { callback(DownloadOutcome(false, null, "이미 다운로드 중입니다")) }
            return
        }
        downloading = true
        val url = manifest.apkUrl.ifBlank { APK_URL }
        Thread({
            val dest = updateFile(appContext)
            val part = File(dest.parentFile, "${dest.name}.part")
            val outcome = try {
                dest.parentFile?.mkdirs()
                if (part.exists()) part.delete()
                val conn = openFollowingRedirects(url, READ_TIMEOUT_MS)
                try {
                    val total = conn.contentLengthLong
                    var downloaded = 0L
                    var lastPercent = Int.MIN_VALUE
                    conn.inputStream.use { input ->
                        FileOutputStream(part).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val percent = if (total > 0L) {
                                    ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                } else -1
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    postToMain { onProgress(percent) }
                                }
                            }
                        }
                    }
                    val length = part.length()
                    if (length <= MIN_APK_BYTES) {
                        part.delete()
                        DownloadOutcome(
                            false,
                            null,
                            "다운로드한 파일이 올바르지 않습니다 (${length} bytes)"
                        )
                    } else {
                        dest.delete()
                        if (!part.renameTo(dest)) {
                            part.copyTo(dest, overwrite = true)
                            part.delete()
                        }
                        if (isAcceptableApk(dest)) {
                            postToMain { onProgress(100) }
                            DownloadOutcome(true, dest, "다운로드 완료")
                        } else {
                            dest.delete()
                            DownloadOutcome(false, null, "다운로드한 파일을 확인하지 못했습니다")
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (t: Throwable) {
                try {
                    if (part.exists()) part.delete()
                } catch (_: Throwable) {
                }
                DownloadOutcome(false, null, "다운로드 실패: ${t.message ?: "네트워크 오류"}")
            }
            downloading = false
            postToMain { callback(outcome) }
        }, "pogo-app-update-download").start()
    }

    private fun httpGetText(urlString: String, readTimeoutMs: Int): String {
        val conn = openFollowingRedirects(urlString, readTimeoutMs)
        try {
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Opens a GET connection and follows 301/302/303/307/308 redirects, including cross-host ones. */
    private fun openFollowingRedirects(urlString: String, readTimeoutMs: Int): HttpURLConnection {
        var current = urlString
        for (redirect in 0..MAX_REDIRECTS) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "pogo-iv-overlay/2.1 (Android)")
                setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            }
            val code = conn.responseCode
            if (isRedirect(code)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("리디렉션 위치가 없습니다 (HTTP $code)")
                }
                current = resolveRedirect(current, location)
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("HTTP $code")
            }
            return conn
        }
        throw IOException("리디렉션이 너무 많습니다")
    }

    private fun postToMain(block: () -> Unit) {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                mainHandler.post { block() }
            }
        } catch (_: Throwable) {
            try {
                mainHandler.post { block() }
            } catch (_: Throwable) {
            }
        }
    }
}
