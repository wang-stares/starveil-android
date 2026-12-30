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
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.CoroutineContext

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, PROBING, DOWNLOADING, VERIFYING, READY, ERROR }

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: ReleaseInfo? = null,
    val probes: List<SourceProbe> = emptyList(),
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
 * - 自动检查（启动时，30 分钟内不重复）与手动检查
 * - 并发测速所有下载源，按速度选择最快线路下载
 * - 支持断点续传、取消、失败自动切换下一个下载源、大小与 SHA-256 校验
 * - 下载完成后通过 FileProvider 拉起系统安装器（首次需授予「安装未知应用」）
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
        if (!file.isFile || file.length() <= 0L) {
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

    /** 启动时调用：自动检查更新（30 分钟内不重复请求 GitHub API）。 */
    fun autoCheckOnLaunch() {
        val st = _state.value
        if (!st.autoCheck) return
        if (st.phase == UpdatePhase.READY) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_AUTO_CHECK, 0L) < AUTO_CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK, now).apply()
        check(manual = false)
    }

    fun check(manual: Boolean) {
        val st = _state.value
        if (manual) _state.update { it.copy(dialogOpen = true) }
        val busy = st.phase == UpdatePhase.CHECKING || st.phase == UpdatePhase.PROBING ||
            st.phase == UpdatePhase.DOWNLOADING || st.phase == UpdatePhase.VERIFYING
        if (busy) return
        if (st.phase == UpdatePhase.READY) return

        val launched = scope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.CHECKING,
                    error = null,
                    probes = emptyList(),
                    downloaded = 0,
                    total = 0,
                    speedBps = 0,
                    activeSourceId = null,
                    cancelling = false,
                )
            }
            try {
                val info = fetchLatest()
                if (!info.available) {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.UP_TO_DATE,
                            info = info,
                            probes = emptyList(),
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
                            probes = emptyList(),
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
                        probes = emptyList(),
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
                if (manual || current.dialogOpen) {
                    _state.update { it.copy(phase = UpdatePhase.ERROR, error = msg, cancelling = false) }
                } else {
                    _state.update {
                        it.copy(
                            phase = if (it.phase == UpdatePhase.READY) UpdatePhase.READY else UpdatePhase.IDLE,
                            error = null,
                            cancelling = false,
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
        if (st.phase == UpdatePhase.PROBING || st.phase == UpdatePhase.DOWNLOADING ||
            st.phase == UpdatePhase.VERIFYING || st.phase == UpdatePhase.READY ||
            st.phase == UpdatePhase.CHECKING
        ) return
        val info = st.info
        if (info?.available != true || info.asset == null) {
            check(manual = true)
            return
        }
        // 用户手动点「立即下载 / 重新下载」时解除此前对该版本的取消抑制。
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
                    it.copy(phase = UpdatePhase.ERROR, error = friendlyError(e), cancelling = false)
                }
            }
        }
        job = launched
        launched.invokeOnCompletion { if (job === launched) job = null }
    }

    fun cancelDownload() {
        val st = _state.value
        if (st.phase != UpdatePhase.PROBING && st.phase != UpdatePhase.DOWNLOADING && st.phase != UpdatePhase.VERIFYING) return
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

    private fun fetchLatest(): ReleaseInfo {
        val conn = (URL(UPDATE_API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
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
        if (!file.isFile || file.length() <= 0L) return null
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

    /* ============================ 测速与下载 ============================ */

    private fun probeSource(source: UpdateSource): SourceProbe {
        val start = System.nanoTime()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(source.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 5_000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Range", "bytes=0-${UPDATE_PROBE_BYTES - 1}")
            }
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                return SourceProbe(source.id, source.label, source.url, false, 0L, 0L, "HTTP $code")
            }
            val latencyMs = (System.nanoTime() - start) / 1_000_000L
            var total = 0L
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (total < UPDATE_PROBE_BYTES) {
                    if (Thread.currentThread().isInterrupted) break
                    val want = minOf(buf.size.toLong(), UPDATE_PROBE_BYTES - total).toInt()
                    val n = input.read(buf, 0, want)
                    if (n < 0) break
                    total += n
                }
            }
            if (total <= 0L) {
                return SourceProbe(source.id, source.label, source.url, false, latencyMs, 0L, "未返回数据")
            }
            val elapsed = ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(0.001)
            val speed = (total / elapsed).toLong()
            return SourceProbe(source.id, source.label, source.url, true, latencyMs, speed, null)
        } catch (e: Exception) {
            return SourceProbe(source.id, source.label, source.url, false, 0L, 0L, friendlyError(e))
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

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
        try {
            _state.update {
                it.copy(
                    phase = UpdatePhase.PROBING,
                    error = null,
                    probes = emptyList(),
                    activeSourceId = null,
                    downloaded = 0,
                    total = asset.size,
                    speedBps = 0,
                    cancelling = false,
                )
            }

            val probes = coroutineScope {
                info.sources.map { src ->
                    async(Dispatchers.IO) {
                        val result = probeSource(src)
                        if (isActive) {
                            _state.update { st -> st.copy(probes = rankProbes(st.probes + result)) }
                        }
                        result
                    }
                }.awaitAll()
            }.let { rankProbes(it) }
            _state.update { it.copy(probes = probes) }

            val usable = probes.filter { it.ok }.mapNotNull { p ->
                info.sources.firstOrNull { it.id == p.id }?.let { p to it }
            }
            if (usable.isEmpty()) {
                _state.update { it.copy(phase = UpdatePhase.ERROR, error = "所有下载源都不可用，请检查网络后重试") }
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
            var offset = if (part.exists()) part.length() else 0L
            if (asset.size > 0 && offset > asset.size) {
                part.delete()
                offset = 0L
            }
            _state.update {
                it.copy(
                    phase = UpdatePhase.DOWNLOADING,
                    downloaded = offset,
                    total = asset.size,
                    speedBps = 0,
                    activeSourceId = usable.first().second.id,
                    cancelling = false,
                )
            }

            val ctx = kotlin.coroutines.coroutineContext
            var lastError = "下载失败"
            var success = false
            for ((_, source) in usable) {
                if (asset.size > 0 && offset == asset.size) {
                    success = true
                    break
                }
                try {
                    _state.update { it.copy(activeSourceId = source.id, speedBps = 0L) }
                    offset = downloadFromSource(source, part, offset, asset.size, ctx) { downloaded, speed ->
                        _state.update { it.copy(downloaded = downloaded, speedBps = speed) }
                    }
                    val have = if (part.exists()) part.length() else 0L
                    if (asset.size > 0 && have != asset.size) {
                        if (have > asset.size) {
                            part.delete()
                            offset = 0L
                        } else {
                            offset = have
                        }
                        lastError = "${source.label} 返回的文件不完整"
                        continue
                    }
                    offset = have
                    success = true
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (ctx[Job]?.isActive == false) throw CancellationException()
                    lastError = "${source.label}：${friendlyError(e)}"
                    offset = if (part.exists()) part.length() else 0L
                    if (asset.size > 0 && offset > asset.size) {
                        part.delete()
                        offset = 0L
                    }
                }
            }

            if (!success) {
                _state.update {
                    it.copy(
                        phase = UpdatePhase.ERROR,
                        error = "下载失败：$lastError",
                        activeSourceId = null,
                        speedBps = 0L,
                        cancelling = false,
                    )
                }
                return
            }

            _state.update {
                it.copy(
                    phase = UpdatePhase.VERIFYING,
                    activeSourceId = null,
                    speedBps = 0L,
                    downloaded = offset,
                    total = asset.size,
                )
            }
            val actualSize = part.length()
            if (asset.size > 0 && actualSize != asset.size) {
                part.delete()
                _state.update {
                    it.copy(phase = UpdatePhase.ERROR, error = "安装包大小校验失败，请重新下载", cancelling = false)
                }
                return
            }
            if (asset.sha256 != null) {
                val actual = withContext(Dispatchers.IO) { sha256Hex(part) }
                if (!actual.equals(asset.sha256, ignoreCase = true)) {
                    part.delete()
                    _state.update {
                        it.copy(phase = UpdatePhase.ERROR, error = "安装包完整性校验失败，已丢弃损坏文件", cancelling = false)
                    }
                    return
                }
            }
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) {
                part.delete()
                _state.update {
                    it.copy(phase = UpdatePhase.ERROR, error = "无法保存安装包，请检查存储空间", cancelling = false)
                }
                return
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
                updatesDir().listFiles()?.filter { it.name.endsWith(".part") }?.forEach { runCatching { it.delete() } }
                _state.update {
                    it.copy(
                        phase = if (it.info?.available == true) UpdatePhase.AVAILABLE else UpdatePhase.IDLE,
                        cancelling = false,
                        activeSourceId = null,
                        speedBps = 0L,
                        downloaded = 0L,
                        total = it.info?.asset?.size ?: 0L,
                        error = null,
                    )
                }
            }
        }
    }

    private fun downloadFromSource(
        source: UpdateSource,
        part: File,
        initialOffset: Long,
        expectedSize: Long,
        ctx: CoroutineContext,
        onProgress: (Long, Long) -> Unit,
    ): Long {
        var offset = initialOffset
        val conn = (URL(source.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 8_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "StarVeil-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "*/*")
            if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
        }
        activeConnection = conn
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                if (code == 416 && expectedSize > 0L && offset == expectedSize) return offset
                throw IOException("HTTP $code")
            }
            if (ctx[Job]?.isActive == false) throw CancellationException()
            if (code == 200 && offset > 0L) {
                offset = 0L
                part.delete()
            }
            RandomAccessFile(part, "rw").use { raf ->
                raf.setLength(offset)
                raf.seek(offset)
                conn.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    val effortStart = System.nanoTime()
                    val startOffset = offset
                    var lastEmit = 0L
                    while (true) {
                        if (ctx[Job]?.isActive == false) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        raf.write(buf, 0, n)
                        offset += n
                        val now = System.nanoTime()
                        if (now - lastEmit >= 120_000_000L) {
                            val elapsed = ((now - effortStart) / 1_000_000_000.0).coerceAtLeast(0.001)
                            onProgress(offset, ((offset - startOffset) / elapsed).toLong())
                            lastEmit = now
                        }
                    }
                    val elapsed = ((System.nanoTime() - effortStart) / 1_000_000_000.0).coerceAtLeast(0.001)
                    onProgress(offset, ((offset - startOffset) / elapsed).toLong())
                }
            }
            return offset
        } catch (e: IOException) {
            if (ctx[Job]?.isActive == false) throw CancellationException()
            throw e
        } finally {
            if (activeConnection === conn) activeConnection = null
            runCatching { conn.disconnect() }
        }
    }

    /* ============================ 工具 ============================ */

    private fun updatesDir(): File = File(app.filesDir, "updates").apply { mkdirs() }

    private fun apkName(version: String): String = "StarVeil-v$version.apk"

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

    private fun friendlyError(e: Exception): String = when (e) {
        is IllegalStateException -> e.message ?: "更新失败"
        is IllegalArgumentException -> e.message ?: "更新参数无效"
        is java.net.SocketTimeoutException -> "连接超时，请检查网络后重试"
        is java.net.UnknownHostException -> "无法连接服务器，请检查网络后重试"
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
    }
}