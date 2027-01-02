package cn.wangstares.starveil.updater

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Locale
import kotlin.math.roundToInt

const val UPDATE_API_URL = "https://api.github.com/repos/wang-stares/starveil-android/releases/latest"
const val UPDATE_RELEASE_DOWNLOAD_PREFIX =
    "https://github.com/wang-stares/starveil-android/releases/download/"
const val UPDATE_REPO_URL = "https://github.com/wang-stares/starveil-android"
const val UPDATE_CHUNK_BYTES = 1024 * 1024
const val ANDROID_APK_ASSET_NAME = "starveil-android-debug.apk"
const val UPDATE_RELEASES_LIST_URL = "https://api.github.com/repos/wang-stares/starveil-android/releases?per_page=20"
const val UPDATE_CHANGELOG_URL = "https://raw.githubusercontent.com/wang-stares/starveil-android/main/CHANGELOG.md"
const val UPDATE_ATOM_URL = "https://github.com/wang-stares/starveil-android/releases.atom"

/** 检查更新接口的备用前缀：直连失败时通过加速线路读取同一份 GitHub Release JSON。 */
val UPDATE_API_FALLBACK_PREFIXES: List<String> = listOf(
    "https://gh-proxy.com/",
    "https://gh-proxy.org/",
)

fun updateApiUrls(): List<String> = listOf(UPDATE_API_URL) + UPDATE_API_FALLBACK_PREFIXES.map { it + UPDATE_API_URL }

fun updateReleaseListUrls(): List<String> =
    listOf(UPDATE_RELEASES_LIST_URL) + UPDATE_API_FALLBACK_PREFIXES.map { it + UPDATE_RELEASES_LIST_URL }

fun updateChangelogUrls(nonce: Long): List<String> {
    val cacheBusted = "$UPDATE_CHANGELOG_URL?t=$nonce"
    return listOf(cacheBusted) + UPDATE_API_FALLBACK_PREFIXES.map { it + UPDATE_CHANGELOG_URL + "?t=$nonce" }
}

fun updateTagUrls(version: String): List<String> {
    val url = "https://api.github.com/repos/wang-stares/starveil-android/releases/tags/v$version"
    return listOf(url) + UPDATE_API_FALLBACK_PREFIXES.map { it + url }
}

fun updateAtomUrls(nonce: Long): List<String> {
    val cacheBusted = "$UPDATE_ATOM_URL?t=$nonce"
    return listOf(cacheBusted) + UPDATE_API_FALLBACK_PREFIXES.map { it + UPDATE_ATOM_URL + "?t=$nonce" }
}

/** 内置下载源：GitHub 官方直连 + 经过校验的公开加速线路，按顺序自动尝试并支持断点续传。 */
data class MirrorSpec(val id: String, val label: String, val prefix: String)

val UPDATE_MIRRORS: List<MirrorSpec> = listOf(
    MirrorSpec("github-direct", "GitHub 官方直连", ""),
    MirrorSpec("gh-proxy-com", "gh-proxy.com 加速", "https://gh-proxy.com/"),
    MirrorSpec("gh-proxy-org", "gh-proxy.org 加速", "https://gh-proxy.org/"),
    MirrorSpec("ghproxy-net", "ghproxy.net 加速", "https://ghproxy.net/"),
)

@Serializable
data class GhAsset(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    val digest: String? = null,
)

@Serializable
data class GhRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GhAsset> = emptyList(),
    val draft: Boolean = false,
    val prerelease: Boolean = false,
)

data class UpdateSource(val id: String, val label: String, val url: String)

data class UpdateAsset(val name: String, val size: Long, val sha256: String?, val url: String)

data class ReleaseInfo(
    val currentVersion: String,
    val latestVersion: String,
    val available: Boolean,
    val releaseName: String,
    val notes: String,
    val publishedAt: String,
    val releaseUrl: String,
    val asset: UpdateAsset?,
    val sources: List<UpdateSource>,
)

data class SemVer(val major: Int, val minor: Int, val patch: Int, val pre: String?)

val UpdateJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/** 解析 `v1.2.3` / `1.2.3` / `1.2.3-beta.1`。 */
fun parseSemVer(raw: String): SemVer? {
    val trimmed = raw.trim()
    val stripped = when {
        trimmed.startsWith("v") || trimmed.startsWith("V") -> trimmed.substring(1)
        else -> trimmed
    }
    val dash = stripped.indexOf('-')
    val corePart = if (dash >= 0) stripped.substring(0, dash) else stripped
    val prePart = if (dash >= 0) stripped.substring(dash + 1) else null
    val core = corePart.substringBefore('+')
    val parts = core.split('.')
    if (parts.size != 3) return null
    if (parts.any { p -> p.isEmpty() || !p.all { it.isDigit() } }) return null
    val major = parts[0].toIntOrNull() ?: return null
    val minor = parts[1].toIntOrNull() ?: return null
    val patch = parts[2].toIntOrNull() ?: return null
    val pre = prePart?.substringBefore('+')?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    return SemVer(major, minor, patch, pre)
}

/** 仅保留三段核心版本号，用于界面展示与更新包文件名。 */
fun normalizeVersion(raw: String): String? {
    val v = parseSemVer(raw) ?: return null
    return "${v.major}.${v.minor}.${v.patch}"
}

fun compareVersions(latest: String, current: String): Int {
    val a = parseSemVer(latest) ?: return 0
    val b = parseSemVer(current) ?: return 0
    if (a.major != b.major) return a.major.compareTo(b.major)
    if (a.minor != b.minor) return a.minor.compareTo(b.minor)
    if (a.patch != b.patch) return a.patch.compareTo(b.patch)
    if (a.pre == null && b.pre == null) return 0
    if (a.pre == null) return 1
    if (b.pre == null) return -1
    return a.pre.compareTo(b.pre)
}

fun isNewerVersion(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

fun parseDigest(digest: String?): String? {
    val raw = digest?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val hex = raw.lowercase(Locale.ROOT).removePrefix("sha256:").trim()
    return if (hex.length == 64 && hex.all { it in "0123456789abcdef" }) hex else null
}

/** 优先选择星幕的 APK 资产，其次任意 APK。 */
fun pickApkAsset(assets: List<GhAsset>): GhAsset? {
    val apks = assets.filter {
        it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.startsWith("https://")
    }
    return apks.firstOrNull { it.name.equals("starveil-android-debug.apk", ignoreCase = true) }
        ?: apks.firstOrNull { it.name.contains("starveil", ignoreCase = true) }
        ?: apks.firstOrNull()
}

fun buildSources(assetUrl: String): List<UpdateSource> {
    val url = assetUrl.trim()
    require(url.startsWith("https://")) { "更新包下载地址不是 HTTPS" }
    return UPDATE_MIRRORS.map { spec ->
        UpdateSource(spec.id, spec.label, if (spec.prefix.isEmpty()) url else spec.prefix + url)
    }
}

fun isAllowedSourceUrl(url: String): Boolean {
    if (!url.startsWith("https://")) return false
    if (url.startsWith(UPDATE_RELEASE_DOWNLOAD_PREFIX)) {
        val rest = url.removePrefix(UPDATE_RELEASE_DOWNLOAD_PREFIX)
        return rest.isNotEmpty() && !rest.contains("..")
    }
    for (spec in UPDATE_MIRRORS) {
        if (spec.prefix.isEmpty()) continue
        if (url.startsWith(spec.prefix + UPDATE_RELEASE_DOWNLOAD_PREFIX)) {
            val rest = url.removePrefix(spec.prefix + UPDATE_RELEASE_DOWNLOAD_PREFIX)
            return rest.isNotEmpty() && !rest.contains("..")
        }
    }
    return false
}

fun isSafeVersionToken(value: String): Boolean =
    value.isNotEmpty() && value.length <= 32 &&
        value.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }

/** 解析 GitHub Release JSON；接口返回错误时抛出带中文说明的 IllegalStateException。 */
fun parseReleaseJson(body: String, currentVersion: String, json: Json = UpdateJson): ReleaseInfo {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
        throw IllegalStateException("解析更新信息失败")
    }
    if (root["tag_name"] == null) {
        val message = (root["message"] as? JsonPrimitive)?.contentOrNull
        if (message != null) {
            if (message.contains("rate limit", ignoreCase = true)) {
                throw IllegalStateException("GitHub 接口请求过于频繁，请稍后再试")
            }
            throw IllegalStateException("GitHub 返回错误：$message")
        }
        throw IllegalStateException("最新版本信息缺少版本号")
    }
    val release = runCatching { json.decodeFromString(GhRelease.serializer(), body) }.getOrElse {
        throw IllegalStateException("解析更新信息失败")
    }
    return releaseToInfo(release, currentVersion)
}

