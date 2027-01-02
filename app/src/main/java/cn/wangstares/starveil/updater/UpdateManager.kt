package cn.wangstares.starveil.updater

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.SystemClock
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
import kotlinx.coroutines.delay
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
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import kotlin.coroutines.CoroutineContext
import kotlin.math.max
import kotlin.math.min

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, VERIFYING, READY, ERROR }

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: ReleaseInfo? = null,
    val activeSourceId: String? = null,
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val speedBps: Long = 0L,
    val progressNote: String? = null,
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
 * - 并行分块下载：256 KiB 分块、最多 8 路并发、`.part.mask` 位图记录进度；单条线路失败短冷却后自动换线，
 *   单块持续换线重试到连续 2 分钟无新数据才失败，失败后自动按 3s→30s 退避续传（最多 10 次），网络恢复立即续传
 * - 支持多条星幕 CDN 镜像兜底、取消、重试续传、文件大小与 SHA-256 校验、APK 结构校验，最后通过 FileProvider 拉起系统安装器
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
    private var retryJob: Job? = null
    private var downloadRetries = 0
    private var suppressedVersion: String? = prefs.getString(KEY_SKIP_VERSION, null)
    private var pendingInstall = false

    private val activeConnections: MutableSet<HttpURLConnection> =
        Collections.newSetFromMap(ConcurrentHashMap<HttpURLConnection, Boolean>())

    init {
        restoreDownloaded()
        registerNetworkRecovery()
    }

    /** 断网导致下载失败并进入自动重试倒计时后，网络一恢复就立即续传并重置重试次数。 */
    private fun registerNetworkRecovery() {
        try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val st = _state.value
                    val info = st.info ?: return
                    if (st.phase != UpdatePhase.ERROR || !info.available || info.asset == null) return
                    if (suppressedVersion == info.latestVersion || job?.isActive == true) return
                    scope.launch {
                        val cur = _state.value
                        if (cur.phase == UpdatePhase.ERROR && cur.info?.latestVersion == info.latestVersion &&
                            suppressedVersion != info.latestVersion && job?.isActive != true
                        ) {
                            launchDownload(info, resetRetries = true)
                        }
                    }
                }
            })
        } catch (_: Exception) {
            // 没有网络状态权限或运行环境不支持时忽略，仍保留退避自动重试。
        }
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
        // 与桌面端一致：上次「已是最新」或版本检查失败的结果可能已经过时；
        // 正在下载 / 校验、已有待安装包或下载失败等待自动重试时保持现状。
        if (st.phase == UpdatePhase.IDLE || st.phase == UpdatePhase.UP_TO_DATE ||
            (st.phase == UpdatePhase.ERROR && st.info?.available != true)
        ) {
            check(manual = true)
        }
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
            st.phase == UpdatePhase.VERIFYING || st.phase == UpdatePhase.READY ||
            st.phase == UpdatePhase.AVAILABLE || (st.phase == UpdatePhase.ERROR && st.info?.available == true)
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
        if (manual) {
            cancelRetryTimer()
            downloadRetries = 0
        }

        val launched = scope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.CHECKING,
                    error = null,
                    progressNote = null,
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
                            progressNote = null,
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
                            progressNote = null,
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
                        progressNote = null,
                        downloaded = resumeDownloadedBytes(File(updatesDir(), apkName(normalizeVersion(info.latestVersion) ?: "") + ".part"), info.asset?.size ?: 0L),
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
                    launchDownload(info, resetRetries = true)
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
                            phase = if (it.info?.available == true) UpdatePhase.ERROR else UpdatePhase.AVAILABLE,
                            error = msg,
                            progressNote = null,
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
                            progressNote = null,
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
                            progressNote = null,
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
        // 用户手动点「继续下载 / 重新下载」时解除此前对该版本的取消抑制，并重置自动重试次数。
        if (suppressedVersion == info.latestVersion) {
            suppressedVersion = null
            prefs.edit().remove(KEY_SKIP_VERSION).apply()
        }
        launchDownload(info, resetRetries = true)
    }

    fun cancelDownload() {
        val st = _state.value
        if (st.phase != UpdatePhase.DOWNLOADING && st.phase != UpdatePhase.VERIFYING) return
        suppressedVersion = st.info?.latestVersion
        prefs.edit().putString(KEY_SKIP_VERSION, suppressedVersion).apply()
        cancelRetryTimer()
        downloadRetries = 0
        _state.update { it.copy(cancelling = true, progressNote = null) }
        disconnectActiveConnections()
        job?.cancel()
    }

    private fun cancelRetryTimer() {
        retryJob?.cancel()
        retryJob = null
    }

    private fun disconnectActiveConnections() {
        for (conn in activeConnections.toList()) {
            runCatching { conn.disconnect() }
        }
    }

    /** 启动一次下载；失败后按 3s→30s 退避自动续传最多 10 次，保留已完成分块。 */
    private fun launchDownload(info: ReleaseInfo, resetRetries: Boolean) {
        cancelRetryTimer()
        if (resetRetries) downloadRetries = 0
        val launched = scope.launch {
            try {
                runDownload(info)
                cancelRetryTimer()
                downloadRetries = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleDownloadFailure(info, e)
            }
        }
        job = launched
        launched.invokeOnCompletion { if (job === launched) job = null }
    }

    private fun handleDownloadFailure(info: ReleaseInfo, e: Throwable) {
        if (suppressedVersion == info.latestVersion) return
        val cur = _state.value
        if (cur.info?.latestVersion != info.latestVersion) return
        val base = friendlyError(e).trim().trimEnd('。', '；', ';', '，', ',', ' ')
        if (downloadRetries < MAX_UPDATE_AUTO_RETRIES) {
            downloadRetries += 1
            val delayMs = updateRetryDelayMs(downloadRetries)
            val seconds = max(1L, delayMs / 1000L)
            _state.update {
                it.copy(
                    phase = UpdatePhase.ERROR,
                    error = "$base；已保留下载进度，${seconds} 秒后自动继续重试（第 ${downloadRetries}/$MAX_UPDATE_AUTO_RETRIES 次）",
                    cancelling = false,
                    activeSourceId = null,
                    speedBps = 0L,
                    progressNote = null,
                )
            }
            cancelRetryTimer()
            retryJob = scope.launch {
                delay(delayMs)
                retryJob = null
                val st = _state.value
                if (st.phase == UpdatePhase.ERROR && st.info?.latestVersion == info.latestVersion &&
                    st.info?.available == true && suppressedVersion != info.latestVersion && job?.isActive != true
                ) {
                    launchDownload(info, resetRetries = false)
                }
            }
        } else {
            _state.update {
                it.copy(
                    phase = UpdatePhase.ERROR,
                    error = "$base；自动重试已达上限，请点击「继续下载」手动重试，已下载部分不会丢失。",
                    cancelling = false,
                    activeSourceId = null,
                    speedBps = 0L,
                    progressNote = null,
                )
            }
        }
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

    /* ============================ 并行分块下载 ============================ */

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
        val ctx = kotlin.coroutines.coroutineContext
        val initialDownloaded = resumeDownloadedBytes(part, asset.size)

        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADING,
                error = null,
                progressNote = null,
                activeSourceId = null,
                downloaded = initialDownloaded,
                total = asset.size,
                speedBps = 0,
                cancelling = false,
            )
        }

        try {
            val total = if (asset.size > 0L) {
                downloadParallel(info.sources, part, asset.size, ctx) { downloaded, speed, sourceId, note ->
                    _state.update { st ->
                        st.copy(
                            downloaded = downloaded,
                            total = asset.size,
                            speedBps = speed,
                            activeSourceId = if (note != null) null else sourceId,
                            progressNote = note,
                        )
                    }
                }
            } else {
                downloadAdaptive(
                    sources = info.sources,
                    part = part,
                    initialTotal = 0L,
                    ctx = ctx,
                    onSource = { source ->
                        _state.update { it.copy(activeSourceId = source.id, speedBps = 0L, progressNote = null) }
                    },
                    onProgress = { downloaded, knownTotal, speed ->
                        _state.update {
                            it.copy(
                                downloaded = downloaded,
                                total = if (knownTotal > 0) knownTotal else it.total,
                                speedBps = speed,
                                progressNote = null,
                            )
                        }
                    },
                )
            }

            _state.update {
                it.copy(
                    phase = UpdatePhase.VERIFYING,
                    activeSourceId = null,
                    speedBps = 0L,
                    progressNote = null,
                    downloaded = part.length(),
                    total = total,
                )
            }
            val actualSize = part.length()
            if (actualSize <= 0L || (total > 0L && actualSize != total)) {
                deletePartial(part)
                throw IOException("安装包大小校验失败（应为 ${formatBytes(total)}，实际 ${formatBytes(actualSize)}），请重新下载")
            }
            if (asset.sha256 != null) {
                val actual = withContext(Dispatchers.IO) { sha256Hex(part) }
                if (!actual.equals(asset.sha256, ignoreCase = true)) {
                    deletePartial(part)
                    throw IOException("安装包完整性校验失败，已丢弃损坏文件，请重新下载")
                }
            }
            if (!isValidApk(part)) {
                deletePartial(part)
                throw IOException("下载到的文件不是有效的安卓安装包，已丢弃，请重试")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) {
                deletePartial(part)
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
                    progressNote = null,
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
                        progressNote = null,
                        downloaded = resumeDownloadedBytes(part, asset.size),
                        total = it.info?.asset?.size ?: 0L,
                        error = null,
                    )
                }
            }
            throw e
        }
    }

    /**
     * 并行分块下载：256 KiB 一块，最多 8 路并发；单块写 `.part` 对应偏移并在 `.part.mask` 位图落盘。
     * 并发测速优选可用线路；单条线路失败只进入短冷却并自动换线，单块持续换线重试直到恢复或连续 2 分钟无新数据。
     */
    private suspend fun downloadParallel(
        sources: List<UpdateSource>,
        part: File,
        total: Long,
        ctx: CoroutineContext,
        onProgress: (downloaded: Long, speedBps: Long, sourceId: String?, note: String?) -> Unit,
    ): Long {
        val blockCount = parallelBlockCount(total)
        val maskFile = maskFileFor(part)
        val partLen = if (part.exists()) part.length() else 0L
        val existingMask = if (maskFile.isFile && maskFile.length().toInt() == blockCount) {
            runCatching { maskFile.readBytes() }.getOrNull()
        } else null
        val completed = completedBlocksForResume(partLen, total, existingMask)
        val mask = try {
            RandomAccessFile(maskFile, "rw").also { raf ->
                raf.setLength(0)
                raf.seek(0)
                raf.write(maskBytesOf(completed))
            }
        } catch (e: Exception) {
            throw IOException("无法保存下载进度：${e.message ?: "存储不可用"}")
        }
        try {
            try {
                RandomAccessFile(part, "rw").use { it.setLength(total) }
            } catch (e: Exception) {
                throw IOException("无法写入安装包：${e.message ?: "存储空间不足"}")
            }
            val missing = completed.indices.filter { !completed[it] }
            val initialDone = completedBytesOf(completed, total)
            if (missing.isEmpty()) {
                onProgress(total, 0L, sources.firstOrNull()?.id, null)
                return total
            }

            val order = rankSourcesByProbe(sources, ctx)
            val ledger = BlockLedger(completed, mask)
            val next = AtomicInteger(0)
            val doneBytes = AtomicLong(initialDone)
            val preferred = AtomicInteger(order.firstOrNull() ?: 0)
            val failed = AtomicReference<String?>(null)
            val stop = AtomicBoolean(false)
            val health = Array(sources.size) { SourceHealth() }
            val startMs = SystemClock.elapsedRealtime()
            val activityMs = AtomicLong(0L)
            val workers = min(UPDATE_PARALLEL_WORKERS, missing.size)

            coroutineScope {
                val watcher = launch {
                    var lastBytes = doneBytes.get()
                    var lastTick = SystemClock.elapsedRealtime()
                    var smoothed = 0.0
                    while (isActive) {
                        delay(200)
                        val nowBytes = min(doneBytes.get(), total)
                        val now = SystemClock.elapsedRealtime()
                        val dt = max(1L, now - lastTick) / 1000.0
                        val raw = (nowBytes - lastBytes).coerceAtLeast(0L) / dt
                        smoothed = if (smoothed <= 0.0) raw else smoothed * 0.55 + raw * 0.45
                        val nowMs = now - startMs
                        val stalled = nowMs - activityMs.get() > 5_000L
                        if (stalled) {
                            onProgress(nowBytes, 0L, null, "网络波动，正在自动换线重试（进度已保留）")
                        } else {
                            onProgress(nowBytes, smoothed.toLong().coerceAtLeast(0L), sources.getOrNull(preferred.get())?.id, null)
                        }
                        lastBytes = nowBytes
                        lastTick = now
                    }
                }
                val workerJobs = (0 until workers).map { workerId ->
                    launch(Dispatchers.IO) {
                        val raf = RandomAccessFile(part, "rw")
                        try {
                            while (isActive && !stop.get()) {
                                val pos = next.getAndIncrement()
                                if (pos >= missing.size) break
                                val blockIndex = missing[pos]
                                val start = parallelBlockStart(blockIndex)
                                val end = parallelBlockEnd(blockIndex, total)
                                var blockOk = false
                                var attempts = 0
                                var lastError = ""
                                while (isActive && !stop.get()) {
                                    val nowMs = SystemClock.elapsedRealtime() - startMs
                                    if (nowMs - activityMs.get() > UPDATE_STALL_TIMEOUT_MS) {
                                        val detail = if (lastError.isEmpty()) "网络连接中断" else lastError
                                        failed.compareAndSet(null, "网络暂时不可用（$detail）。已保留下载进度")
                                        stop.set(true)
                                        break
                                    }
                                    var localOrder = order.filter { health[it].isReady(nowMs) }.toMutableList()
                                    if (localOrder.isEmpty()) {
                                        val waitMs = health.minOf { it.remainingCooldownMs(nowMs) }.coerceIn(50L, 400L)
                                        delay(waitMs)
                                        continue
                                    }
                                    val best = preferred.get()
                                    val bestPos = localOrder.indexOf(best)
                                    if (bestPos > 0) {
                                        localOrder = (localOrder.drop(bestPos) + localOrder.take(bestPos)).toMutableList()
                                    } else if (bestPos < 0 && attempts == 0 && localOrder.size > 1) {
                                        val shift = workerId % localOrder.size
                                        if (shift > 0) localOrder = (localOrder.drop(shift) + localOrder.take(shift)).toMutableList()
                                    }
                                    for (si in localOrder) {
                                        if (!isActive || stop.get()) break
                                        val source = sources[si]
                                        try {
                                            fetchBlockRange(source, raf, start, end, total, ctx, stop) {
                                                activityMs.set(SystemClock.elapsedRealtime() - startMs)
                                            }
                                            health[si].noteSuccess()
                                            if (ledger.markDone(blockIndex)) doneBytes.addAndGet(end - start + 1L)
                                            preferred.set(si)
                                            activityMs.set(SystemClock.elapsedRealtime() - startMs)
                                            blockOk = true
                                            break
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (e: Exception) {
                                            if (!isActive) throw CancellationException()
                                            if (stop.get()) break
                                            val failedAt = SystemClock.elapsedRealtime() - startMs
                                            health[si].noteFailure(failedAt)
                                            lastError = "${source.label}：${friendlyError(e)}"
                                            if (preferred.get() == si) {
                                                val nextPref = order.firstOrNull { it != si && health[it].isReady(failedAt) } ?: si
                                                preferred.set(nextPref)
                                            }
                                        }
                                    }
                                    if (blockOk || stop.get() || !isActive) break
                                    attempts += 1
                                    delay(parallelRetryBackoffMs(attempts - 1))
                                }
                            }
                        } finally {
                            runCatching { raf.close() }
                        }
                    }
                }
                for (w in workerJobs) w.join()
                watcher.cancel()
            }
            if (!ctx.isActive) throw CancellationException()
            failed.get()?.let { throw IOException(it) }
            if (missing.any { !ledger.completed[it] }) throw IOException("下载未完成，已保留下载进度")
            onProgress(total, 0L, sources.getOrNull(preferred.get())?.id, null)
            return total
        } finally {
            runCatching { mask.close() }
        }
    }

    private class BlockLedger(val completed: BooleanArray, val mask: RandomAccessFile) {
        @Synchronized
        fun markDone(index: Int): Boolean {
            if (completed[index]) return false
            completed[index] = true
            mask.seek(index.toLong())
            mask.write(1)
            return true
        }
    }

    private class SourceHealth {
        private var failures = 0
        private var cooldownUntilMs = 0L

        @Synchronized
        fun isReady(nowMs: Long): Boolean = nowMs >= cooldownUntilMs

        @Synchronized
        fun remainingCooldownMs(nowMs: Long): Long = (cooldownUntilMs - nowMs).coerceAtLeast(0L)

        @Synchronized
        fun noteFailure(nowMs: Long) {
            failures += 1
            cooldownUntilMs = nowMs + sourceCooldownMs(failures)
        }

        @Synchronized
        fun noteSuccess() {
            failures = 0
            cooldownUntilMs = 0L
        }
    }

    /** 并发探测各线路首段 128 KiB 速度；只承认 206 分段响应，失败线路排在最后兜底。 */
    private suspend fun rankSourcesByProbe(sources: List<UpdateSource>, ctx: CoroutineContext): List<Int> {
        val scored: List<Pair<Int, Long>> = withTimeoutOrNull(9_000L) {
            coroutineScope {
                sources.mapIndexed { i, source ->
                    async(Dispatchers.IO) {
                        val speed = runCatching { probeSourceSpeed(source, ctx) }.getOrNull()
                        if (speed != null) i to speed else null
                    }
                }.awaitAll().filterNotNull()
            }
        } ?: emptyList()
        val order = scored.sortedByDescending { it.second }.map { it.first }.toMutableList()
        for (i in sources.indices) if (i !in order) order.add(i)
        return order
    }

    private fun probeSourceSpeed(source: UpdateSource, ctx: CoroutineContext): Long? {
        val started = System.nanoTime()
        val conn = openHttpConnection(source.url, connectMs = 4_000, readMs = 4_000)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Range", "bytes=0-${UPDATE_PROBE_BYTES - 1}")
        activeConnections.add(conn)
        try {
            if (conn.responseCode != 206) return null
            if (isHtmlContentType(conn.contentType)) return null
            var got = 0L
            conn.inputStream.use { input ->
                val buf = ByteArray(32 * 1024)
                while (got < UPDATE_PROBE_BYTES) {
                    if (!ctx.isActive) return null
                    if ((System.nanoTime() - started) / 1_000_000L > UPDATE_PROBE_MAX_MS) break
                    val want = minOf(buf.size.toLong(), UPDATE_PROBE_BYTES - got).toInt()
                    val n = input.read(buf, 0, want)
                    if (n < 0) break
                    if (n > 0) got += n
                }
            }
            if (got < 16 * 1024L) return null
            val secs = max(1L, System.nanoTime() - started) / 1_000_000_000.0
            return (got / secs).toLong()
        } catch (e: Exception) {
            return null
        } finally {
            activeConnections.remove(conn)
            runCatching { conn.disconnect() }
        }
    }

    private fun openHttpConnection(
        url: String,
        connectMs: Int,
        readMs: Int,
        useSystemProxy: Boolean = true,
    ): HttpURLConnection {
        val raw = if (useSystemProxy) URL(url).openConnection() else URL(url).openConnection(Proxy.NO_PROXY)
        return (raw as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            requestMethod = "GET"
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
        }
    }

    /** 下载一个分段块并写到 `.part` 对应偏移；系统代理连接失败时自动绕过代理直连重试一次。 */
    private fun fetchBlockRange(
        source: UpdateSource,
        raf: RandomAccessFile,
        start: Long,
        end: Long,
        total: Long,
        ctx: CoroutineContext,
        stop: AtomicBoolean,
        onData: () -> Unit,
    ) {
        try {
            fetchBlockRangeOnce(source, raf, start, end, total, ctx, stop, useSystemProxy = true, connectMs = 5_000, readMs = 8_000, onData = onData)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            if (!ctx.isActive) throw CancellationException()
            if (stop.get() || !isTransportFailure(e)) throw e
            try {
                fetchBlockRangeOnce(source, raf, start, end, total, ctx, stop, useSystemProxy = false, connectMs = 3_000, readMs = 5_000, onData = onData)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e2: Exception) {
                throw e
            }
        }
    }

    private fun isTransportFailure(e: IOException): Boolean =
        e is SocketTimeoutException || e is UnknownHostException || e is ConnectException ||
            e is NoRouteToHostException || e is SocketException

    private fun fetchBlockRangeOnce(
        source: UpdateSource,
        raf: RandomAccessFile,
        start: Long,
        end: Long,
        total: Long,
        ctx: CoroutineContext,
        stop: AtomicBoolean,
        useSystemProxy: Boolean,
        connectMs: Int,
        readMs: Int,
        onData: () -> Unit,
    ) {
        val conn = openHttpConnection(source.url, connectMs, readMs, useSystemProxy)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Range", "bytes=$start-$end")
        activeConnections.add(conn)
        try {
            val code = conn.responseCode
            if (isHtmlContentType(conn.contentType)) throw IOException("线路返回了网页而不是安装包")
            if (code == 200) throw IOException("线路不支持分段下载")
            if (code != 206) throw IOException("HTTP $code")
            val cr = parseContentRange(conn.getHeaderField("Content-Range"))
                ?: throw IOException("线路未返回分段范围")
            if (cr.start != start || cr.end != end) throw IOException("线路返回的分段范围不一致")
            if (cr.total != null && cr.total != total) throw IOException("线路返回的文件大小不一致")
            val want = end - start + 1L
            raf.seek(start)
            var written = 0L
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (written < want) {
                    if (!ctx.isActive) throw CancellationException()
                    if (stop.get()) throw IOException("已停止")
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), want - written).toInt())
                    if (n < 0) throw IOException("连接提前断开")
                    if (n == 0) continue
                    raf.write(buf, 0, n)
                    written += n
                    onData()
                }
            }
        } finally {
            activeConnections.remove(conn)
            runCatching { conn.disconnect() }
        }
    }

    /* ============================ 单连接兜底（未知大小） ============================ */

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
        activeConnections.add(conn)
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
            activeConnections.remove(conn)
            runCatching { conn.disconnect() }
        }
    }

    /* ============================ 工具 ============================ */

    private fun updatesDir(): File = File(app.filesDir, "updates").apply { mkdirs() }

    private fun maskFileFor(part: File): File = File(part.parentFile, part.name + ".mask")

    private fun deletePartial(part: File) {
        runCatching { part.delete() }
        runCatching { maskFileFor(part).delete() }
    }

    /** 真实已下载字节数：新版并行下载按 `.part.mask` 位图统计，旧版顺序 `.part` 兼容按连续块估算。 */
    private fun resumeDownloadedBytes(part: File, total: Long): Long {
        if (!part.exists()) return 0L
        val partLen = part.length()
        if (total <= 0L) return partLen.coerceAtLeast(0L)
        val maskFile = maskFileFor(part)
        val maskBytes = if (maskFile.isFile && maskFile.length().toInt() == parallelBlockCount(total)) {
            runCatching { maskFile.readBytes() }.getOrNull()
        } else null
        return completedBytesOf(completedBlocksForResume(partLen, total, maskBytes), total)
    }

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
