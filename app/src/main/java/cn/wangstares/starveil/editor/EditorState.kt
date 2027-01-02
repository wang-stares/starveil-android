package cn.wangstares.starveil.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.core.ZoomSession
import cn.wangstares.starveil.core.appendAssetToProject
import cn.wangstares.starveil.core.assetDuration
import cn.wangstares.starveil.core.buildTimelineLayout
import cn.wangstares.starveil.core.duplicateStartAfter
import cn.wangstares.starveil.core.replaceCaptionText as replaceCaptionTextCore
import cn.wangstares.starveil.core.shiftCaptions as shiftCaptionsCore
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.buildTitleFromPreset
import cn.wangstares.starveil.core.sanitizeTitle
import cn.wangstares.starveil.core.clipSpeed
import cn.wangstares.starveil.core.defaultAnimation
import cn.wangstares.starveil.core.defaultTransition
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.core.timelineHits
import cn.wangstares.starveil.core.timelineStarts
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.model.CropRect
import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Marker
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.ScenePreset
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.TitleLayer
import cn.wangstares.starveil.model.ZoomStyle
import kotlin.math.max
import kotlin.math.min

/** 源时间 → 成片时间（指定素材里第一个包含该源时间的片段，考虑变速与转场重叠）。 */
fun sourceToTimeline(segments: List<Segment>, srcT: Double, assetIndex: Int = 0): Double? {
    val layout = buildTimelineLayout(segments)
    for (sp in layout.spans) {
        val s = segments.getOrNull(sp.index) ?: continue
        if (s.assetIndex != assetIndex) continue
        if (srcT >= s.start && srcT <= s.end) return sp.start + (srcT - s.start) / sp.speed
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
    var selectedTitleId by mutableStateOf<String?>(null)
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
        if (selectedTitleId != null && project.titles.none { it.id == selectedTitleId }) {
            selectedTitleId = null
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
        val th = timelineHits(project.segments, t)
        if (th.transition != null) return
        val hit = th.hits.lastOrNull() ?: return
        val idx = hit.index
        val seg = project.segments[idx]
        val margin = 0.12
        if (hit.sourceT - seg.start < margin || seg.end - hit.sourceT < margin) return
        val newId = Ids.new("seg")
        mutate { p ->
            val segs = p.segments.toMutableList()
            segs[idx] = seg.copy(end = hit.sourceT, exit = defaultAnimation("none"))
            val second = seg.copy(
                id = newId,
                start = hit.sourceT,
                enter = defaultAnimation("none"),
                transition = defaultTransition("none"),
            )
            segs.add(idx + 1, second)
            p.copy(segments = segs)
        }
        selectedSegmentId = newId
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
        val spans = buildTimelineLayout(project.segments).spans
        val span = spans.getOrNull(idx) ?: return
        val seg = project.segments[idx]
        val speed = clipSpeed(seg)
        // 允许把边缘修剪到播放头当前所在的成片位置；超出片段自身时长时向源素材延伸
        val sourceDelta = (t - span.start) * speed
        mutate { p ->
            val segs = p.segments.toMutableList()
            if (edge == "left") {
                val nu = (seg.start + sourceDelta).coerceIn(0.0, seg.end - 0.2)
                if (kotlin.math.abs(nu - seg.start) > 0.02) segs[idx] = seg.copy(start = nu)
            } else {
                val maxEnd = max(seg.start + 0.2, assetDuration(p, seg.assetIndex))
                val nu = (seg.start + sourceDelta).coerceIn(seg.start + 0.2, maxEnd)
                if (kotlin.math.abs(nu - seg.end) > 0.02) segs[idx] = seg.copy(end = nu)
            }
            p.copy(segments = segs)
        }
    }

    /* ------------------------------ 片段变换与转场 ------------------------------ */

    fun selectSegment(id: String) {
        if (project.segments.none { it.id == id }) return
        selectedSegmentId = id
        selectedCaptionId = null
        selectedTitleId = null
    }

    /** 更新选中片段（变速 / 裁剪 / 旋转 / 动画 / 转场），自动做参数限幅。 */
    fun updateSelectedSegment(block: (Segment) -> Segment) {
        val id = selectedSegmentId ?: return
        mutate { p ->
            p.copy(segments = p.segments.map { if (it.id == id) block(it) else it })
        }
    }

    fun updateSelectedCrop(block: (CropRect) -> CropRect) {
        updateSelectedSegment { seg -> seg.copy(crop = block(seg.crop)) }
    }

    /** 更新选中片段的转场类型；选「无」时清空时长。 */
    fun setSelectedTransition(type: String) {
        updateSelectedSegment { seg ->
            if (type == "none") seg.copy(transition = defaultTransition("none"))
            else seg.copy(transition = seg.transition.copy(type = type))
        }
    }

    /** 在指定位置后（下一段片头）设置或取消转场。 */
    fun setTransition(index: Int, type: String) {
        if (index <= 0 || index >= project.segments.size) return
        val id = project.segments[index].id
        mutate { p ->
            p.copy(segments = p.segments.mapIndexed { i, s ->
                if (i == index) {
                    if (type == "none") s.copy(transition = defaultTransition("none"))
                    else s.copy(transition = s.transition.copy(type = type))
                } else s
            })
        }
        selectedSegmentId = id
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
        selectedTitleId = null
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

    /** 在全部字幕（含双语副行）里查找替换文字，返回替换次数。 */
    fun replaceCaptionText(find: String, replace: String): Int {
        val (next, count) = replaceCaptionTextCore(project.captions, find, replace)
        if (count <= 0) return 0
        mutate { p -> p.copy(captions = next) }
        return count
    }

    /** 全部字幕整体平移 delta 秒，保持每条字幕时长并限制在成片范围内。 */
    fun shiftCaptions(delta: Double): Boolean {
        val (next, changed) = shiftCaptionsCore(project.captions, delta, duration)
        if (!changed) return false
        mutate { p -> p.copy(captions = next) }
        return true
    }

    /** 复制当前选中的字幕 / 标题 / 片段，返回提示文案；没有可复制项返回 null。 */
    fun duplicateSelection(): String? {
        val p = project
        val total = duration
        val capId = selectedCaptionId
        if (capId != null) {
            val idx = p.captions.indexOfFirst { it.id == capId }
            if (idx >= 0) {
                val orig = p.captions[idx]
                val dur = max(0.1, orig.end - orig.start)
                val ns = duplicateStartAfter(orig.start, orig.end, total, 0.1)
                var end = min(total, ns + dur)
                if (end <= ns + 0.01) end = min(total, ns + 0.1)
                val copy = orig.copy(id = Ids.new("cap"), start = ns, end = max(ns + 0.05, end))
                mutate { cur ->
                    val list = cur.captions.toMutableList()
                    val at = list.indexOfFirst { it.id == capId }.let { if (it >= 0) it + 1 else list.size }
                    list.add(at.coerceIn(0, list.size), copy)
                    cur.copy(captions = list)
                }
                selectedCaptionId = copy.id
                selectedTitleId = null
                jumpTo(copy.start)
                return "已复制字幕"
            }
        }
        val titleId = selectedTitleId
        if (titleId != null) {
            val idx = p.titles.indexOfFirst { it.id == titleId }
            if (idx >= 0) {
                val orig = p.titles[idx]
                val dur = max(0.2, orig.end - orig.start)
                val ns = duplicateStartAfter(orig.start, orig.end, total, 0.2)
                var end = min(total, ns + dur)
                if (end <= ns + 0.01) end = min(total, ns + 0.2)
                val copy = orig.copy(id = Ids.new("ttl"), start = ns, end = max(ns + 0.05, end))
                mutate { cur ->
                    val list = cur.titles.toMutableList()
                    val at = list.indexOfFirst { it.id == titleId }.let { if (it >= 0) it + 1 else list.size }
                    list.add(at.coerceIn(0, list.size), copy)
                    cur.copy(titles = list)
                }
                selectedTitleId = copy.id
                selectedCaptionId = null
                val showAt = min(0.45, max(0.05, (copy.end - copy.start) * 0.35))
                jumpTo(copy.start + showAt)
                return "已复制标题"
            }
        }
        val segId = selectedSegmentId
        if (segId != null) {
            val idx = p.segments.indexOfFirst { it.id == segId }
            if (idx >= 0) {
                val copy = p.segments[idx].copy(id = Ids.new("seg"))
                mutate { cur ->
                    val list = cur.segments.toMutableList()
                    list.add(idx + 1, copy)
                    cur.copy(segments = list)
                }
                selectedSegmentId = copy.id
                val span = buildTimelineLayout(project.segments).spans.getOrNull(idx + 1)
                if (span != null) jumpTo(span.start + min(0.02, span.duration * 0.5))
                return "已复制片段"
            }
        }
        return null
    }

    /** 把新导入的素材按顺序追加到同一工程的时间线末尾，并选中最后一段。 */
    fun appendAssets(added: List<Asset>): Segment? {
        if (added.isEmpty()) return null
        var last: Segment? = null
        mutate { p ->
            var cur = p
            for (a in added) {
                val pair = appendAssetToProject(cur, a)
                cur = pair.first
                last = pair.second
            }
            cur
        }
        val seg = last ?: return null
        selectedSegmentId = seg.id
        selectedCaptionId = null
        selectedTitleId = null
        val idx = project.segments.indexOfFirst { it.id == seg.id }
        val span = buildTimelineLayout(project.segments).spans.getOrNull(idx)
        if (span != null) jumpTo(span.start + min(0.02, span.duration * 0.5))
        return seg
    }

    /* ------------------------------ 标题图层 ------------------------------ */

    /** 在播放头添加一条标题，并跳到入场动画完成处，选中后立刻能看到完整标题。 */
    fun addTitleAtPlayhead(presetId: String = "hero"): TitleLayer? {
        val total = duration
        if (total <= 0.05) return null
        val title = buildTitleFromPreset(presetId, Ids.new("ttl"), t, total)
        mutate { p -> p.copy(titles = (p.titles + title).sortedBy { it.start }) }
        selectedTitleId = title.id
        selectedCaptionId = null
        val showAt = min(0.45, max(0.05, (title.end - title.start) * 0.35))
        jumpTo(title.start + showAt)
        return title
    }

    fun selectTitle(id: String, seek: Boolean = true) {
        val item = project.titles.firstOrNull { it.id == id } ?: return
        selectedTitleId = id
        selectedCaptionId = null
        if (seek) {
            val showAt = min(0.45, max(0.05, (item.end - item.start) * 0.35))
            jumpTo(item.start + showAt)
        }
    }

    /** 修改一条标题并自动做时间 / 数值限幅；排序保持按开始时间。 */
    fun updateTitle(id: String, block: (TitleLayer) -> TitleLayer) {
        mutate { p ->
            val total = timelineDuration(p)
            p.copy(
                titles = p.titles.map { t ->
                    if (t.id == id) sanitizeTitle(block(t), total) ?: t else t
                }.sortedBy { it.start }
            )
        }
    }

    fun deleteTitle(id: String) {
        mutate { p -> p.copy(titles = p.titles.filter { it.id != id }) }
        if (selectedTitleId == id) selectedTitleId = null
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
            assetIndex = hit.assetIndex,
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

    /** 跳到某个源时间（指定素材里第一个包含它的片段）。 */
    fun jumpToSource(srcT: Double, assetIndex: Int = 0) {
        val tl = sourceToTimeline(project.segments, srcT, assetIndex) ?: return
        jumpTo(tl)
    }
}