/** 把一条 GitHub Release 转成应用内更新信息；版本号无法解析或缺少 APK 时抛出中文错误。 */
fun releaseToInfo(release: GhRelease, currentVersion: String): ReleaseInfo {
    val latestCore = normalizeVersion(release.tagName)
        ?: throw IllegalStateException("无法解析最新版本号")
    val available = isNewerVersion(release.tagName, currentVersion)
    val assetRaw = pickApkAsset(release.assets)
    val asset = assetRaw?.takeIf { it.browserDownloadUrl.startsWith("https://") }?.let {
        UpdateAsset(it.name, it.size, parseDigest(it.digest), it.browserDownloadUrl)
    }
    if (available && asset == null) {
        throw IllegalStateException("最新版本没有可用的安卓安装包")
    }
    val sources = asset?.let { buildSources(it.url) }.orEmpty()
    val releaseUrl = release.htmlUrl.takeIf { it.startsWith("https://") } ?: "$UPDATE_REPO_URL/releases"
    return ReleaseInfo(
        currentVersion = normalizeVersion(currentVersion) ?: currentVersion,
        latestVersion = latestCore,
        available = available,
        releaseName = release.name,
        notes = release.body,
        publishedAt = release.publishedAt,
        releaseUrl = releaseUrl,
        asset = asset,
        sources = sources,
    )
}

/** 只采纳 0.x 正式版（忽略 draft / prerelease / 1.x），在 Release 列表中取版本号最高的一条。 */
fun parseReleasesListJson(body: String, currentVersion: String, json: Json = UpdateJson): ReleaseInfo? {
    val list = runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(GhRelease.serializer()), body) }
        .getOrElse { throw IllegalStateException("解析版本列表失败") }
    val best = list
        .filter { !it.draft && !it.prerelease }
        .filter { r -> parseSemVer(r.tagName)?.let { it.major == 0 && it.pre == null } == true }
        .maxWithOrNull { a, b -> compareVersions(a.tagName, b.tagName) }
        ?: return null
    return releaseToInfo(best, currentVersion)
}

/** 在多个线路的候选结果中取最高的 0.x 正式版；同版本优先带安装包与更新说明的条目。 */
fun mergeReleaseCandidates(candidates: List<ReleaseInfo?>): ReleaseInfo? {
    return candidates.filterNotNull()
        .filter { info ->
            val v = parseSemVer(info.latestVersion)
            v != null && v.major == 0 && v.pre == null
        }
        .sortedWith { a, b ->
            val byVersion = compareVersions(b.latestVersion, a.latestVersion)
            if (byVersion != 0) byVersion
            else {
                val aRank = (if (a.asset != null) 2 else 0) + (if (a.notes.isNotBlank()) 1 else 0)
                val bRank = (if (b.asset != null) 2 else 0) + (if (b.notes.isNotBlank()) 1 else 0)
                bRank.compareTo(aRank)
            }
        }
        .firstOrNull()
}

/** 从仓库 CHANGELOG.md 的 `## vX.Y.Z · ...` 标题中取最高 0.x 正式版，作为接口未更新时的补查信号。 */
fun highestChangelogVersion(body: String): String? {
    val re = Regex("^##\\s+v?(\\d+\\.\\d+\\.\\d+)(?:\\s|$)", RegexOption.MULTILINE)
    return re.findAll(body).mapNotNull { m ->
        val v = m.groupValues[1]
        normalizeVersion(v)?.takeIf { parseSemVer(v)?.let { s -> s.major == 0 && s.pre == null } == true }
    }.maxWithOrNull { a, b -> compareVersions(a, b) }
}

/** 从 releases.atom 的 `/releases/tag/vX.Y.Z` 链接中取最高 0.x 正式版。 */
fun highestAtomVersion(body: String): String? {
    val re = Regex("/releases/tag/v?(\\d+\\.\\d+\\.\\d+)(?=[\"/?#\\s<]|$)")
    return re.findAll(body).mapNotNull { m ->
        val v = m.groupValues[1]
        normalizeVersion(v)?.takeIf { parseSemVer(v)?.let { s -> s.major == 0 && s.pre == null } == true }
    }.maxWithOrNull { a, b -> compareVersions(a, b) }
}

