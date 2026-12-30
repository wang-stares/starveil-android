package cn.wangstares.starveil

import cn.wangstares.starveil.updater.GhAsset
import cn.wangstares.starveil.updater.UPDATE_MIRRORS
import cn.wangstares.starveil.updater.buildSources
import cn.wangstares.starveil.updater.cleanReleaseNotes
import cn.wangstares.starveil.updater.compareVersions
import cn.wangstares.starveil.updater.formatBytes
import cn.wangstares.starveil.updater.formatReleaseDate
import cn.wangstares.starveil.updater.formatSpeed
import cn.wangstares.starveil.updater.isAllowedSourceUrl
import cn.wangstares.starveil.updater.isHtmlContentType
import cn.wangstares.starveil.updater.isNewerVersion
import cn.wangstares.starveil.updater.normalizeVersion
import cn.wangstares.starveil.updater.parseContentRange
import cn.wangstares.starveil.updater.parseDigest
import cn.wangstares.starveil.updater.parseReleaseJson
import cn.wangstares.starveil.updater.parseSemVer
import cn.wangstares.starveil.updater.pickApkAsset
import cn.wangstares.starveil.updater.progressPercent
import cn.wangstares.starveil.updater.updateApiUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    private val sample = """
        {
          "tag_name": "v0.5.0",
          "name": "星幕 v0.5.0",
          "body": "## 新功能\n- **版本更新**与多源测速\n[详情](https://example.com)",
          "published_at": "2026-12-30T10:00:00Z",
          "html_url": "https://github.com/wang-stares/starveil-android/releases/tag/v0.5.0",
          "assets": [
            { "name": "starveil-android-debug.apk", "browser_download_url": "https://github.com/wang-stares/starveil-android/releases/download/v0.5.0/starveil-android-debug.apk", "size": 9843548, "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesAndComparesVersions() {
        assertEquals("0.5.0", normalizeVersion("v0.5.0"))
        assertEquals("1.10.3", normalizeVersion(" 1.10.3-beta.2 "))
        assertNull(normalizeVersion("v1.2"))
        assertNull(parseSemVer("bad"))
        assertTrue(isNewerVersion("v0.5.0", "0.4.3"))
        assertFalse(isNewerVersion("v0.4.3", "0.4.3"))
        assertTrue(isNewerVersion("0.10.0", "0.9.9"))
        assertFalse(isNewerVersion("0.5.0-beta.1", "0.5.0"))
        assertTrue(isNewerVersion("0.5.0", "0.5.0-beta.1"))
        assertTrue(compareVersions("1.2.3", "1.2.2") > 0)
        assertFalse(isNewerVersion("bad", "0.4.3"))
    }

    @Test
    fun parsesReleaseJsonAndBuildsSources() {
        val info = parseReleaseJson(sample, "0.4.3")
        assertTrue(info.available)
        assertEquals("0.5.0", info.latestVersion)
        assertEquals("星幕 v0.5.0", info.releaseName)
        val asset = info.asset
        assertNotNull(asset)
        assertEquals("starveil-android-debug.apk", asset!!.name)
        assertEquals(9_843_548L, asset.size)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", asset.sha256)
        assertEquals(UPDATE_MIRRORS.size, info.sources.size)
        assertEquals("GitHub 官方直连", info.sources[0].label)
        assertEquals(asset.url, info.sources[0].url)
        assertTrue(info.sources[1].url.startsWith("https://gh-proxy.com/https://github.com/"))
        assertTrue(info.sources.none { it.url.contains("ghproxy.cfd") })
        assertTrue(info.sources.all { isAllowedSourceUrl(it.url) })

        val same = parseReleaseJson(sample, "0.5.0")
        assertFalse(same.available)
    }

    @Test
    fun reportsRateLimitErrorInChinese() {
        val body = """{"message":"API rate limit exceeded for 1.2.3.4"}"""
        val error = runCatching { parseReleaseJson(body, "0.4.3") }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("频繁"))
    }

    @Test
    fun picksBestApkAsset() {
        val assets = listOf(
            GhAsset("notes.txt", "https://github.com/a/notes.txt", 10),
            GhAsset("other.App", "https://github.com/a/other.App.apk", 20),
            GhAsset("starveil-android-debug.apk", "https://github.com/a/starveil-android-debug.apk", 30),
        )
        assertEquals("starveil-android-debug.apk", pickApkAsset(assets)?.name)
        val fallback = listOf(
            GhAsset("notes.txt", "https://github.com/a/notes.txt", 10),
            GhAsset("custom-release.apk", "https://github.com/a/custom-release.apk", 20),
        )
        assertEquals("custom-release.apk", pickApkAsset(fallback)?.name)
        assertNull(pickApkAsset(listOf(GhAsset("x.exe", "https://github.com/a/x.exe", 1))))
    }

    @Test
    fun parsesDigestVariants() {
        val hex = "a".repeat(64)
        assertEquals(hex, parseDigest("sha256:$hex"))
        assertEquals(hex, parseDigest(hex))
        assertNull(parseDigest("sha256:1234"))
        assertNull(parseDigest(null))
    }

    @Test
    fun validatesSourceUrls() {
        assertTrue(isAllowedSourceUrl("https://github.com/wang-stares/starveil-android/releases/download/v0.5.0/starveil-android-debug.apk"))
        assertTrue(
            isAllowedSourceUrl(
                "https://ghproxy.net/https://github.com/wang-stares/starveil-android/releases/download/v0.5.0/starveil-android-debug.apk"
            )
        )
        assertFalse(isAllowedSourceUrl("https://evil.example.com/app.apk"))
        assertFalse(isAllowedSourceUrl("http://github.com/wang-stares/starveil-android/releases/download/v0.5.0/a.apk"))
        assertFalse(isAllowedSourceUrl("https://ghproxy.net/https://github.com/other/repo/releases/download/v1/a.apk"))
    }

    @Test
    fun cleansReleaseNotesAndFormatsUnits() {
        val notes = "## 新功能\n- **自动更新**与多源测速\n[详情](https://example.com)\n![截图](a.png)\n\n\n\n> 提示 `Ctrl+U`"
        assertEquals("新功能\n• 自动更新与多源测速\n详情\n\n提示 Ctrl+U", cleanReleaseNotes(notes))
        assertEquals("", cleanReleaseNotes(""))
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("52.8 MB", formatBytes(55_353_202))
        assertEquals("—", formatSpeed(0))
        assertEquals("12.4 MB/s", formatSpeed((12.4 * 1024 * 1024).toLong()))
        assertEquals(50, progressPercent(50, 100))
        assertEquals(100, progressPercent(200, 100))
        assertEquals(0, progressPercent(10, 0))
        assertEquals("2026年12月30日", formatReleaseDate("2026-12-30T10:00:00Z"))
        assertEquals("", formatReleaseDate(""))
    }

    @Test
    fun validatesFallbackApiAndMirrorSafety() {
        val urls = updateApiUrls()
        assertEquals(3, urls.size)
        assertTrue(urls[0].startsWith("https://api.github.com/"))
        assertTrue(urls[1].startsWith("https://gh-proxy.com/https://api.github.com/"))
        assertTrue(urls[2].startsWith("https://gh-proxy.org/https://api.github.com/"))
        assertTrue(UPDATE_MIRRORS.none { it.prefix.contains("ghproxy.cfd") })
        assertEquals(UPDATE_MIRRORS.size, buildSources("https://github.com/x/y.apk").size)
        assertFalse(isAllowedSourceUrl("https://ghproxy.cfd/https://github.com/wang-stares/starveil-android/releases/download/v0.11.0/starveil-android-debug.apk"))
    }

    @Test
    fun parsesContentRangeAndRejectsHtml() {
        val range = parseContentRange("bytes 1048576-2097151/55694430")
        assertNotNull(range)
        assertEquals(1048576L, range!!.start)
        assertEquals(2097151L, range.end)
        assertEquals(55694430L, range.total)
        assertNull(parseContentRange("bytes 0-100/*")?.total)
        assertNull(parseContentRange("bytes 100-50/1000"))
        assertNull(parseContentRange("bytes 0-1000/1000"))
        assertNull(parseContentRange("garbage"))
        assertNull(parseContentRange(null))
        assertTrue(isHtmlContentType("text/html; charset=utf-8"))
        assertTrue(isHtmlContentType("application/xhtml+xml"))
        assertFalse(isHtmlContentType("application/vnd.android.package-archive"))
        assertFalse(isHtmlContentType("application/octet-stream"))
        assertFalse(isHtmlContentType(null))
    }

}