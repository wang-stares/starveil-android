package cn.wangstares.starveil.record

import cn.wangstares.starveil.core.clampFps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.widget.Toast
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import cn.wangstares.starveil.MainActivity
import cn.wangstares.starveil.R
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.StarJson
import cn.wangstares.starveil.model.ZoomStyle
import java.io.File

/**
 * 通过 MediaProjection + MediaRecorder 录制屏幕与麦克风。
 * 启动顺序遵循 Android 14+ 要求：先以 mediaProjection 类型进入前台，再获取 MediaProjection 并注册回调，最后创建 VirtualDisplay。
 */
class ScreenRecordService : Service() {

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recordingStarted = false
    private var stopping = false
    private var outputFile: File? = null
    private var projectDir: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL_ID, "星幕录制", NotificationManager.IMPORTANCE_LOW).apply {
            description = "录制期间常驻通知，点按返回星幕"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording(finish = true)
            ACTION_CANCEL -> stopRecording(finish = false)
            ACTION_START -> startRecording(intent)
            ACTION_PAUSE -> pauseOrResume(true)
            ACTION_RESUME -> pauseOrResume(false)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (RecorderController.recording.value && !stopping) {
            // 服务被系统回收：尽力收尾
            stopRecording(finish = true)
        }
        super.onDestroy()
    }

    private fun pauseOrResume(pause: Boolean) {
        if (!recordingStarted || !RecorderController.recording.value) return
        if (pause == RecorderController.paused.value) return
        try {
            if (pause) recorder?.pause() else recorder?.resume()
        } catch (_: Exception) {
            return
        }
        RecorderController.setPaused(pause)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_star)
            .setContentTitle("星幕正在录制")
            .setContentText("点按返回星幕，查看计时并结束录制")
            .setContentIntent(open)
            .addAction(0, "结束录制", stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun fail(message: String) {
        RecorderController.errorMessage.value = message
        RecorderController.abortSession()
        cleanupMedia()
        runCatching { projectDir?.deleteRecursively() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startRecording(intent: Intent) {
        if (RecorderController.recording.value) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (data == null) {
            fail("没有收到系统录屏授权，请重试")
            return
        }
        var cfg = RecordConfig(
            name = intent.getStringExtra(EXTRA_NAME)?.trim().orEmpty().ifEmpty { "星幕录制" },
            fps = clampFps(intent.getIntExtra(EXTRA_FPS, 30)),
            mic = intent.getBooleanExtra(EXTRA_MIC, true),
            clicks = intent.getBooleanExtra(EXTRA_CLICKS, true),
        )

        // 1. 先进入前台（Android 14+ 要求先以 mediaProjection 类型启动前台服务）
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        try {
            val metrics = realDisplayMetrics()
            val width = (metrics.widthPixels / 2) * 2
            val height = (metrics.heightPixels / 2) * 2
            val dpi = metrics.densityDpi

            val id = Ids.new("prj")
            val dir = File(File(filesDir, "projects"), id).apply { mkdirs() }
            val file = File(dir, "source.mp4")
            projectDir = dir
            outputFile = file

            // 2. 获取 MediaProjection 并注册回调
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(resultCode, data) ?: throw IllegalStateException("系统未授予录屏权限")
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    if (RecorderController.recording.value && !stopping) stopRecording(finish = true)
                }
            }, Handler(Looper.getMainLooper()))
            projection = mp

            // 3. 配置 MediaRecorder：高帧率受屏幕刷新率与硬件编码器限制，
            // 请求 185/240 等帧率失败时自动逐级回退到设备真正能录的最高帧率（240→180→165→144→120→90→60→30）。
            val requestedFps = cfg.fps
            val attempts = (listOf(requestedFps, 180, 165, 144, 120, 90, 60, 30).filter { it <= requestedFps }).distinct()
            var rec: MediaRecorder? = null
            var lastError: Exception? = null
            for (tryFps in attempts) {
                var candidate: MediaRecorder? = null
                try {
                    candidate = buildRecorder(file, width, height, cfg.mic, tryFps)
                    candidate.prepare()
                    rec = candidate
                    cfg = cfg.copy(fps = tryFps)
                    break
                } catch (e: Exception) {
                    lastError = e
                    runCatching { candidate?.reset() }
                    runCatching { candidate?.release() }
                }
            }
            if (rec == null) {
                throw lastError ?: IllegalStateException("设备没有可用的录屏编码器")
            }
            if (cfg.fps != requestedFps) {
                Toast.makeText(
                    this,
                    "此设备/屏幕不支持 ${requestedFps} fps 录制，已自动改用 ${cfg.fps} fps",
                    Toast.LENGTH_LONG,
                ).show()
            }
            recorder = rec

            // 4. 创建 VirtualDisplay 并开始录制
            virtualDisplay = mp.createVirtualDisplay(
                "StarVeilDisplay", width, height, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null
            )
            rec.start()
            recordingStarted = true
            RecorderController.startSession(id, cfg, width, height)
        } catch (e: Exception) {
            fail("无法开始录制：${e.message ?: e.javaClass.simpleName}。部分机型禁止录屏或开启了隐私限制，请重试。")
        }
    }

    private fun stopRecording(finish: Boolean) {
        if (stopping) return
        stopping = true
        val wasRecording = RecorderController.recording.value
        var stopFailed = false
        if (recordingStarted) {
            try {
                recorder?.stop()
            } catch (e: RuntimeException) {
                // 录制时间过短或没有有效画面时 MediaRecorder 会抛异常
                stopFailed = true
            }
        }
        val snap = if (wasRecording) RecorderController.finishSession() else null
        cleanupMedia()

        if (!finish || snap == null) {
            runCatching { projectDir?.deleteRecursively() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val file = outputFile
        val dir = projectDir
        if (stopFailed || file == null || dir == null || !file.isFile || file.length() < 1024 || snap.duration < 0.15) {
            runCatching { dir?.deleteRecursively() }
            RecorderController.errorMessage.value = "录制时间太短或没有捕获到画面，本次录制已丢弃。"
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        try {
            val duration = ((snap.duration * 1000).toLong() / 1000.0).coerceAtLeast(0.1)
            val now = Ids.nowIso()
            val project = Project(
                id = snap.projectId,
                name = snap.config.name,
                createdAt = now,
                updatedAt = now,
                asset = Asset(
                    file = file.name,
                    width = snap.width,
                    height = snap.height,
                    duration = duration,
                    fps = snap.config.fps.toDouble(),
                    hasAudio = snap.config.mic,
                ),
                clicks = snap.clicks,
                segments = listOf(Segment(Ids.new("seg"), 0.0, duration)),
                markers = snap.markers,
                scene = Scene(),
                zoom = ZoomStyle(),
            )
            File(dir, "project.json").writeText(StarJson.encodeToString(Project.serializer(), project))
            RecorderController.completedProject.value = project.id
        } catch (e: Exception) {
            runCatching { dir.deleteRecursively() }
            RecorderController.errorMessage.value = "保存录制工程失败：${e.message ?: "未知错误"}"
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun cleanupMedia() {
        recordingStarted = false
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { projection?.stop() }
        projection = null
        stopping = false
        if (!RecorderController.recording.value) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun realDisplayMetrics(): DisplayMetrics {
        val dm = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.maximumWindowMetrics.bounds
            dm.widthPixels = bounds.width()
            dm.heightPixels = bounds.height()
            dm.densityDpi = resources.configuration.densityDpi
        } else {
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        }
        return dm
    }

    private fun buildRecorder(file: File, width: Int, height: Int, mic: Boolean, fps: Int): MediaRecorder {
        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()
        try {
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            if (mic) {
                rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(width, height)
            rec.setVideoFrameRate(fps)
            rec.setVideoEncodingBitRate(bitrateFor(width, height, fps))
            rec.setOutputFile(file.absolutePath)
            if (mic) {
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioSamplingRate(48000)
                rec.setAudioEncodingBitRate(128000)
                rec.setAudioChannels(1)
            }
            return rec
        } catch (e: Exception) {
            runCatching { rec.release() }
            throw e
        }
    }

    private fun bitrateFor(w: Int, h: Int, fps: Int): Int {
        val raw = (w.toLong() * h.toLong() * fps * 0.14).toLong()
        return raw.coerceIn(3_000_000L, 40_000_000L).toInt()
    }

    companion object {
        const val ACTION_START = "cn.wangstares.starveil.action.START_RECORD"
        const val ACTION_STOP = "cn.wangstares.starveil.action.STOP_RECORD"
        const val ACTION_CANCEL = "cn.wangstares.starveil.action.CANCEL_RECORD"
        const val ACTION_PAUSE = "cn.wangstares.starveil.action.PAUSE_RECORD"
        const val ACTION_RESUME = "cn.wangstares.starveil.action.RESUME_RECORD"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_NAME = "name"
        const val EXTRA_FPS = "fps"
        const val EXTRA_MIC = "mic"
        const val EXTRA_CLICKS = "clicks"
        private const val CHANNEL_ID = "starveil_record"
        private const val NOTIF_ID = 1001

        fun stopIntent(context: Context, cancel: Boolean = false): Intent =
            Intent(context, ScreenRecordService::class.java).setAction(if (cancel) ACTION_CANCEL else ACTION_STOP)

        fun pauseResumeIntent(context: Context, pause: Boolean): Intent =
            Intent(context, ScreenRecordService::class.java).setAction(if (pause) ACTION_PAUSE else ACTION_RESUME)
    }
}