fun signalVersion(changelog: String?, atom: String?): String? {
    val a = changelog?.let { highestChangelogVersion(it) }
    val b = atom?.let { highestAtomVersion(it) }
    return listOfNotNull(a, b).maxWithOrNull { x, y -> compareVersions(x, y) }
}

/** 当接口尚未出现新版本时，按仓库命名规则合成 ReleaseInfo，下载地址仍限定在官方 tag 下载前缀下。 */
fun synthesizeReleaseInfo(version: String, currentVersion: String, notes: String = ""): ReleaseInfo {
    val v = normalizeVersion(version) ?: throw IllegalStateException("无法解析最新版本号")
    val assetUrl = "$UPDATE_RELEASE_DOWNLOAD_PREFIX" + "v$v/" + ANDROID_APK_ASSET_NAME
    val asset = UpdateAsset(ANDROID_APK_ASSET_NAME, 0L, null, assetUrl)
    return ReleaseInfo(
        currentVersion = normalizeVersion(currentVersion) ?: currentVersion,
        latestVersion = v,
        available = isNewerVersion(v, currentVersion),
        releaseName = "v$v",
        notes = notes,
        publishedAt = "",
        releaseUrl = "$UPDATE_REPO_URL/releases/tag/v$v",
        asset = asset,
        sources = buildSources(assetUrl),
    )
}

fun cleanReleaseNotes(markdown: String): String {
    if (markdown.isBlank()) return ""
    var text = markdown.replace("\r\n", "\n")
    text = Regex("<!--[\\s\\S]*?-->").replace(text, "")
    text = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE).replace(text, "\n")
    text = Regex("!\\[[^\\]]*]\\([^)]*\\)").replace(text, "")
    text = Regex("\\[([^\\]]+)]\\([^)]*\\)").replace(text, "$1")
    text = Regex("^#{1,6}[ \\t]*", RegexOption.MULTILINE).replace(text, "")
    text = Regex("^[ \\t]*[-*][ \\t]+", RegexOption.MULTILINE).replace(text, "• ")
    text = Regex("^[ \\t]*>[ \\t]?", RegexOption.MULTILINE).replace(text, "")
    text = Regex("`([^`]*)`").replace(text, "$1")
    text = Regex("\\*\\*([^*]+)\\*\\*").replace(text, "$1")
    text = Regex("__([^_]+)__").replace(text, "$1")
    text = Regex("\\n{3,}").replace(text, "\n\n")
    return text.trim().take(5000)
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.size - 1) {
        value /= 1024.0
        index += 1
    }
    val pattern = if (value >= 100.0) "%.0f %s" else "%.1f %s"
    return String.format(Locale.US, pattern, value, units[index])
}

fun formatSpeed(bps: Long): String = if (bps <= 0L) "—" else "${formatBytes(bps)}/s"

fun progressPercent(downloaded: Long, total: Long): Int {
    if (total <= 0L || downloaded <= 0L) return 0
    return ((downloaded.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
}

fun formatReleaseDate(iso: String): String {
    val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(iso.trim()) ?: return ""
    val (y, m, d) = match.destructured
    return "${y}年${m.toIntOrNull() ?: m}月${d.toIntOrNull() ?: d}日"
}

data class ContentRange(val start: Long, val end: Long, val total: Long?)

/** 解析 HTTP Content-Range 响应头，例如 `bytes 0-1048575/55694430`。 */
fun parseContentRange(header: String?): ContentRange? {
    val raw = header?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val match = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE).matchEntire(raw) ?: return null
    val start = match.groupValues[1].toLongOrNull() ?: return null
    val end = match.groupValues[2].toLongOrNull() ?: return null
    val total = match.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
    if (start < 0 || end < start) return null
    if (total != null && end >= total) return null
    return ContentRange(start, end, total)
}

/** 加速线路被劫持或失效时常返回 HTML 页面，绝不能把它当成安装包写入。 */
fun isHtmlContentType(contentType: String?): Boolean {
    val ct = contentType?.lowercase(Locale.ROOT).orEmpty()
    return ct.contains("text/html") || ct.contains("application/xhtml")
}
