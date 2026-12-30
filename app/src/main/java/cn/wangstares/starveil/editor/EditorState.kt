package cn.wangstares.starveil.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.core.ZoomSession
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.core.timelineStarts
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Marker
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.ScenePreset
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.ZoomStyle
import kotlin.math.max
import kotlin.math.min

/** 源时间 → 成片时间（取第一个包含该源时间的片段）。 */
fun sourceToTimeline(segments: List<Segment>, srcT: Double): Double? {
    var acc = 0.0
    for (s in segments) {
        val len = max(0.0, s.end - s.start)
        if (len <= 0.0) continue
        if (srcT in s.start..s.end) return acc + (srcT - s.start)
        acc += len
    }
    return null
}

/**
 * 剪辑台的单一状态源：工程、播放头、选择、撤销重做栈与全部非破坏性编辑操作。
 */
class EditorState(val store: ProjectStore, initial: Project) {
    var project by mutableStateOf(initial)
        private set
    var t by mutableStateOf(0.0)
    var playing by mutableStateOf(false)
    var saved by mutableStateOf(true)
    var selectedSegmentId by mutableStateOf<String?>(initial.segments.firstOrNull()?.id)
    var selectedCaptionId by mutableStateOf<String?>(null)
    var historyVersion by mutableStateOf(0)
        private set

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()

    val duration: Double get() = timelineDuration(project)
    val canUndo: Boolean get() = historyVersion >= 0 && undoStack.isNotEmpty()
    val canRedo: Boolean get() = historyVersion >= 0 && redoStack.isNotEmpty()

    fun mutate(block: (Project) -> Project) {
        val prev = project
        val next = block(prev)
        if (next == prev) return
        undoStack.addLast(prev)
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        playing = false
        project = next
        t = t.coerceIn(0.0, duration)
        saved = false
        historyVersion++
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(project)
        playing = false
        project = prev
        t = t.coerceIn(0.0, duration)
        sanitizeSelection()
        saved = false
        historyVersion++
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(project)
        playing = false
        project = next
        t = t.coerceIn(0.0, duration)
        sanitizeSelection()
        saved = false
        historyVersion++
    }

    /** 撤销 / 重做后，选中的片段或字幕可能已不存在，这里把选择修回合法值。 */
    private fun sanitizeSelection() {
        if (project.segments.none { it.id == selectedSegmentId }) {
            selectedSegmentId = project.segments.firstOrNull()?.id
        }
        if (selectedCaptionId != null && project.captions.none { it.id == selectedCaptionId }) {
            selectedCaptionId = null
        }
    }

    fun markSaved() {
        saved = true
    }

    fun seekTo(time: Double) {
        t = time.coerceIn(0.0, duration)
    }

