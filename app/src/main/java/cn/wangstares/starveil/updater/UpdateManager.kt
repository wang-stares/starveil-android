package cn.wangstares.starveil.updater

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cn.wangstares.starveil.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.coroutines.CoroutineContext
import kotlin.math.max

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, VERIFYING, READY, ERROR }

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: ReleaseInfo? = null,
    val activeSourceId: String? = null,
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val speedBps: Long = 0L,
    val error: String? = null,
    val cancelling: Boolean = false,
    val dialogOpen: Boolean = false,
    val autoCheck: Boolean = true,
    val autoDownload: Boolean = true,
    val readyVersion: String? = null,
    val readyPath: String? = null,
)

/**
 * 星幕 Android 版本更新管理器：
 * - 自动检查（启动时，30 分钟内不重复）与手动检查；GitHub API 直连失败时自动改走加速线路读取同一份 Release 信息
 * - 自适应分块下载：1 MiB 分块 + Range 断点续传；线路卡住 / 过慢 / 返回网页时立即换下一条线路，已下载进度不丢
 * - 支持取消、重试续传、文件大小与 SHA-256 校验、APK 结构校验，最后通过 FileProvider 拉起系统安装器
 */
class UpdateManager(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        UpdateUiState(
            autoCheck = prefs.getBoolean(KEY_AUTO_CHECK, true),
            autoDownload = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true),
        )
    )
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var suppressedVersion: String? = prefs.getString(KEY_SKIP_VERSION, null)
    private var pendingInstall = false

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    init {
        restoreDownloaded()
    }

    private fun restoreDownloaded() {
        val version = prefs.getString(KEY_DOWNLOADED_VERSION, null)
        val path = prefs.getString(KEY_DOWNLOADED_PATH, null)
        if (version.isNullOrBlank() || path.isNullOrBlank()) {
            clearDownloadedPrefs()
            return
        }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L || !isValidApk(file)) {
            clearDownloadedPrefs()
            return
        }
        if (isNewerVersion(version, BuildConfig.VERSION_NAME)) {
            _state.value = _state.value.copy(
                phase = UpdatePhase.READY,
                readyVersion = version,
                readyPath = file.absolutePath,
                downloaded = file.length(),
                total = file.length(),
            )
        } else {
            // 已升级到该版本或更高版本，清掉旧安装包
            runCatching { file.delete() }
            clearDownloadedPrefs()
        }
    }

    /* ============================ 交互入口 ============================ */

    fun openDialog() {
        val st = _state.value
        _state.update { it.copy(dialogOpen = true) }
        if (st.phase == UpdatePhase.IDLE) check(manual = true)
    }

    fun closeDialog() {
        _state.update { it.copy(dialogOpen = false) }
    }

    fun setAutoCheck(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        _state.update { it.copy(autoCheck = enabled) }
        if (enabled && _state.value.phase == UpdatePhase.IDLE) check(manual = false)
    }

    fun setAutoDownload(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD, enabled).apply()
        _state.update { it.copy(autoDownload = enabled) }
        val st = _state.value
        if (enabled && st.phase == UpdatePhase.AVAILABLE && st.info?.available == true) {
            startDownload()
        }
    }

    /** 启动时调用：自动检查更新（30 分钟内不重复请求）。 */
    fun autoCheckOnLaunch() {
        val st = _state.value
        if (!st.autoCheck) return
        if (st.phase == UpdatePhase.READY) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_AUTO_CHECK, 0L) < AUTO_CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK, now).apply()
        check(manual = false)
    }

    /** 进入设置「关于与更新」页时调用：绕过 30 分钟节流立即重查；正在下载/校验或已有就绪安装包时不打扰。 */
    fun checkOnAboutEnter() {
        val st = _state.value
        if (st.phase == UpdatePhase.CHECKING || st.phase == UpdatePhase.DOWNLOADING ||
            st.phase == UpdatePhase.VERIFYING || st.phase == UpdatePhase.READY
        ) return
        check(manual = false)
    }

    fun check(manual: Boolean) {
        val st = _state.value
        if (manual) _state.update { it.copy(dialogOpen = true) }
        val busy = st.phase == UpdatePhase.CHECKING ||
            st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING
        if (busy) return
        if (st.phase == UpdatePhase.READY) return

        val launched = scope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.CHECKING,
                    error = null,
                    downloaded = 0,
                    total = 0,
                    speedBps = 0,
                    activeSourceId = null,
                    cancelling = false,
                )
            }
            var fetched = false
            try {
                val info = fetchLatest()
                fetched = true
                if (!info.available) {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.UP_TO_DATE,
                            info = info,
                            error = null,
                            downloaded = 0,
                            total = info.asset?.size ?: 0,
                            speedBps = 0,
                            activeSourceId = null,
                        )
                    }
                    return@launch
                }
                val cached = cachedReadyFile(info)
                if (cached != null) {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.READY,
                            info = info,
                            error = null,
                            readyVersion = info.latestVersion,
                            readyPath = cached.absolutePath,
                            downloaded = cached.length(),
                            total = cached.length(),
                            activeSourceId = null,
                            speedBps = 0,
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        phase = UpdatePhase.AVAILABLE,
                        info = info,
                        error = null,
                        downloaded = 0,
                        total = info.asset?.size ?: 0,
                        speedBps = 0,
                        activeSourceId = null,
                    )
                }
                if (suppressedVersion != null && suppressedVersion != info.latestVersion) {
                    suppressedVersion = null
                    prefs.edit().remove(KEY_SKIP_VERSION).apply()
                }
                if (_state.value.autoDownload && suppressedVersion != info.latestVersion) {
                    runDownload(info)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = friendlyError(e)
                val current = _state.value
                if (fetched) {
                    // 下载/校验阶段失败：保留版本信息与已下载进度，方便直接继续下载。
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.AVAILABLE,
                            error = msg,
                            cancelling = false,
                            activeSourceId = null,
                            speedBps = 0,
                        )
                    }
                } else if (manual || current.dialogOpen) {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.ERROR,
                            error = msg,
                            info = null,
                            downloaded = 0,
                            total = 0,
                            cancelling = false,
                            activeSourceId = null,
                            speedBps = 0,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            phase = if (it.phase == UpdatePhase.READY) UpdatePhase.READY else UpdatePhase.IDLE,
                            error = null,
                            cancelling = false,
                            activeSourceId = null,
                            speedBps = 0,
                        )
                    }
                }
            }
        }
        job = launched
        launched.invokeOnCompletion { if (job === launched) job = null }
    }

    fun startDownload() {
        val st = _state.value
        if (st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING ||
            st.phase == UpdatePhase.READY || st.phase == UpdatePhase.CHECKING
        ) return
        val info = st.info
        if (info?.available != true || info.asset == null) {
            check(manual = true)
            return
        }
        // 用户手动点「继续下载 / 重新下载」时解除此前对该版本的取消抑制。
        if (suppressedVersion == info.latestVersion) {
            suppressedVersion = null
            prefs.edit().remove(KEY_SKIP_VERSION).apply()
        }
        val launched = scope.launch {
            try {
                runDownload(info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = UpdatePhase.AVAILABLE,
                        error = friendlyError(e),
                        cancelling = false,
                        activeSourceId = null,
                        speedBps = 0,
                    )
                }
            }
        }
        job = launched
        launched.invokeOnCompletion { if (job === launched) job = null }
    }

    fun cancelDownload() {
        val st = _state.value
        if (st.phase != UpdatePhase.DOWNLOADING && st.phase != UpdatePhase.VERIFYING) return
        suppressedVersion = st.info?.latestVersion
        prefs.edit().putString(KEY_SKIP_VERSION, suppressedVersion).apply()
        _state.update { it.copy(cancelling = true) }
        runCatching { activeConnection?.disconnect() }
        job?.cancel()
    }

    /* ============================ 安装 ============================ */

    fun install(context: Context) {
        val st = _state.value
        val path = st.readyPath ?: prefs.getString(KEY_DOWNLOADED_PATH, null)
        val file = path?.let { File(it) }
        if (file == null || !file.isFile) {
            clearDownloadedPrefs()
            _state.update {
                it.copy(
                    error = "安装包不存在，请重新下载",
                    phase = if (it.info?.available == true) UpdatePhase.AVAILABLE else UpdatePhase.IDLE,
                    readyVersion = null,
                    readyPath = null,
                    downloaded = 0,
                )
            }
            return
        }
        if (!hasInstallPermission(context)) {
            pendingInstall = true
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
            } catch (e: Exception) {
                pendingInstall = false
                _state.update { it.copy(error = "无法打开安装权限设置，请在系统设置中允许星幕安装应用") }
            }
            return
        }
        launchInstaller(context, file)
    }

    /** 用户从「安装未知应用」设置页授权返回后调用；若已授权则直接拉起安装器。 */
    fun resumePendingInstallIfNeeded(context: Context) {
        if (!pendingInstall) return
        pendingInstall = false
        val path = _state.value.readyPath ?: prefs.getString(KEY_DOWNLOADED_PATH, null) ?: return
        val file = File(path)
        if (!file.isFile) return
        if (hasInstallPermission(context)) launchInstaller(context, file)
    }

    private fun hasInstallPermission(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    private fun launchInstaller(context: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            _state.update { it.copy(error = null) }
        } catch (e: Exception) {
            _state.update { it.copy(error = "无法启动系统安装器：${e.message ?: "未知错误"}") }
        }
    }

    /* ============================ 检查更新 ============================ */

    private suspend fun fetchLatest(): ReleaseInfo {
        // 与桌面端 v0.21.4 对齐：Releases 列表 + latest 多线路并发，限时 6 秒，只取 0.x 正式版最高。
        val results: List<Result<ReleaseInfo?>> = withTimeoutOrNull(6_000L) {
            coroutineScope {
                val latestJobs = updateApiUrls().map { url ->
                    async(Dispatchers.IO) { runCatching { fetchLatestFrom(url) as ReleaseInfo? } }
                }
                val listJobs = updateReleaseListUrls().map { url ->
                    async(Dispatchers.IO) { runCatching { fetchReleaseListFrom(url) } }
                }
                (latestJobs + listJobs).awaitAll()
            }
        } ?: emptyList()

        val infos = results.mapNotNull { it.getOrNull() }
        val best = mergeReleaseCandidates(infos)
        if (best != null && best.available) return best
        if (best == null) {
            val message = results.mapNotNull { it.exceptionOrNull() }
                .map { friendlyError(it) }
                .firstOrNull { it.isNotBlank() }
            throw IllegalStateException(message ?: "检查更新超时，请稍后重试")
        }
        // 接口显示已是最新：再交叉校验仓库 CHANGELOG.md 与 releases.atom，避免接口延迟或缓存导致漏更。
        return probeReleaseSignals(best)
    }

    /** 弱信号补查：仅当 CHANGELOG / releases.atom 出现比接口更高且比当前更新的 0.x 版本时才补查 tag 或按命名规律合成。 */
    private suspend fun probeReleaseSignals(base: ReleaseInfo): ReleaseInfo {
        val nonce = System.currentTimeMillis()
        val docs: List<Result<String>> = withTimeoutOrNull(4_500L) {
            coroutineScope {
                val changelogJobs = updateChangelogUrls(nonce).map { url ->
                    async(Dispatchers.IO) { runCatching { fetchText(url, connectMs = 3_000, readMs = 3_500) } }
                }
                val atomJobs = updateAtomUrls(nonce).map { url ->
                    async(Dispatchers.IO) { runCatching { fetchText(url, connectMs = 3_000, readMs = 3_500) } }
                }
                (changelogJobs + atomJobs).awaitAll()
            }
        } ?: return base
        val half = docs.size / 2
        val changelog = docs.take(half).firstNotNullOfOrNull { it.getOrNull() }
        val atom = docs.drop(half).firstNotNullOfOrNull { it.getOrNull() }
        val signal = signalVersion(changelog, atom) ?: return base
        if (!isNewerVersion(signal, base.latestVersion)) return base
        if (!isNewerVersion(signal, BuildConfig.VERSION_NAME)) return base

        val tagResult: Result<ReleaseInfo>? = withTimeoutOrNull(3_200L) {
            coroutineScope {
                updateTagUrls(signal).map { url ->
                    async(Dispatchers.IO) { runCatching { fetchLatestFrom(url) } }
                }.awaitAll().firstOrNull { it.isSuccess }
            }
        }
        val fromTag = tagResult?.getOrNull()
        if (fromTag != null && fromTag.latestVersion == normalizeVersion(signal)) return fromTag
        return synthesizeReleaseInfo(signal, BuildConfig.VERSION_NAME)
    }

    private fun fetchReleaseListFrom(apiUrl: String): ReleaseInfo? {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code != 200) throw IllegalStateException("检查更新失败（HTTP $code）")
            if (isHtmlContentType(conn.contentType)) throw IllegalStateException("更新接口返回了网页而不是版本信息")
            return parseReleasesListJson(body, BuildConfig.VERSION_NAME)
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: IOException) {
            throw IllegalStateException("网络连接失败，请检查网络后重试", e)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun fetchText(url: String, connectMs: Int = 3_000, readMs: Int = 4_000): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            if (isHtmlContentType(conn.contentType)) throw IllegalStateException("返回了网页而不是更新记录")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun fetchLatestFrom(apiUrl: String): ReleaseInfo {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code != 200) {
                val parsedError = runCatching { parseReleaseJson(body, BuildConfig.VERSION_NAME) }
                    .exceptionOrNull()?.message
                throw IllegalStateException(parsedError ?: "检查更新失败（HTTP $code）")
            }
            if (isHtmlContentType(conn.contentType)) throw IllegalStateException("更新接口返回了网页而不是版本信息")
            return parseReleaseJson(body, BuildConfig.VERSION_NAME)
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: IOException) {
            throw IllegalStateException("网络连接失败，请检查网络后重试", e)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun cachedReadyFile(info: ReleaseInfo): File? {
        val asset = info.asset ?: return null
        val version = normalizeVersion(info.latestVersion) ?: return null
        val file = File(updatesDir(), apkName(version))
        if (!file.isFile || file.length() <= 0L || !isValidApk(file)) return null
        if (asset.size > 0 && file.length() != asset.size) return null
        if (asset.sha256 != null) {
            val actual = runCatching { sha256Hex(file) }.getOrNull() ?: return null
            if (!actual.equals(asset.sha256, ignoreCase = true)) {
                runCatching { file.delete() }
                return null
            }
        }
        return file
    }

    /* ============================ 自适应分块下载 ============================ */

    private suspend fun runDownload(info: ReleaseInfo) {
        val asset = info.asset
        if (asset == null) {
            _state.update { it.copy(phase = UpdatePhase.ERROR, error = "该版本没有可用的安卓安装包") }
            return
        }
        if (info.sources.isEmpty()) {
            _state.update { it.copy(phase = UpdatePhase.ERROR, error = "没有可用的下载源") }
            return
        }
        val version = normalizeVersion(info.latestVersion)
        if (version == null || !isSafeVersionToken(version)) {
            _state.update { it.copy(phase = UpdatePhase.ERROR, error = "最新版本号格式不正确") }
            return
        }
        val dir = updatesDir()
        val finalFile = File(dir, apkName(version))
        val part = File(dir, apkName(version) + ".part")
        val initialOffset = if (part.exists()) part.length() else 0L

        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADING,
                error = null,
                activeSourceId = null,
                downloaded = if (asset.size > 0 && initialOffset > asset.size) 0L else initialOffset,
                total = asset.size,
                speedBps = 0,
                cancelling = false,
            )
        }

        val ctx = kotlin.coroutines.coroutineContext
        try {
            val total = downloadAdaptive(
                sources = info.sources,
                part = part,
                initialTotal = asset.size,
                ctx = ctx,
                onSource = { source ->
                    _state.update { it.copy(activeSourceId = source.id, speedBps = 0L) }
                },
                onProgress = { downloaded, knownTotal, speed ->
                    _state.update {
                        it.copy(
                            downloaded = downloaded,
                            total = if (knownTotal > 0) knownTotal else it.total,
                            speedBps = speed,
                        )
                    }
                },
            )

            _state.update {
                it.copy(
                    phase = UpdatePhase.VERIFYING,
                    activeSourceId = null,
                    speedBps = 0L,
                    downloaded = part.length(),
                    total = total,
                )
            }
            val actualSize = part.length()
            if (actualSize <= 0L || (total > 0L && actualSize != total)) {
                part.delete()
                throw IOException("安装包大小校验失败（应为 ${formatBytes(total)}，实际 ${formatBytes(actualSize)}），请重新下载")
            }
            if (asset.sha256 != null) {
                val actual = withContext(Dispatchers.IO) { sha256Hex(part) }
                if (!actual.equals(asset.sha256, ignoreCase = true)) {
                    part.delete()
                    throw IOException("安装包完整性校验失败，已丢弃损坏文件，请重新下载")
                }
            }
            if (!isValidApk(part)) {
                part.delete()
                throw IOException("下载到的文件不是有效的安卓安装包，已丢弃，请重试")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) {
                part.delete()
                throw IOException("无法保存安装包，请检查存储空间")
            }
            dir.listFiles()?.forEach { f -> if (f.name != finalFile.name) runCatching { f.delete() } }
            prefs.edit()
                .putString(KEY_DOWNLOADED_VERSION, info.latestVersion)
                .putString(KEY_DOWNLOADED_PATH, finalFile.absolutePath)
                .apply()
            _state.update {
                it.copy(
                    phase = UpdatePhase.READY,
                    readyVersion = info.latestVersion,
                    readyPath = finalFile.absolutePath,
                    downloaded = finalFile.length(),
                    total = finalFile.length(),
                    speedBps = 0L,
                    activeSourceId = null,
                    cancelling = false,
                    error = null,
                )
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                _state.update {
                    it.copy(
                        phase = if (it.info?.available == true) UpdatePhase.AVAILABLE else UpdatePhase.IDLE,
                        cancelling = false,
                        activeSourceId = null,
                        speedBps = 0L,
                        downloaded = if (part.exists()) part.length() else 0L,
                        total = it.info?.asset?.size ?: 0L,
                        error = null,
                    )
                }
            }
            throw e
        }
    }

    /**
     * 自适应分块下载：按线路顺序尝试，每个请求只取 1 MiB 并写入同一个 .part 文件。
     * 某条线路连接失败、超时、速度过慢或返回不完整时，保留已写入字节并立即切换下一条线路继续。
     */
    private suspend fun downloadAdaptive(
        sources: List<UpdateSource>,
        part: File,
        initialTotal: Long,
        ctx: CoroutineContext,
        onSource: (UpdateSource) -> Unit,
        onProgress: (Long, Long, Long) -> Unit,
    ): Long {
        var total = initialTotal
        var offset = if (part.exists()) part.length() else 0L
        if (total > 0L && offset > total) {
            part.delete()
            offset = 0L
        }
        val failures = IntArray(sources.size)
        var idx = 0
        var lastError = "未知错误"
        while (total <= 0L || offset < total) {
            if (!ctx.isActive) throw CancellationException()
            var chosen = -1
            for (step in sources.indices) {
                val cand = (idx + step) % sources.size
                if (failures[cand] < MAX_SOURCE_FAILURES) {
                    chosen = cand
                    break
                }
            }
            if (chosen < 0) break
            idx = chosen
            val source = sources[idx]
            onSource(source)
            val before = offset
            try {
                val newTotal = withContext(Dispatchers.IO) {
                    downloadChunk(source, part, offset, total, ctx) { written, speed ->
                        onProgress(written, total, speed)
                    }
                }
                offset = if (part.exists()) part.length() else 0L
                if (newTotal > 0L) {
                    if (total > 0L && newTotal != total) throw IOException("文件大小发生变化")
                    total = newTotal
                }
                if (offset <= before) throw IOException("线路没有返回数据")
                failures[idx] = max(0, failures[idx] - 1)
                if (total <= 0L) total = offset
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!ctx.isActive) throw CancellationException()
                offset = if (part.exists()) part.length() else 0L
                if (total > 0L && offset > total) {
                    part.delete()
                    offset = 0L
                }
                if (offset > before) onProgress(offset, total, 0L)
                failures[idx] += 1
                lastError = "${source.label}：${friendlyError(e)}"
                idx = (idx + 1) % sources.size
            }
        }
        if (total <= 0L) total = offset
        if (offset <= 0L || (total > 0L && offset < total)) {
            val percent = if (total > 0L) ((offset * 100.0) / total).toInt().coerceIn(0, 99) else 0
            val saved = if (offset > 0L) "；已保留 $percent%（${formatBytes(offset)}），点「继续下载」会从断点恢复" else ""
            throw IOException("下载未完成：$lastError$saved")
        }
        return total
    }

    /** 读取一段（最多 UPDATE_CHUNK_BYTES），返回文件总大小；支持 206 断点续传与 200 单流兜底。 */
    private fun downloadChunk(
        source: UpdateSource,
        part: File,
        startOffset: Long,
        knownTotal: Long,
        ctx: CoroutineContext,
        onProgress: (Long, Long) -> Unit,
    ): Long {
        val chunkEnd = if (knownTotal > 0L) {
            minOf(knownTotal - 1L, startOffset + UPDATE_CHUNK_BYTES - 1L)
        } else {
            startOffset + UPDATE_CHUNK_BYTES - 1L
        }
        val conn = (URL(source.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Range", "bytes=$startOffset-$chunkEnd")
        }
        activeConnection = conn
        try {
            val code = conn.responseCode
            if (isHtmlContentType(conn.contentType)) throw IOException("线路返回了网页而不是安装包")
            if (code == 416 && knownTotal > 0L && startOffset == knownTotal) return knownTotal
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            if (code == 200 && startOffset > 0L) throw IOException("线路不支持断点续传")

            var total = knownTotal
            val readLimit: Long
            if (code == 206) {
                val cr = parseContentRange(conn.getHeaderField("Content-Range"))
                    ?: throw IOException("线路未返回分段范围")
                if (cr.start != startOffset) throw IOException("线路返回的数据位置不正确")
                if (cr.total != null && cr.total > 0L) {
                    if (knownTotal > 0L && cr.total != knownTotal) throw IOException("线路返回的文件大小不一致")
                    total = cr.total
                }
                val endInclusive = if (total > 0L) minOf(chunkEnd, total - 1L) else chunkEnd
                readLimit = endInclusive + 1L
            } else {
                val len = conn.contentLengthLong.takeIf { it > 0L } ?: knownTotal
                if (len > 0L) {
                    if (knownTotal > 0L && len != knownTotal) throw IOException("线路返回的文件大小不一致")
                    total = len
                    readLimit = len
                } else {
                    readLimit = Long.MAX_VALUE
                }
            }
            if (readLimit <= startOffset) return if (total > 0L) total else startOffset

            RandomAccessFile(part, "rw").use { raf ->
                raf.setLength(startOffset)
                raf.seek(startOffset)
                conn.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    var offset = startOffset
                    var attemptBytes = 0L
                    val started = System.nanoTime()
                    var lastEmit = 0L
                    while (offset < readLimit) {
                        if (!ctx.isActive) throw CancellationException()
                        val want = minOf(buf.size.toLong(), readLimit - offset).toInt()
                        val n = input.read(buf, 0, want)
                        if (n < 0) break
                        if (n == 0) continue
                        raf.write(buf, 0, n)
                        offset += n
                        attemptBytes += n
                        val now = System.nanoTime()
                        // 6 秒内不足 128 KB（约 21 KB/s）视为线路卡限速，立即换源而不是干等。
                        if (readLimit - startOffset > 128 * 1024L &&
                            now - started >= 6_000_000_000L && attemptBytes < 128 * 1024L
                        ) {
                            throw IOException("线路速度过慢")
                        }
                        if (now - lastEmit >= 120_000_000L) {
                            val speed = (attemptBytes * 1_000_000_000L) / max(1L, now - started)
                            onProgress(offset, speed)
                            lastEmit = now
                        }
                    }
                    if (code == 206 && offset < readLimit) throw IOException("连接中断")
                    if (code == 200 && total <= 0L) total = offset
                    val speed = (attemptBytes * 1_000_000_000L) / max(1L, System.nanoTime() - started)
                    onProgress(offset, speed)
                }
            }
            return if (total > 0L) total else part.length()
        } catch (e: IOException) {
            if (!ctx.isActive) throw CancellationException()
            throw e
        } finally {
            if (activeConnection === conn) activeConnection = null
            runCatching { conn.disconnect() }
        }
    }

    /* ============================ 工具 ============================ */

    private fun updatesDir(): File = File(app.filesDir, "updates").apply { mkdirs() }

    private fun apkName(version: String): String = "StarVeil-v$version.apk"

    private fun isValidApk(file: File): Boolean {
        if (!file.isFile || file.length() < 64 * 1024L) return false
        return runCatching {
            ZipFile(file).use { zip -> zip.getEntry("AndroidManifest.xml") != null }
        }.getOrDefault(false)
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun friendlyError(e: Throwable): String = when (e) {
        is IllegalStateException -> e.message ?: "更新失败"
        is IllegalArgumentException -> e.message ?: "更新参数无效"
        is java.net.SocketTimeoutException -> "连接超时"
        is java.net.UnknownHostException -> "无法连接服务器"
        is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "网络连接中断"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "更新失败"
    }

    private fun clearDownloadedPrefs() {
        prefs.edit()
            .remove(KEY_DOWNLOADED_VERSION)
            .remove(KEY_DOWNLOADED_PATH)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "starveil_update"
        private const val KEY_AUTO_CHECK = "auto_check"
        private const val KEY_AUTO_DOWNLOAD = "auto_download"
        private const val KEY_LAST_AUTO_CHECK = "last_auto_check"
        private const val KEY_DOWNLOADED_VERSION = "downloaded_version"
        private const val KEY_DOWNLOADED_PATH = "downloaded_path"
        private const val KEY_SKIP_VERSION = "skip_version"
        private const val AUTO_CHECK_INTERVAL_MS = 30 * 60 * 1000L
        private const val MAX_SOURCE_FAILURES = 2
    }
}
