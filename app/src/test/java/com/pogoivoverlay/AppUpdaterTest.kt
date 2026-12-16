package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class AppUpdaterTest {

    private val sampleManifest = """
        {
          "versionCode": 3,
          "versionName": "2.1.0",
          "apkUrl": "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk",
          "notes": "인앱 자동 업데이트 및 고정 서명 키 적용"
        }
    """.trimIndent()

    @Test
    fun constantsPointToMainVersionManifestAndLatestBuildRelease() {
        assertEquals(
            "https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json",
            AppUpdater.VERSION_URL
        )
        assertEquals(
            "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk",
            AppUpdater.APK_URL
        )
        assertEquals(1_000_000L, AppUpdater.MIN_APK_BYTES)
        assertEquals(60L * 60L * 1000L, AppUpdater.AUTO_CHECK_INTERVAL_MS)
    }

    @Test
    fun parseManifestReadsVersionFields() {
        val m = AppUpdater.parseManifest(sampleManifest)
        assertNotNull(m)
        assertEquals(3L, m!!.versionCode)
        assertEquals("2.1.0", m.versionName)
        assertEquals(AppUpdater.APK_URL, m.apkUrl)
        assertEquals("인앱 자동 업데이트 및 고정 서명 키 적용", m.notes)
    }

    @Test
    fun parseManifestAllowsMissingNotes() {
        val m = AppUpdater.parseManifest(
            """{"versionCode":4,"versionName":"2.2.0","apkUrl":"https://example.com/app-debug.apk"}"""
        )
        assertNotNull(m)
        assertEquals(4L, m!!.versionCode)
        assertEquals("", m.notes)
    }

    @Test
    fun parseManifestRejectsMalformedOrIncompleteJson() {
        assertNull(AppUpdater.parseManifest("not json"))
        assertNull(AppUpdater.parseManifest(""))
        // missing versionCode
        assertNull(
            AppUpdater.parseManifest(
                """{"versionName":"2.1.0","apkUrl":"https://example.com/app.apk"}"""
            )
        )
        // missing versionName
        assertNull(
            AppUpdater.parseManifest(
                """{"versionCode":3,"apkUrl":"https://example.com/app.apk"}"""
            )
        )
        // missing/unsupported apkUrl
        assertNull(
            AppUpdater.parseManifest(
                """{"versionCode":3,"versionName":"2.1.0","apkUrl":"ftp://example.com/app.apk"}"""
            )
        )
        assertNull(
            AppUpdater.parseManifest("""{"versionCode":3,"versionName":"2.1.0","apkUrl":""}""")
        )
        // non-positive versionCode
        assertNull(
            AppUpdater.parseManifest(
                """{"versionCode":0,"versionName":"2.1.0","apkUrl":"https://example.com/app.apk"}"""
            )
        )
    }

    @Test
    fun versionComparisonOnlyUpdatesWhenRemoteIsNewer() {
        assertTrue(AppUpdater.isNewer(3L, 2L))
        assertTrue(AppUpdater.isNewer(4L, 2L))
        assertFalse(AppUpdater.isNewer(2L, 2L))
        assertFalse(AppUpdater.isNewer(2L, 3L))
        assertFalse(AppUpdater.isNewer(0L, 0L))
    }

    @Test
    fun autoCheckIsThrottledToOneHour() {
        val now = 10_000_000_000L
        assertTrue(AppUpdater.isAutoCheckDue(0L, now))
        assertFalse(AppUpdater.isAutoCheckDue(now - 1000L, now))
        assertFalse(AppUpdater.isAutoCheckDue(now - 59L * 60L * 1000L, now))
        assertTrue(AppUpdater.isAutoCheckDue(now - 60L * 60L * 1000L, now))
        assertTrue(AppUpdater.isAutoCheckDue(now - 2L * 60L * 60L * 1000L, now))
    }

    @Test
    fun redirectStatusCodesAreRecognised() {
        assertTrue(AppUpdater.isRedirect(301))
        assertTrue(AppUpdater.isRedirect(302))
        assertTrue(AppUpdater.isRedirect(303))
        assertTrue(AppUpdater.isRedirect(307))
        assertTrue(AppUpdater.isRedirect(308))
        assertFalse(AppUpdater.isRedirect(200))
        assertFalse(AppUpdater.isRedirect(404))
        assertFalse(AppUpdater.isRedirect(500))
    }

    @Test
    fun resolveRedirectHandlesCrossHostAbsoluteAndRelativeLocations() {
        val release =
            "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk"
        assertEquals(
            "https://objects.githubusercontent.com/github-production-release-asset-2e65be/123?token=abc",
            AppUpdater.resolveRedirect(
                release,
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/123?token=abc"
            )
        )
        assertEquals(
            "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/v2/app-debug.apk",
            AppUpdater.resolveRedirect(
                release,
                "/LunchKim-kr/pogo-iv-overlay/releases/download/v2/app-debug.apk"
            )
        )
        assertEquals(
            "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/next.apk",
            AppUpdater.resolveRedirect(release, "next.apk")
        )
        assertEquals(
            "https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json",
            AppUpdater.resolveRedirect(
                "https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json",
                "  https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json  "
            )
        )
    }

    @Test
    fun acceptableApkRequiresExistenceAndMoreThanOneMillionBytes() {
        assertFalse(AppUpdater.isAcceptableApk(null))
        val missing = File(System.getProperty("java.io.tmpdir"), "pogo-missing-${System.nanoTime()}.apk")
        assertFalse(AppUpdater.isAcceptableApk(missing))

        val temp = File.createTempFile("pogo-apk-test", ".apk")
        try {
            RandomAccessFile(temp, "rw").use { it.setLength(AppUpdater.MIN_APK_BYTES) }
            assertFalse(AppUpdater.isAcceptableApk(temp))
            RandomAccessFile(temp, "rw").use { it.setLength(AppUpdater.MIN_APK_BYTES + 1L) }
            assertTrue(AppUpdater.isAcceptableApk(temp))
        } finally {
            temp.delete()
        }
    }
}