    fun togglePlay() {
        if (duration <= 0.0) return
        if (!playing && t >= duration - 0.03) t = 0.0
        playing = !playing
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == project.name) return
        mutate { it.copy(name = trimmed) }
    }

    /* ------------------------------ 片段 ------------------------------ */

    fun splitAtPlayhead() {
        val hit = timelineToSource(project.segments, t) ?: return
        val idx = hit.index
        val seg = project.segments[idx]
        if (hit.sourceT - seg.start < 0.12 || seg.end - hit.sourceT < 0.12) return
        mutate { p ->
            val segs = p.segments.toMutableList()
            segs[idx] = seg.copy(end = hit.sourceT)
            val second = Segment(Ids.new("seg"), hit.sourceT, seg.end)
            segs.add(idx + 1, second)
            p.copy(segments = segs)
        }
        selectedSegmentId = project.segments.getOrNull(idx + 1)?.id
    }

    fun deleteSelectedSegment() {
        if (project.segments.size <= 1) return
        val id = selectedSegmentId ?: return
        mutate { p -> p.copy(segments = p.segments.filter { it.id != id }) }
        selectedSegmentId = project.segments.firstOrNull()?.id
    }

    /** 把选中片段左 / 右边缘修剪到播放头。 */
    fun trimSelected(edge: String) {
        val id = selectedSegmentId ?: return
        val idx = project.segments.indexOfFirst { it.id == id }
        if (idx < 0) return
        val starts = timelineStarts(project.segments)
        val seg = project.segments[idx]
        val local = clamp(t - starts[idx], 0.0, seg.end - seg.start)
        mutate { p ->
            val segs = p.segments.toMutableList()
            if (edge == "left") {
                val nu = seg.start + local
                if (seg.end - nu >= 0.2 && local >= 0.05) segs[idx] = seg.copy(start = nu)
            } else {
                val nu = seg.start + local
                if (nu - seg.start >= 0.2) segs[idx] = seg.copy(end = nu)
            }
            p.copy(segments = segs)
        }
    }

    /* ------------------------------ 字幕 ------------------------------ */

    fun addCaptionAtPlayhead(): Caption {
        val total = duration
        val start = t.coerceIn(0.0, max(0.0, total - 0.4))
        // 默认长 2.4 秒，且不越过成片结尾；成片过短时保底 0.2 秒
        val end = min(start + 2.4, max(start + 0.2, total))
        val cap = Caption(Ids.new("cap"), start, end, "双击编辑字幕")
        mutate { p -> p.copy(captions = (p.captions + cap).sortedBy { it.start }) }
        selectedCaptionId = cap.id
        return cap
    }

    fun updateCaption(c: Caption) {
        mutate { p -> p.copy(captions = p.captions.map { if (it.id == c.id) c else it }.sortedBy { it.start }) }
    }

    fun deleteCaption(id: String) {
        mutate { p -> p.copy(captions = p.captions.filter { it.id != id }) }
        if (selectedCaptionId == id) selectedCaptionId = null
    }

    fun replaceCaptions(list: List<Caption>) {
        mutate { p -> p.copy(captions = list) }
    }

    /* ------------------------------ 标记与点击 ------------------------------ */

    fun addMarker() {
        if (duration <= 0.0) return
        mutate { p -> p.copy(markers = (p.markers + Marker(Ids.new("mrk"), t)).sortedBy { it.t }) }
    }

    fun deleteMarker(id: String) {
        mutate { p -> p.copy(markers = p.markers.filter { it.id != id }) }
    }

    fun toggleClick(id: String) {
        mutate { p -> p.copy(clicks = p.clicks.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }) }
    }

    fun deleteClick(id: String) {
        mutate { p -> p.copy(clicks = p.clicks.filter { it.id != id }) }
    }

    /* ------------------------------ 场景与运镜 ------------------------------ */

    fun updateScene(block: (Scene) -> Scene) {
        mutate { p -> p.copy(scene = block(p.scene)) }
    }

    fun applyPreset(preset: ScenePreset) {
        // 预设只切换画布风格，不覆盖当前工程已选的背景图片与调色参数
        mutate { p ->
            p.copy(
                scene = preset.scene.copy(
                    bgImage = p.scene.bgImage,
                    filterId = p.scene.filterId,
                    brightness = p.scene.brightness,
                    contrast = p.scene.contrast,
                    saturation = p.scene.saturation,
                    hue = p.scene.hue,
                    flipH = p.scene.flipH,
                    flipV = p.scene.flipV,
                )
            )
        }
    }

    fun updateZoom(block: (ZoomStyle) -> ZoomStyle) {
        mutate { p -> p.copy(zoom = block(p.zoom)) }
    }

    /* ------------------------------ 拖动修剪（连续手势，只记一步撤销） ------------------------------ */

    private var gestureBase: Project? = null

    /** 手指按下、开始拖动片段边缘时调用：记下起点，拖动过程不压撤销栈。 */
    fun beginGestureEdit() {
        if (gestureBase == null) gestureBase = project
    }

    /** 拖动过程中的实时修改：不写撤销栈、不打断手感。 */
    fun gestureEdit(block: (Project) -> Project) {
        val next = block(project)
        if (next == project) return
        playing = false
        project = next
        t = t.coerceIn(0.0, duration)
        saved = false
    }

    /** 松手：把整段拖动合并成一步撤销。 */
    fun endGestureEdit() {
        val base = gestureBase ?: return
        gestureBase = null
        if (project != base) {
            undoStack.addLast(base)
            if (undoStack.size > 60) undoStack.removeFirst()
            redoStack.clear()
            historyVersion++
        }
    }

    fun cancelGestureEdit() {
        val base = gestureBase ?: return
        gestureBase = null
        project = base
        t = t.coerceIn(0.0, duration)
    }

    /* ------------------------------ 剪映式聚焦点 / 跳转 ------------------------------ */

    /** 在当前播放头对应的源画面位置落一个聚焦点（手动缩放点）。 */
    fun addZoomPointAtPlayhead(x: Double = 0.5, y: Double = 0.5): Boolean {
        val hit = timelineToSource(project.segments, t) ?: return false
        val c = ClickEvent(
            id = Ids.new("clk"),
            t = hit.sourceT.coerceAtLeast(0.0),
            x = x.coerceIn(0.02, 0.98),
            y = y.coerceIn(0.02, 0.98),
            enabled = true,
        )
        mutate { p -> p.copy(clicks = (p.clicks + c).sortedBy { it.t }) }
        return true
    }

    /** 删除一次完整的运镜（合并后的所有点击）。 */
    fun deleteZoomSession(session: ZoomSession) {
        val ids = session.clicks.map { it.id }.toSet()
        if (ids.isEmpty()) return
        mutate { p -> p.copy(clicks = p.clicks.filter { it.id !in ids }) }
    }

    /** 不打断选择地跳转到某个成片时刻。 */
    fun jumpTo(time: Double) {
        playing = false
        seekTo(time)
    }

    /** 跳到某个源时间（第一个包含它的片段）。 */
    fun jumpToSource(srcT: Double) {
        val tl = sourceToTimeline(project.segments, srcT) ?: return
        jumpTo(tl)
    }
}