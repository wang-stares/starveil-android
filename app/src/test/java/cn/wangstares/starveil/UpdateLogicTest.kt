package cn.wangstares.starveil

import cn.wangstares.starveil.updater.ANDROID_APK_ASSET_NAME
import cn.wangstares.starveil.updater.highestAtomVersion
import cn.wangstares.starveil.updater.highestChangelogVersion
import cn.wangstares.starveil.updater.mergeReleaseCandidates
import cn.wangstares.starveil.updater.parseReleasesListJson
import cn.wangstares.starveil.updater.signalVersion
import cn.wangstares.starveil.updater.synthesizeReleaseInfo
import cn.wangstares.starveil.updater.updateAtomUrls
import cn.wangstares.starveil.updater.updateChangelogUrls
import cn.wangstares.starveil.updater.updateReleaseListUrls
import cn.wangstares.starveil.updater.updateTagUrls
import cn.wangstares.starveil.updater.GhAsset
import cn.wangstares.starveil.updater.UPDATE_MIRRORS
import cn.wangstares.starveil.updater.buildSources
import cn.wangstares.starveil.updater.cleanReleaseNotes
import cn.wangstares.starveil.updater.compareVersions
import cn.wangstares.starveil.updater.completedBlocksForResume
import cn.wangstares.starveil.updater.completedBytesOf
import cn.wangstares.starveil.updater.extractDeclaredCdnMirrors
import cn.wangstares.starveil.updater.findCdnSource
import cn.wangstares.starveil.updater.formatBytes
import cn.wangstares.starveil.updater.formatReleaseDate
import cn.wangstares.starveil.updater.formatSpeed
import cn.wangstares.starveil.updater.isAllowedSourceUrl
import cn.wangstares.starveil.updater.isHtmlContentType
import cn.wangstares.starveil.updater.isNewerVersion
import cn.wangstares.starveil.updater.maskBytesOf
import cn.wangstares.starveil.updater.normalizeVersion
import cn.wangstares.starveil.updater.parseContentRange
import cn.wangstares.starveil.updater.parseDigest
import cn.wangstares.starveil.updater.parseReleaseJson
import cn.wangstares.starveil.updater.parseSemVer
import cn.wangstares.starveil.updater.parallelBlockCount
import cn.wangstares.starveil.updater.parallelBlockEnd
import cn.wangstares.starveil.updater.parallelBlockStart
import cn.wangstares.starveil.updater.pickApkAsset
import cn.wangstares.starveil.updater.progressPercent
import cn.wangstares.starveil.updater.sourceCooldownMs
import cn.wangstares.starveil.updater.updateApiUrls
import cn.wangstares.starveil.updater.updateBrowserFallbackUrl
import cn.wangstares.starveil.updater.updateRetryDelayMs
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
                "https://gh-proxy.org/https://github.com/wang-stares/starveil-android/releases/download/v0.5.0/starveil-android-debug.apk"
            )
        )
        assertTrue(isAllowedSourceUrl("https://aka.doubaocdn.com/s/AbCd1234"))
        assertFalse(isAllowedSourceUrl("https://evil.example.com/app.apk"))
        assertFalse(isAllowedSourceUrl("http://github.com/wang-stares/starveil-android/releases/download/v0.5.0/a.apk"))
        assertFalse(isAllowedSourceUrl("https://ghproxy.net/https://github.com/wang-stares/starveil-android/releases/download/v1/a.apk"))
        assertFalse(isAllowedSourceUrl("https://aka.doubaocdn.com/s/../evil"))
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
        assertEquals(4, urls.size)
        assertTrue(urls[0].startsWith("https://api.github.com/"))
        assertTrue(urls[1].startsWith("https://gh-proxy.com/https://api.github.com/"))
        assertTrue(urls[2].startsWith("https://gh-proxy.org/https://api.github.com/"))
        assertTrue(urls[3].startsWith("https://cfgh.ikgy.top/https://api.github.com/"))
        assertTrue(UPDATE_MIRRORS.none { it.prefix.contains("ghproxy.cfd") })
        assertTrue(UPDATE_MIRRORS.none { it.prefix.contains("ghproxy.net") })
        assertEquals(10, UPDATE_MIRRORS.size)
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

    @Test
    fun releaseListIgnoresPrereleaseDraftAndOneX() {
        val list = """
            [
              {"tag_name":"v1.0.0","draft":false,"prerelease":false,"assets":[{"name":"starveil-android-debug.apk","browser_download_url":"https://github.com/wang-stares/starveil-android/releases/download/v1.0.0/starveil-android-debug.apk"}]},
              {"tag_name":"v0.18.0","draft":false,"prerelease":true,"assets":[]},
              {"tag_name":"v0.17.0","draft":false,"prerelease":false,"assets":[{"name":"starveil-android-debug.apk","browser_download_url":"https://github.com/wang-stares/starveil-android/releases/download/v0.17.0/starveil-android-debug.apk"}]},
              {"tag_name":"v0.16.0","draft":true,"prerelease":false,"assets":[{"name":"starveil-android-debug.apk","browser_download_url":"https://github.com/wang-stares/starveil-android/releases/download/v0.16.0/starveil-android-debug.apk"}]}
            ]
        """.trimIndent()
        val info = parseReleasesListJson(list, "0.16.0")
        assertNotNull(info)
        assertEquals("0.17.0", info!!.latestVersion)
        assertTrue(info.available)
        assertEquals(ANDROID_APK_ASSET_NAME, info.asset?.name)
        assertNull(parseReleasesListJson("""[{"tag_name":"v1.2.0","assets":[]},{"tag_name":"v0.18.0","prerelease":true,"assets":[]}]""", "0.16.0"))
    }

    @Test
    fun mergeCandidatesPicksHighestStableWithAsset() {
        val low = parseReleaseJson(sample, "0.4.0")
        val high = synthesizeReleaseInfo("0.7.0", "0.4.0")
        val oneX = synthesizeReleaseInfo("1.0.0", "0.4.0")
        val merged = mergeReleaseCandidates(listOf(low, oneX, high))
        assertEquals("0.7.0", merged?.latestVersion)
        assertEquals("0.7.0", mergeReleaseCandidates(listOf(oneX, high, low))?.latestVersion)
        assertNull(mergeReleaseCandidates(listOf(oneX)))
        assertNull(mergeReleaseCandidates(emptyList()))
    }

    @Test
    fun weakSignalsCrossCheckChangelogAndAtom() {
        val changelog = """
            # 更新记录
            ## v0.18.0 · 新功能
            ## v0.17.0 · 修复
            ## v1.0.0 · 不采纳
        """.trimIndent()
        assertEquals("0.18.0", highestChangelogVersion(changelog))
        val atom = """
            <feed>
              <entry><link href="https://github.com/wang-stares/starveil-android/releases/tag/v0.16.0" /></entry>
              <entry><link href="https://github.com/wang-stares/starveil-android/releases/tag/v0.19.0" /></entry>
              <entry><link href="https://github.com/wang-stares/starveil-android/releases/tag/v0.19.1-beta.1" /></entry>
            </feed>
        """.trimIndent()
        assertEquals("0.19.0", highestAtomVersion(atom))
        assertEquals("0.19.0", signalVersion(changelog, atom))
        assertEquals("0.18.0", signalVersion(changelog, null))
        assertNull(signalVersion("没有版本", "没有链接"))
    }

    @Test
    fun synthesizedReleaseUsesOfficialDownloadPrefixAndAllowedSources() {
        val info = synthesizeReleaseInfo("v0.17.0", "0.16.0")
        assertTrue(info.available)
        assertEquals("0.17.0", info.latestVersion)
        assertEquals(ANDROID_APK_ASSET_NAME, info.asset?.name)
        assertEquals(
            "https://github.com/wang-stares/starveil-android/releases/download/v0.17.0/starveil-android-debug.apk",
            info.asset?.url,
        )
        assertTrue(info.sources.isNotEmpty())
        assertTrue(info.sources.all { isAllowedSourceUrl(it.url) })
        assertEquals("https://github.com/wang-stares/starveil-android/releases/tag/v0.17.0", info.releaseUrl)
        assertFalse(synthesizeReleaseInfo("0.16.0", "0.16.0").available)
    }

    @Test
    fun updateEndpointsCoverListTagChangelogAndAtom() {
        assertTrue(updateReleaseListUrls().all { it.contains("/releases?per_page=20") })
        assertTrue(updateTagUrls("0.17.0").all { it.endsWith("/releases/tags/v0.17.0") })
        val logs = updateChangelogUrls(123456L)
        assertTrue(logs.all { it.contains("?t=123456") })
        assertTrue(logs.none { it.contains("@main") })
        val atoms = updateAtomUrls(123456L)
        assertTrue(atoms.all { it.contains("/releases.atom?t=123456") })
    }

    @Test
    fun parsesDeclaredCdnMirrorsAndFallsBackToCdn() {
        val notes = """
            ## 更新
            <!-- starveil-mirror: https://aka.doubaocdn.com/s/AbCd1234 -->
            <!-- starveil-mirror:https://aka.doubaocdn.com/s/AbCd1234 -->
            <!-- starveil-mirror: https://aka.doubaocdn.com/s/EfGh5678 -->
            <!-- starveil-mirror: https://evil.example.com/s/x -->
            <!-- starveil-mirror: https://aka.doubaocdn.com/s/bad/path -->
        """.trimIndent()
        val mirrors = extractDeclaredCdnMirrors(notes)
        assertEquals(listOf("https://aka.doubaocdn.com/s/AbCd1234", "https://aka.doubaocdn.com/s/EfGh5678"), mirrors.map { it.url })
        assertEquals(listOf("starveil-cdn", "starveil-cdn-2"), mirrors.map { it.id })
        val info = parseReleaseJson(sample.replace("\"body\": \"", "\"body\": \"<!-- starveil-mirror: https://aka.doubaocdn.com/s/AbCd1234 -->\\n"), "0.4.3")
        assertEquals("https://aka.doubaocdn.com/s/AbCd1234", info.sources.last().url)
        assertEquals("starveil-cdn", info.sources.last().id)
        assertNotNull(findCdnSource(info))
        assertEquals("https://aka.doubaocdn.com/s/AbCd1234", updateBrowserFallbackUrl(info))
        assertEquals("https://github.com/wang-stares/starveil-android/releases/tag/v0.5.0", updateBrowserFallbackUrl(parseReleaseJson(sample, "0.4.3")))
    }

    @Test
    fun retryAndCooldownPoliciesMatchDesktop() {
        assertEquals(3_000L, updateRetryDelayMs(1))
        assertEquals(6_000L, updateRetryDelayMs(2))
        assertEquals(12_000L, updateRetryDelayMs(3))
        assertEquals(24_000L, updateRetryDelayMs(4))
        assertEquals(30_000L, updateRetryDelayMs(5))
        assertEquals(30_000L, updateRetryDelayMs(10))
        assertTrue(sourceCooldownMs(1) < sourceCooldownMs(3))
        assertTrue(sourceCooldownMs(3) <= 20_000L)
    }

    @Test
    fun parallelBlockMaskTracksCompletedChunks() {
        val total = 600_000L
        assertEquals(3, parallelBlockCount(total))
        assertEquals(0L, parallelBlockStart(0))
        assertEquals(262_143L, parallelBlockEnd(0, total))
        assertEquals(262_144L, parallelBlockStart(1))
        assertEquals(total - 1L, parallelBlockEnd(2, total))

        // 旧版顺序下载：只信任连续完成的块，避免把 .part 末尾空洞算成已完成。
        val legacy = completedBlocksForResume(300_000L, total, null)
        assertTrue(legacy[0])
        assertFalse(legacy[1])
        assertFalse(legacy[2])
        assertEquals(262_144L, completedBytesOf(legacy, total))

        // 新版位图：任意完成顺序都能精确续传。
        val mask = BooleanArray(3).apply { this[0] = true; this[2] = true }
        val resumed = completedBlocksForResume(total, total, maskBytesOf(mask))
        assertTrue(resumed[0]); assertFalse(resumed[1]); assertTrue(resumed[2])
        assertEquals(262_144L + (total - 2 * 262_144L), completedBytesOf(resumed, total))
        // 位图长度不符视为损坏，整包重新下载而不是误信旧数据。
        val badMask = completedBlocksForResume(total, total, ByteArray(2) { 1 })
        assertEquals(0, badMask.count { it })
    }
}
