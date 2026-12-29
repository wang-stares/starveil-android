package cn.wangstares.starveil.record

import android.os.SystemClock
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Marker
import kotlinx.coroutines.flow.MutableStateFlow

data class RecordConfig(
    val name: String,
    val fps: Int,
    val mic: Boolean,
    val clicks: Boolean,
)

/**
 * 录制会话的共享状态：前台服务写画面，UI 读计时；触控观察服务写点击。
 */
object RecorderController {
    val recording = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val clickCount = MutableStateFlow(0)
    val markerCount = MutableStateFlow(0)

    /** 录制结束并成功生成工程后发出的工程 ID，UI 收到后跳转剪辑台。 */
    val completedProject = MutableStateFlow<String?>(null)

    /** 录制/保存过程中的错误提示。 */
    val errorMessage = MutableStateFlow<String?>(null)

    @Volatile var config: RecordConfig? = null
        private set

    @Volatile var projectId: String = ""
        private set

    @Volatile var regionW: Int = 1
        private set

    @Volatile var regionH: Int = 1
        private set

    private var startedElapsed: Long = 0L
    private var pauseAccumMs: Long = 0L
    private var pauseStartedElapsed: Long = 0L

    private val clicks = ArrayList<ClickEvent>()
    private val markers = ArrayList<Marker>()

    @Synchronized
    fun startSession(id: String, cfg: RecordConfig, width: Int, height: Int) {
        clicks.clear()
        markers.clear()
        projectId = id
        config = cfg
        regionW = width.coerceAtLeast(1)
        regionH = height.coerceAtLeast(1)
        startedElapsed = SystemClock.elapsedRealtime()
        pauseAccumMs = 0L
        pauseStartedElapsed = 0L
        clickCount.value = 0
        markerCount.value = 0
        completedProject.value = null
        errorMessage.value = null
        paused.value = false
        recording.value = true
    }

    fun elapsedMs(): Long {
        val start = startedElapsed
        if (start == 0L || !recording.value) return 0L
        val now = SystemClock.elapsedRealtime()
        val pause = pauseAccumMs + if (paused.value) (now - pauseStartedElapsed) else 0L
        return (now - start - pause).coerceAtLeast(0L)
    }

    fun activeT(): Double = elapsedMs() / 1000.0

    /** 归一化坐标的点击（0..1 屏幕坐标）。 */
    @Synchronized
    fun addClick(x: Double, y: Double, button: String = "left") {
        val cfg = config ?: return
        if (!recording.value || paused.value || !cfg.clicks) return
        val nx = (x / regionW).coerceIn(0.0, 1.0)
        val ny = (y / regionH).coerceIn(0.0, 1.0)
        clicks.add(ClickEvent(id = Ids.new("clk"), t = activeT(), x = nx, y = ny, button = button, enabled = true))
        clickCount.value = clicks.size
    }

    @Synchronized
    fun addMarker() {
        if (!recording.value) return
        markers.add(Marker(id = Ids.new("mrk"), t = activeT(), label = null))
        markerCount.value = markers.size
    }

    @Synchronized
    fun setPaused(p: Boolean) {
        if (p == paused.value || !recording.value) return
        if (p) {
            pauseStartedElapsed = SystemClock.elapsedRealtime()
        } else {
            pauseAccumMs += SystemClock.elapsedRealtime() - pauseStartedElapsed
        }
        paused.value = p
    }

    /** 结束会话，返回 (时长秒, 点击, 标记, 配置)。 */
    @Synchronized
    fun finishSession(): FinishSnapshot {
        val duration = elapsedMs() / 1000.0
        val snap = FinishSnapshot(
            duration = duration,
            clicks = clicks.toList().filter { it.t <= duration + 0.05 },
            markers = markers.toList().filter { it.t <= duration + 0.05 },
            config = config ?: RecordConfig("星幕录制", 30, true, true),
            projectId = projectId,
            width = regionW,
            height = regionH,
        )
        recording.value = false
        paused.value = false
        startedElapsed = 0L
        pauseAccumMs = 0L
        return snap
    }

    @Synchronized
    fun abortSession() {
        clicks.clear()
        markers.clear()
        recording.value = false
        paused.value = false
        startedElapsed = 0L
        pauseAccumMs = 0L
    }

    data class FinishSnapshot(
        val duration: Double,
        val clicks: List<ClickEvent>,
        val markers: List<Marker>,
        val config: RecordConfig,
        val projectId: String,
        val width: Int,
        val height: Int,
    )
}
