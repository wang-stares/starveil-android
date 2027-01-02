package cn.wangstares.starveil.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.core.TRANSITIONS
import cn.wangstares.starveil.core.WaveformExtractor
import cn.wangstares.starveil.core.assetAt
import cn.wangstares.starveil.core.assetDuration
import cn.wangstares.starveil.core.buildTimelineLayout
import cn.wangstares.starveil.core.buildZoomSessions
import cn.wangstares.starveil.core.clipSpeed
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.sanitizeCrop
import cn.wangstares.starveil.core.SnapExclude
import cn.wangstares.starveil.core.snapCandidates
import cn.wangstares.starveil.core.snapMoveStart
import cn.wangstares.starveil.core.snapTime
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.editor.sourceToTimeline
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.TitleLayer
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val RULER_H = 22.dp
private val MAIN_H = 58.dp
private val CAP_H = 16.dp
private val TITLE_H = 16.dp
private val EVENT_H = 14.dp
private val TRACK_GAP = 5.dp
private val TIMELINE_H = 142.dp
private val TITLE_BAR_COLOR = Color(0xFF1F7A6B)

/**
 * 剪映式时间线（与桌面端 v0.21.0 对齐）：
 *  · 单指左右拖 = 搓动播放头；双指捏合 = 缩放时间刻度
 *  · 轻点片段 = 选中并跳到该处；左右手柄拖动修剪片头 / 片尾，可吸附播放头与边界
 *  · 多素材时每段胶片条与波形都按 segment.assetIndex 取各自素材
 *  · 字幕 / 标题条可拖动平移与两端改时长；标题轨点击进入标题面板
 *  · 事件轨显示每段素材的运镜区间、聚焦点与标记
 */
@Composable
fun EditorTimeline(
    state: EditorState,
    projectDir: File,
    showWaveform: Boolean,
    snapEnabled: Boolean,
    pps: Float,
    onPpsChange: (Float) -> Unit,
    onEditCaption: () -> Unit,
    onEditTitle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val project = state.project
    val assets = projectAssets(project)
    val filmstrips = rememberFilmstrips(projectDir, assets, 56)
    val waveforms = rememberWaveforms(projectDir, assets, showWaveform)
    val ppsNow by rememberUpdatedState(pps)
    val ppsCb by rememberUpdatedState(onPpsChange)
    val editCb by rememberUpdatedState(onEditCaption)
    val editTitleCb by rememberUpdatedState(onEditTitle)
    val snapNow by rememberUpdatedState(snapEnabled)
    val waveformNow by rememberUpdatedState(showWaveform)
    val haptics = LocalHapticFeedback.current
    var hint by remember { mutableStateOf<String?>(null) }
    val bmpPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val capPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF3B2A05.toInt()
            textSize = 24f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
    }
    val titlePaintText = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 24f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
    }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 26f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
    }

    Box(modifier.fillMaxWidth().height(TIMELINE_H)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(TIMELINE_H)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat()
                        val cx = w / 2f
                        val rulerPx = RULER_H.toPx()
                        val mainTop = rulerPx
                        val mainHpx = MAIN_H.toPx()
                        val mainBottom = mainTop + mainHpx
                        val capTop = mainBottom + TRACK_GAP.toPx()
                        val capHpx = CAP_H.toPx()
                        val capBottom = capTop + capHpx
                        val titleTop = capBottom + TRACK_GAP.toPx()
                        val titleHpx = TITLE_H.toPx()
                        val titleBottom = titleTop + titleHpx
                        val evTop = titleBottom + TRACK_GAP.toPx()
                        val evBottom = evTop + EVENT_H.toPx()
                        val slop = 6.dp.toPx()
                        val handlePx = 22.dp.toPx()

                        val p0 = state.project
                        val pps0 = ppsNow
                        val t0 = state.t
                        val snapOn = snapNow
                        val snapTol = 8.dp.toPx() / pps0

                        // 命中测试：是否抓住了选中片段的左 / 右手柄
                        var mode = 0
                        val selId = state.selectedSegmentId
                        val selIdx = p0.segments.indexOfFirst { it.id == selId }
                        val selSeg = p0.segments.getOrNull(selIdx)
                        val baseLayout = buildTimelineLayout(p0.segments)
                        if (selSeg != null && down.position.y in mainTop..mainBottom) {
                            val selSpan = baseLayout.spans.getOrNull(selIdx)
                            if (selSpan != null) {
                                val sx0 = cx + ((selSpan.start - t0) * pps0).toFloat()
                                val sx1 = cx + ((selSpan.end - t0) * pps0).toFloat()
                                if (abs(down.position.x - sx0) <= handlePx) mode = 1
                                else if (abs(down.position.x - sx1) <= handlePx) mode = 2
                                if (mode != 0) state.beginGestureEdit()
                            }
                        }

                        // 命中测试：字幕条（先看已选中字幕的左右手柄，再看字幕本体）
                        var capMode = 0      // 0 无 / 1 整体平移 / 2 改起点 / 3 改终点
                        var capTarget: Caption? = null
                        var capBaseStart = 0.0
                        var capBaseEnd = 0.0
                        var capSnapCands: List<Double> = emptyList()
                        val capZoneTop = capTop - 4.dp.toPx()
                        val capZoneBottom = capBottom + 4.dp.toPx()
                        if (mode == 0 && down.position.y in capZoneTop..capZoneBottom) {
                            val ttDown = t0 + (down.position.x - cx).toDouble() / pps0
                            val selCap = p0.captions.firstOrNull { it.id == state.selectedCaptionId }
                            if (selCap != null) {
                                val sx0 = cx + ((selCap.start - t0) * pps0).toFloat()
                                val sx1 = cx + ((selCap.end - t0) * pps0).toFloat()
                                val edgePx = 20.dp.toPx()
                                if (abs(down.position.x - sx0) <= edgePx && down.position.x <= (sx0 + sx1) / 2f) {
                                    capMode = 2; capTarget = selCap
                                } else if (abs(down.position.x - sx1) <= edgePx) {
                                    capMode = 3; capTarget = selCap
                                }
                            }
                            if (capMode == 0) {
                                val hitCap = p0.captions.lastOrNull { ttDown >= it.start && ttDown <= it.end }
                                if (hitCap != null) {
                                    capMode = 1; capTarget = hitCap
                                }
                            }
                            if (capTarget != null) {
                                capBaseStart = capTarget!!.start
                                capBaseEnd = capTarget!!.end
                                capSnapCands = snapCandidates(p0, t0, SnapExclude("caption", capTarget!!.id))
                                state.beginGestureEdit()
                                runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }

                        // 命中测试：标题图层（与字幕相同的平移与两端手柄）
                        var titleMode = 0
                        var titleTarget: TitleLayer? = null
                        var titleBaseStart = 0.0
                        var titleBaseEnd = 0.0
                        var titleSnapCands: List<Double> = emptyList()
                        val titleZoneTop = titleTop - 4.dp.toPx()
                        val titleZoneBottom = titleBottom + 4.dp.toPx()
                        if (mode == 0 && capMode == 0 && down.position.y in titleZoneTop..titleZoneBottom) {
                            val ttDown = t0 + (down.position.x - cx).toDouble() / pps0
                            val selTitle = p0.titles.firstOrNull { it.id == state.selectedTitleId }
                            if (selTitle != null) {
                                val sx0 = cx + ((selTitle.start - t0) * pps0).toFloat()
                                val sx1 = cx + ((selTitle.end - t0) * pps0).toFloat()
                                val edgePx = 20.dp.toPx()
                                if (abs(down.position.x - sx0) <= edgePx && down.position.x <= (sx0 + sx1) / 2f) {
                                    titleMode = 2; titleTarget = selTitle
                                } else if (abs(down.position.x - sx1) <= edgePx) {
                                    titleMode = 3; titleTarget = selTitle
                                }
                            }
                            if (titleMode == 0) {
                                val hitTitle = p0.titles.lastOrNull { ttDown >= it.start && ttDown <= it.end }
                                if (hitTitle != null) {
                                    titleMode = 1; titleTarget = hitTitle
                                }
                            }
                            if (titleTarget != null) {
                                titleBaseStart = titleTarget!!.start
                                titleBaseEnd = titleTarget!!.end
                                titleSnapCands = snapCandidates(p0, t0, SnapExclude("title", titleTarget!!.id))
                                state.beginGestureEdit()
                                runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }

                        val segSnapCands = if (snapOn && selSeg != null) {
                            snapCandidates(p0, t0, SnapExclude("segment", selSeg.id))
                        } else emptyList()

                        var totalDx = 0f
                        var moved = false
                        var multi = false
                        var pinchBaseDist = 0f
                        var pinchBasePps = pps0

                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                multi = true
                                if (mode == 1 || mode == 2) {
                                    state.cancelGestureEdit()
                                    mode = 0
                                    hint = null
                                }
                                if (capMode != 0) {
                                    state.cancelGestureEdit()
                                    capMode = 0
                                    capTarget = null
                                    hint = null
                                }
                                if (titleMode != 0) {
                                    state.cancelGestureEdit()
                                    titleMode = 0
                                    titleTarget = null
                                    hint = null
                                }
                                val a = pressed[0].position
                                val b = pressed[1].position
                                val d = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
                                if (pinchBaseDist == 0f) {
                                    pinchBaseDist = d
                                    pinchBasePps = ppsNow
                                } else if (d > 1f) {
                                    ppsCb((pinchBasePps * d / pinchBaseDist).coerceIn(14f, 280f))
                                }
                                pressed.forEach { it.consume() }
                                continue
                            }
                            val ch = pressed[0]
                            val dx = ch.position.x - ch.previousPosition.x
                            if (!moved && hypot((ch.position.x - down.position.x).toDouble(), (ch.position.y - down.position.y).toDouble()) > slop) {
                                moved = true
                                if (mode != 0 || capMode != 0 || titleMode != 0) {
                                    runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                            }
                            when {
                                mode == 1 -> {
                                    totalDx += dx
                                    if (selSeg != null) {
                                        val speed = clipSpeed(selSeg)
                                        val deltaOut = (totalDx / ppsNow).toDouble()
                                        var ns = (selSeg.start + deltaOut * speed).coerceIn(0.0, selSeg.end - 0.25)
                                        val spanNow = buildTimelineLayout(state.project.segments).spans.getOrNull(selIdx)
                                        if (snapOn && spanNow != null) {
                                            val tlStart = spanNow.start + (ns - selSeg.start) / speed
                                            val snapped = snapTime(tlStart, segSnapCands, (8.dp.toPx() / ppsNow).toDouble())
                                            if (snapped != tlStart) {
                                                ns = (selSeg.start + (snapped - spanNow.start) * speed).coerceIn(0.0, selSeg.end - 0.25)
                                            }
                                        }
                                        state.gestureEdit { p ->
                                            p.copy(segments = p.segments.map { if (it.id == selSeg.id) it.copy(start = ns) else it })
                                        }
                                        hint = "片头 ${timeShort(ns)}"
                                    }
                                    ch.consume()
                                }
                                mode == 2 -> {
                                    totalDx += dx
                                    if (selSeg != null) {
                                        val speed = clipSpeed(selSeg)
                                        val deltaOut = (totalDx / ppsNow).toDouble()
                                        val maxEnd = max(selSeg.start + 0.25, assetDuration(p0, selSeg.assetIndex))
                                        var ne = (selSeg.end + deltaOut * speed).coerceIn(selSeg.start + 0.25, maxEnd)
                                        val spanNow = buildTimelineLayout(state.project.segments).spans.getOrNull(selIdx)
                                        if (snapOn && spanNow != null) {
                                            val segTlEnd = spanNow.start + (ne - selSeg.start) / speed
                                            val snapped = snapTime(segTlEnd, segSnapCands, (8.dp.toPx() / ppsNow).toDouble())
                                            if (snapped != segTlEnd) {
                                                ne = (selSeg.start + (snapped - spanNow.start) * speed).coerceIn(selSeg.start + 0.25, maxEnd)
                                            }
                                        }
                                        state.gestureEdit { p ->
                                            p.copy(segments = p.segments.map { if (it.id == selSeg.id) it.copy(end = ne) else it })
                                        }
                                        hint = "片尾 ${timeShort(ne)}"
                                    }
                                    ch.consume()
                                }
                                capMode != 0 && capTarget != null -> {
                                    if (moved) {
                                        totalDx += dx
                                        state.playing = false
                                        val target = capTarget!!
                                        val delta = (totalDx / ppsNow).toDouble()
                                        val dur = state.duration
                                        val tol = (8.dp.toPx() / ppsNow).toDouble()
                                        val playT = state.t
                                        val cands = capSnapCands + playT
                                        when (capMode) {
                                            1 -> {
                                                val len = capBaseEnd - capBaseStart
                                                val maxStart = max(0.0, dur - len)
                                                var ns = (capBaseStart + delta).coerceIn(0.0, maxStart)
                                                if (snapOn) ns = snapMoveStart(ns, len, cands, tol).coerceIn(0.0, maxStart)
                                                val ne = min(dur, ns + len)
                                                state.gestureEdit { p ->
                                                    p.copy(captions = p.captions.map { if (it.id == target.id) it.copy(start = ns, end = ne) else it })
                                                }
                                                if (state.selectedCaptionId != target.id) state.selectedCaptionId = target.id
                                                hint = "字幕 ${timeShort(ns)} → ${timeShort(ne)}"
                                            }
                                            2 -> {
                                                var ns = (capBaseStart + delta).coerceIn(0.0, capBaseEnd - 0.2)
                                                if (snapOn) ns = snapTime(ns, cands, tol).coerceIn(0.0, capBaseEnd - 0.2)
                                                state.gestureEdit { p ->
                                                    p.copy(captions = p.captions.map { if (it.id == target.id) it.copy(start = ns) else it })
                                                }
                                                hint = "字幕起点 ${timeShort(ns)}"
                                            }
                                            else -> {
                                                var ne = (capBaseEnd + delta).coerceIn(capBaseStart + 0.2, max(capBaseStart + 0.2, dur))
                                                if (snapOn) ne = snapTime(ne, cands, tol).coerceIn(capBaseStart + 0.2, max(capBaseStart + 0.2, dur))
                                                state.gestureEdit { p ->
                                                    p.copy(captions = p.captions.map { if (it.id == target.id) it.copy(end = ne) else it })
                                                }
                                                hint = "字幕终点 ${timeShort(ne)}"
                                            }
                                        }
                                        ch.consume()
                                    }
                                }
                                titleMode != 0 && titleTarget != null -> {
                                    if (moved) {
                                        totalDx += dx
                                        state.playing = false
                                        val target = titleTarget!!
                                        val delta = (totalDx / ppsNow).toDouble()
                                        val dur = state.duration
                                        val tol = (8.dp.toPx() / ppsNow).toDouble()
                                        val playT = state.t
                                        val cands = titleSnapCands + playT
                                        when (titleMode) {
                                            1 -> {
                                                val len = titleBaseEnd - titleBaseStart
                                                val maxStart = max(0.0, dur - len)
                                                var ns = (titleBaseStart + delta).coerceIn(0.0, maxStart)
                                                if (snapOn) ns = snapMoveStart(ns, len, cands, tol).coerceIn(0.0, maxStart)
                                                val ne = min(dur, ns + len)
                                                state.gestureEdit { p ->
                                                    p.copy(titles = p.titles.map { if (it.id == target.id) it.copy(start = ns, end = ne) else it })
                                                }
                                                if (state.selectedTitleId != target.id) {
                                                    state.selectedTitleId = target.id
                                                    state.selectedCaptionId = null
                                                }
                                                hint = "标题 ${timeShort(ns)} → ${timeShort(ne)}"
                                            }
                                            2 -> {
                                                var ns = (titleBaseStart + delta).coerceIn(0.0, titleBaseEnd - 0.2)
                                                if (snapOn) ns = snapTime(ns, cands, tol).coerceIn(0.0, titleBaseEnd - 0.2)
                                                state.gestureEdit { p ->
                                                    p.copy(titles = p.titles.map { if (it.id == target.id) it.copy(start = ns) else it })
                                                }
                                                hint = "标题起点 ${timeShort(ns)}"
                                            }
                                            else -> {
                                                var ne = (titleBaseEnd + delta).coerceIn(titleBaseStart + 0.2, max(titleBaseStart + 0.2, dur))
                                                if (snapOn) ne = snapTime(ne, cands, tol).coerceIn(titleBaseStart + 0.2, max(titleBaseStart + 0.2, dur))
                                                state.gestureEdit { p ->
                                                    p.copy(titles = p.titles.map { if (it.id == target.id) it.copy(end = ne) else it })
                                                }
                                                hint = "标题终点 ${timeShort(ne)}"
                                            }
                                        }
                                        ch.consume()
                                    }
                                }
                                else -> {
                                    if (moved) {
                                        totalDx += dx
                                        state.playing = false
                                        state.seekTo((t0 - totalDx / ppsNow).toDouble())
                                        ch.consume()
                                    }
                                }
                            }
                        }

                        if (mode == 1 || mode == 2) {
                            state.endGestureEdit()
                            hint = null
                        }
                        if (capMode != 0) {
                            state.endGestureEdit()
                            hint = null
                        }
                        if (titleMode != 0) {
                            state.endGestureEdit()
                            hint = null
                        }

                        if (!moved && !multi) {
                            val x = down.position.x
                            val y = down.position.y
                            val tt = t0 + (x - cx) / pps0
                            val p = state.project
                            when {
                                y in capZoneTop..capZoneBottom -> {
                                    val cap = capTarget?.let { ct -> p.captions.firstOrNull { it.id == ct.id } }
                                        ?: p.captions.firstOrNull { tt >= it.start && tt <= it.end }
                                    state.playing = false
                                    if (cap != null) {
                                        state.selectedCaptionId = cap.id
                                        state.selectedTitleId = null
                                        state.seekTo(cap.start)
                                        editCb()
                                    } else {
                                        state.seekTo(tt.coerceIn(0.0, state.duration))
                                    }
                                }
                                y in titleZoneTop..titleZoneBottom -> {
                                    val title = titleTarget?.let { ct -> p.titles.firstOrNull { it.id == ct.id } }
                                        ?: p.titles.firstOrNull { tt >= it.start && tt <= it.end }
                                    state.playing = false
                                    if (title != null) {
                                        state.selectTitle(title.id)
                                        editTitleCb()
                                    } else {
                                        state.seekTo(tt.coerceIn(0.0, state.duration))
                                    }
                                }
                                y in evTop..evBottom -> {
                                    var bestTl: Double? = null
                                    var bestD = (20.dp.toPx() / pps0).toDouble()
                                    p.clicks.forEach { c ->
                                        val tl = sourceToTimeline(p.segments, c.t, c.assetIndex) ?: return@forEach
                                        val d = abs(tl - tt)
                                        if (d < bestD) {
                                            bestD = d
                                            bestTl = tl
                                        }
                                    }
                                    state.playing = false
                                    state.seekTo((bestTl ?: tt).coerceIn(0.0, state.duration))
                                }
                                else -> {
                                    state.playing = false
                                    if (y in mainTop..mainBottom) {
                                        // 片段接缝顶部的小按钮：空接缝点一下加 0.5s 叠化，已有转场点一下选中后段
                                        val layout = buildTimelineLayout(p.segments)
                                        val seamTopBottom = mainTop + 24.dp.toPx()
                                        var seamIdx = -1
                                        if (y <= seamTopBottom) {
                                            var best = 14.dp.toPx()
                                            for (si in 1 until layout.spans.size) {
                                                val sp = layout.spans[si]
                                                val sx = cx + ((sp.start - t0) * pps0).toFloat()
                                                val d = abs(down.position.x - sx)
                                                if (d <= best) { best = d; seamIdx = si }
                                            }
                                        }
                                        if (seamIdx >= 0) {
                                            val sp = layout.spans[seamIdx]
                                            val nextSeg = p.segments[seamIdx]
                                            if (nextSeg.transition.type == "none") {
                                                state.setTransition(seamIdx, "dissolve")
                                                hint = "已添加 0.5s 叠化转场"
                                                state.seekTo(sp.start.coerceIn(0.0, state.duration))
                                            } else {
                                                state.selectSegment(nextSeg.id)
                                                state.seekTo((sp.start + sp.transitionDuration * 0.5).coerceIn(0.0, state.duration))
                                            }
                                        } else {
                                            val hit = timelineToSource(p.segments, tt)
                                            if (hit != null) state.selectSegment(hit.segmentId)
                                            state.seekTo(tt.coerceIn(0.0, state.duration))
                                        }
                                    } else {
                                        state.seekTo(tt.coerceIn(0.0, state.duration))
                                    }
                                }
                            }
                        }
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val proj = state.project
            val projAssets = projectAssets(proj)
            val tNow = state.t
            val ppsF = pps
            fun xOf(tt: Double): Float = cx + ((tt - tNow) * ppsF).toFloat()

            val rulerPx = RULER_H.toPx()
            val mainTop = rulerPx
            val mainHpx = MAIN_H.toPx()
            val mainBottom = mainTop + mainHpx
            val capTop = mainBottom + TRACK_GAP.toPx()
            val capHpx = CAP_H.toPx()
            val capBottom = capTop + capHpx
            val titleTop = capBottom + TRACK_GAP.toPx()
            val titleHpx = TITLE_H.toPx()
            val titleBottom = titleTop + titleHpx
            val evTop = titleBottom + TRACK_GAP.toPx()
            val evHpx = EVENT_H.toPx()
            val evBottom = evTop + evHpx
            val trackRadius = 10.dp.toPx()
            val lineColor = Color(0x14181816)

            /* ---------------- 刻度尺 ---------------- */
            drawLine(Color(0x1F181816), Offset(0f, rulerPx - 0.5.dp.toPx()), Offset(w, rulerPx - 0.5.dp.toPx()), 1.dp.toPx())
            val steps = floatArrayOf(0.2f, 0.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f, 600f)
            val minLabel = 44.dp.toPx()
            val step = steps.firstOrNull { it * ppsF >= minLabel } ?: 900f
            val tLeft = (tNow + (0f - cx) / ppsF).toFloat()
            val tRight = (tNow + (w - cx) / ppsF).toFloat()
            textPaint.color = 0xFF9A9DAA.toInt()
            textPaint.textSize = 9.5.sp.toPx()
            run {
                var k = floor(max(0f, tLeft) / step).toInt()
                while (k * step <= tRight) {
                    val tt = k * step
                    val x = xOf(tt.toDouble())
                    if (x >= -2f && x <= w + 2f) {
                        drawLine(Color(0x33181816), Offset(x, rulerPx - 6.dp.toPx()), Offset(x, rulerPx - 1.dp.toPx()), 1.dp.toPx())
                        val label = if (step < 1f) String.format(Locale.US, "%02d:%04.1f", (tt / 60).toInt(), tt % 60)
                        else String.format(Locale.US, "%02d:%02d", (tt / 60).toInt(), (tt % 60).toInt())
                        drawContext.canvas.nativeCanvas.drawText(label, x + 3.dp.toPx(), rulerPx - 8.dp.toPx(), textPaint)
                    }
                    k++
                }
            }

            /* ---------------- 轨道底板 ---------------- */
            fun trackBg(top: Float, hh: Float) {
                drawRoundRect(Color.White, Offset(0f, top), Size(w, hh), CornerRadius(trackRadius))
                drawRoundRect(lineColor, Offset(0.5f, top + 0.5f), Size(w - 1f, hh - 1f), CornerRadius(trackRadius), style = Stroke(1.dp.toPx()))
            }
            trackBg(mainTop, mainHpx)
            trackBg(capTop, capHpx)
            trackBg(titleTop, titleHpx)
            trackBg(evTop, evHpx)

            /* ---------------- 主轨：胶片缩略图 + 原声波形（按素材下标各取各的） ---------------- */
            val layout = buildTimelineLayout(proj.segments)
            val spans = layout.spans
            val padY = 2.dp.toPx()
            proj.segments.forEachIndexed { i, seg ->
                val sp = spans.getOrNull(i) ?: return@forEachIndexed
                if (sp.duration <= 0.0) return@forEachIndexed
                val x0 = xOf(sp.start)
                val x1 = xOf(sp.end)
                if (x1 < -4f || x0 > w + 4f) return@forEachIndexed
                val left = x0 + 1.5.dp.toPx()
                val right = x1 - 1.5.dp.toPx()
                if (right - left < 3f) {
                    drawLine(StarColors.Violet500, Offset((left + right) / 2f, mainTop + 6.dp.toPx()), Offset((left + right) / 2f, mainBottom - 6.dp.toPx()), 2.dp.toPx())
                    return@forEachIndexed
                }
                val segAsset = projectAssets(proj).getOrElse(seg.assetIndex) { proj.asset }
                val frames = filmstrips[segAsset.file].orEmpty()
                val assetDuration = max(0.05, segAsset.duration)
                val assetAspect = (segAsset.width.toFloat() / segAsset.height.coerceAtLeast(1).toFloat()).let {
                    if (it.isFinite() && it > 0.05f) it else 16f / 9f
                }
                val top = mainTop + padY
                val bottom = mainBottom - padY
                val segClip = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(left, top, right, bottom),
                            cornerRadius = CornerRadius(7.dp.toPx()),
                        )
                    )
                }
                clipPath(segClip) {
                    drawRect(Color(0xFFDDE6F8), Offset(left, top), Size(right - left, bottom - top))
                    if (frames.isNotEmpty() && assetDuration > 0.05) {
                        val speed = clipSpeed(seg)
                        val bucketDur = assetDuration / frames.size
                        val firstBucket = floor(seg.start / bucketDur).toInt().coerceIn(0, frames.size - 1)
                        val lastBucket = floor((seg.end - 1e-6) / bucketDur).toInt().coerceIn(0, frames.size - 1)
                        val tileW = (mainHpx * assetAspect).coerceIn(mainHpx * 0.55f, mainHpx * 1.9f)
                        for (b in firstBucket..lastBucket) {
                            val bStart = b * bucketDur
                            val bEnd = (b + 1) * bucketDur
                            val srcA = max(seg.start, bStart)
                            val srcB = min(seg.end, bEnd)
                            if (srcB <= srcA) continue
                            val tlA = sp.start + (srcA - seg.start) / speed
                            val tlB = sp.start + (srcB - seg.start) / speed
                            val bx0 = max(left, xOf(tlA))
                            val bx1 = min(right, xOf(tlB))
                            if (bx1 - bx0 < 0.5f) continue
                            val img = frames.getOrNull(b) ?: continue
                            val bmp = img.asAndroidBitmap()
                            clipRect(bx0, top, bx1, bottom) {
                                var xx = bx0
                                val dst = RectF()
                                while (xx < bx1) {
                                    dst.set(xx, top, xx + tileW, bottom)
                                    drawContext.canvas.nativeCanvas.drawBitmap(bmp, null, dst, bmpPaint)
                                    xx += tileW
                                }
                            }
                        }
                    }
                    // 原声波形：叠在胶片条中央偏下，与桌面端 ClipWaveform 一致
                    if (waveformNow && segAsset.hasAudio) {
                        val peaks = waveforms[seg.assetIndex].orEmpty()
                        if (peaks.isNotEmpty()) {
                            val midY = (top + bottom) / 2f + (bottom - top) * 0.08f
                            val amp = (bottom - top) * 0.32f
                            val stepX = 2.dp.toPx()
                            var xx = left + 1.dp.toPx()
                            while (xx < right) {
                                val frac = ((xx - left) / max(1f, right - left)).coerceIn(0f, 0.9999f)
                                val srcT = seg.start + (seg.end - seg.start) * frac
                                val pi = ((srcT / assetDuration) * peaks.size).toInt().coerceIn(0, peaks.size - 1)
                                val a = peaks[pi].coerceIn(0f, 1f)
                                if (a > 0.015f) {
                                    val half = max(1.2f, amp * a)
                                    drawLine(Color(0xE6FFFFFF), Offset(xx, midY - half), Offset(xx, midY + half), 1.4.dp.toPx())
                                }
                                xx += stepX
                            }
                        }
                    }
                }

                // 片段属性徽标：倍速 / 裁剪 / 旋转 / 动画
                val badges = ArrayList<String>(4)
                if (abs(sp.speed - 1.0) > 0.01) {
                    badges.add(
                        if (abs(sp.speed - sp.speed.roundToInt()) < 0.01) "${sp.speed.roundToInt()}×"
                        else String.format(Locale.US, "%.2f×", sp.speed)
                    )
                }
                val crop = sanitizeCrop(seg.crop)
                if (crop.w < 0.995 || crop.h < 0.995) badges.add("裁")
                if (abs(seg.rotation) > 0.5) badges.add("转")
                if (seg.enter.type != "none" || seg.exit.type != "none") badges.add("动")
                if (badges.isNotEmpty()) {
                    textPaint.textSize = 8.5.sp.toPx()
                    textPaint.color = Color.White.toArgb()
                    val label = badges.joinToString(" · ")
                    val tw = textPaint.measureText(label)
                    val bw = tw + 8.dp.toPx()
                    val bh = 15.dp.toPx()
                    val bx = left + 4.dp.toPx()
                    val by = top + 4.dp.toPx()
                    drawRoundRect(Color(0xB3000000), Offset(bx, by), Size(bw, bh), CornerRadius(4.dp.toPx()))
                    drawContext.canvas.nativeCanvas.drawText(label, bx + 4.dp.toPx(), by + bh * 0.74f, textPaint)
                }

                // 入场动画片段左侧淡入提示条
                if (seg.enter.type != "none") {
                    val animW = min(right - left, 8.dp.toPx())
                    drawRect(Color(0x66FFFFFF), Offset(left, bottom - min(bottom - top, 6.dp.toPx())), Size(animW, min(bottom - top, 6.dp.toPx())))
                }

                // 选中态：蓝色描边 + 白色左右手柄
                if (seg.id == state.selectedSegmentId) {
                    drawRoundRect(
                        StarColors.Violet500, Offset(left, mainTop + 1.5.dp.toPx()),
                        Size(right - left, mainHpx - 3.dp.toPx()), CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()),
                    )
                    val hw = 7.dp.toPx()
                    val hh = mainHpx - 2.dp.toPx()
                    val hy = mainTop + 1.dp.toPx()
                    for (ex in floatArrayOf(left, right)) {
                        drawRoundRect(Color.White, Offset(ex - hw / 2, hy), Size(hw, hh), CornerRadius(hw / 2))
                        drawRoundRect(StarColors.Violet500, Offset(ex - hw / 2, hy), Size(hw, hh), CornerRadius(hw / 2), style = Stroke(1.5.dp.toPx()))
                        drawRoundRect(
                            StarColors.Violet500.copy(alpha = 0.55f),
                            Offset(ex - 1.dp.toPx(), hy + hh * 0.28f), Size(2.dp.toPx(), hh * 0.44f), CornerRadius(1.dp.toPx()),
                        )
                    }
                }
            }

            // 片段接缝：已有转场显示类型 + 时长，空接缝显示「＋」快捷入口
            for (si in 1 until spans.size) {
                val sp = spans[si]
                val seamX = xOf(sp.start)
                if (seamX < -30.dp.toPx() || seamX > w + 30.dp.toPx()) continue
                val hasTrans = sp.transitionDuration > 0.0 && sp.transitionType != "none"
                val cy = mainTop + 11.dp.toPx()
                if (hasTrans) {
                    val label = (TRANSITIONS.firstOrNull { it.id == sp.transitionType }?.label ?: sp.transitionType) +
                        " " + String.format(Locale.US, "%.1fs", sp.transitionDuration)
                    textPaint.textSize = 8.5.sp.toPx()
                    textPaint.color = Color.White.toArgb()
                    val tw = textPaint.measureText(label)
                    val bw = tw + 12.dp.toPx()
                    val bh = 16.dp.toPx()
                    drawRoundRect(Color(0xE62A2140), Offset(seamX - bw / 2f, cy - bh / 2f), Size(bw, bh), CornerRadius(5.dp.toPx()))
                    drawRoundRect(StarColors.Violet500, Offset(seamX - bw / 2f, cy - bh / 2f), Size(bw, bh), CornerRadius(5.dp.toPx()), style = Stroke(1.dp.toPx()))
                    drawContext.canvas.nativeCanvas.drawText(label, seamX - tw / 2f, cy + textPaint.textSize * 0.34f, textPaint)
                } else {
                    val r = 6.dp.toPx()
                    drawCircle(Color.White, radius = r, center = Offset(seamX, cy))
                    drawCircle(StarColors.Violet500.copy(alpha = 0.75f), radius = r, center = Offset(seamX, cy), style = Stroke(1.2.dp.toPx()))
                    drawLine(StarColors.Violet500, Offset(seamX - r * 0.48f, cy), Offset(seamX + r * 0.48f, cy), 1.4.dp.toPx())
                    drawLine(StarColors.Violet500, Offset(seamX, cy - r * 0.48f), Offset(seamX, cy + r * 0.48f), 1.4.dp.toPx())
                }
            }

            /* ---------------- 字幕轨 ---------------- */
            val capHandleH = capHpx + 8.dp.toPx()
            val capHandleW = 5.dp.toPx()
            proj.captions.forEach { cap ->
                val x0 = xOf(cap.start)
                val x1 = max(x0 + 3.dp.toPx(), xOf(cap.end))
                if (x1 < -12f || x0 > w + 12f) return@forEach
                val sel = cap.id == state.selectedCaptionId
                val barTop = capTop + 2.dp.toPx()
                val barH = capHpx - 4.dp.toPx()
                val barW = x1 - x0
                drawRoundRect(
                    if (sel) StarColors.Violet500 else StarColors.Moon.copy(alpha = 0.62f),
                    Offset(x0, barTop), Size(barW, barH), CornerRadius(4.dp.toPx()),
                )
                if (sel) {
                    val innerTop = barTop + 1.5.dp.toPx()
                    val innerH = barH - 3.dp.toPx()
                    drawRoundRect(
                        StarColors.Moon, Offset(x0 + 1.5.dp.toPx(), innerTop),
                        Size(max(0f, barW - 3.dp.toPx()), innerH), CornerRadius(3.dp.toPx()),
                    )
                    val label = cap.text.trim().replace("\n", " ")
                    if (label.isNotEmpty() && barW > 30.dp.toPx()) {
                        capPaint.textSize = 9.sp.toPx()
                        val clip = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    Rect(x0 + 6.dp.toPx(), barTop, x1 - 6.dp.toPx(), barTop + barH),
                                    CornerRadius(3.dp.toPx()),
                                )
                            )
                        }
                        clipPath(clip) {
                            drawContext.canvas.nativeCanvas.drawText(
                                label, x0 + 6.dp.toPx(), barTop + barH * 0.5f + capPaint.textSize * 0.36f, capPaint,
                            )
                        }
                    }
                    val hy = capTop + capHpx / 2f - capHandleH / 2f
                    for (ex in floatArrayOf(x0, x1)) {
                        drawRoundRect(
                            Color.White, Offset(ex - capHandleW / 2f, hy), Size(capHandleW, capHandleH),
                            CornerRadius(capHandleW / 2f),
                        )
                        drawRoundRect(
                            StarColors.Violet500, Offset(ex - capHandleW / 2f, hy), Size(capHandleW, capHandleH),
                            CornerRadius(capHandleW / 2f), style = Stroke(1.5.dp.toPx()),
                        )
                        drawRoundRect(
                            StarColors.Violet500.copy(alpha = 0.55f),
                            Offset(ex - 1.dp.toPx(), hy + capHandleH * 0.28f),
                            Size(2.dp.toPx(), capHandleH * 0.44f), CornerRadius(1.dp.toPx()),
                        )
                    }
                }
            }

            /* ---------------- 标题轨 ---------------- */
            val titleHandleH = titleHpx + 8.dp.toPx()
            val titleHandleW = 5.dp.toPx()
            proj.titles.forEach { title ->
                val x0 = xOf(title.start)
                val x1 = max(x0 + 3.dp.toPx(), xOf(title.end))
                if (x1 < -12f || x0 > w + 12f) return@forEach
                val sel = title.id == state.selectedTitleId
                val barTop = titleTop + 2.dp.toPx()
                val barH = titleHpx - 4.dp.toPx()
                val barW = x1 - x0
                drawRoundRect(
                    if (sel) StarColors.Violet500 else TITLE_BAR_COLOR.copy(alpha = 0.78f),
                    Offset(x0, barTop), Size(barW, barH), CornerRadius(4.dp.toPx()),
                )
                val label = title.text.trim().replace("\n", " ")
                if (label.isNotEmpty() && barW > 30.dp.toPx()) {
                    titlePaintText.textSize = 9.sp.toPx()
                    val clip = Path().apply {
                        addRoundRect(
                            RoundRect(
                                Rect(x0 + 6.dp.toPx(), barTop, x1 - 6.dp.toPx(), barTop + barH),
                                CornerRadius(3.dp.toPx()),
                            )
                        )
                    }
                    clipPath(clip) {
                        drawContext.canvas.nativeCanvas.drawText(
                            label, x0 + 6.dp.toPx(), barTop + barH * 0.5f + titlePaintText.textSize * 0.36f, titlePaintText,
                        )
                    }
                }
                if (sel) {
                    val hy = titleTop + titleHpx / 2f - titleHandleH / 2f
                    for (ex in floatArrayOf(x0, x1)) {
                        drawRoundRect(
                            Color.White, Offset(ex - titleHandleW / 2f, hy), Size(titleHandleW, titleHandleH),
                            CornerRadius(titleHandleW / 2f),
                        )
                        drawRoundRect(
                            StarColors.Violet500, Offset(ex - titleHandleW / 2f, hy), Size(titleHandleW, titleHandleH),
                            CornerRadius(titleHandleW / 2f), style = Stroke(1.5.dp.toPx()),
                        )
                    }
                }
            }

            /* ---------------- 事件轨：每段素材各自的运镜区间 + 聚焦点 + 标记 ---------------- */
            projectAssets(proj).indices.forEach { ai ->
                val sessions = buildZoomSessions(proj.clicks, proj.zoom, ai)
                sessions.forEach { s ->
                    val tlStart = sourceToTimeline(proj.segments, s.start, ai) ?: return@forEach
                    val tlEnd = sourceToTimeline(proj.segments, s.end, ai) ?: (tlStart + (s.end - s.start))
                    val x0 = xOf(tlStart)
                    val x1 = xOf(tlEnd)
                    if (x1 < -4f || x0 > w + 4f) return@forEach
                    drawRoundRect(
                        Color(0x262E6BFF), Offset(x0, evTop + 3.dp.toPx()),
                        Size(max(3.dp.toPx(), x1 - x0), evHpx - 6.dp.toPx()), CornerRadius(4.dp.toPx()),
                    )
                }
            }
            proj.clicks.forEach { c ->
                val tl = sourceToTimeline(proj.segments, c.t, c.assetIndex) ?: return@forEach
                val x = xOf(tl)
                if (x < -6f || x > w + 6f) return@forEach
                val cy = evTop + evHpx / 2f
                if (c.enabled) {
                    drawCircle(StarColors.Violet500, radius = 3.4.dp.toPx(), center = Offset(x, cy))
                    drawCircle(Color.White, radius = 1.2.dp.toPx(), center = Offset(x, cy))
                } else {
                    drawCircle(Color(0xFFB7BDCB), radius = 2.4.dp.toPx(), center = Offset(x, cy))
                }
            }
            proj.markers.forEach { m ->
                val x = xOf(m.t)
                if (x < -8f || x > w + 8f) return@forEach
                val y = evTop + 2.dp.toPx()
                val path = Path().apply {
                    moveTo(x, y)
                    lineTo(x + 7.dp.toPx(), y + 5.dp.toPx())
                    lineTo(x, y + 10.dp.toPx())
                    close()
                }
                drawPath(path, StarColors.Amber)
                drawLine(StarColors.Amber, Offset(x, y), Offset(x, evBottom - 1.dp.toPx()), 1.4.dp.toPx())
            }

            /* ---------------- 固定播放头 ---------------- */
            val px = cx
            val linePx = StarColors.Violet500
            drawLine(linePx, Offset(px, 10.dp.toPx()), Offset(px, h - 1.dp.toPx()), 1.8.dp.toPx())
            val knobW = 14.dp.toPx()
            val knobH = 17.dp.toPx()
            drawRoundRect(Color.White, Offset(px - knobW / 2, 1.dp.toPx()), Size(knobW, knobH), CornerRadius(5.dp.toPx()))
            drawRoundRect(linePx, Offset(px - knobW / 2, 1.dp.toPx()), Size(knobW, knobH), CornerRadius(5.dp.toPx()), style = Stroke(1.8.dp.toPx()))
            drawCircle(linePx, radius = 2.2.dp.toPx(), center = Offset(px, 1.dp.toPx() + knobH / 2f))
        }

        if (hint != null) {
            Pill(
                text = hint!!,
                color = StarColors.AccentText,
                background = Color(0xF2FFFFFF),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 26.dp),
            )
        }
    }
}

/** 多素材胶片条：每个素材文件各自抽 56 帧，按 asset.file 索引，素材增多时增量加载。 */
@Composable
fun rememberFilmstrips(projectDir: File, assets: List<Asset>, count: Int): Map<String, List<ImageBitmap?>> {
    val key = assets.joinToString("|") { "${it.file}:${it.duration}" }
    val map = remember(key) { mutableStateMapOf<String, List<ImageBitmap?>>() }
    LaunchedEffect(key, count) {
        for (asset in assets) {
            if (map.containsKey(asset.file)) continue
            val file = File(projectDir, asset.file)
            if (!file.isFile || asset.duration <= 0.05) {
                map[asset.file] = emptyList()
                continue
            }
            val frames = withContext(Dispatchers.IO) {
                loadFilmstripFrames(file.absolutePath, asset.duration, count)
            }
            map[asset.file] = frames
        }
    }
    return map
}

/** 原声波形缓存：只在开启波形显示时后台解码，结果写入 waveforms/asset-<index>.json。 */
@Composable
fun rememberWaveforms(projectDir: File, assets: List<Asset>, enabled: Boolean): Map<Int, List<Float>> {
    val key = assets.joinToString("|") { "${it.file}:${it.duration}:${it.hasAudio}" }
    val map = remember(key) { mutableStateMapOf<Int, List<Float>>() }
    LaunchedEffect(key, enabled) {
        if (!enabled) return@LaunchedEffect
        assets.forEachIndexed { index, asset ->
            if (!asset.hasAudio || map.containsKey(index)) return@forEachIndexed
            val peaks = withContext(Dispatchers.IO) {
                runCatching { WaveformExtractor.peaksForAsset(projectDir, index, asset) }.getOrDefault(emptyList())
            }
            if (peaks.isNotEmpty()) map[index] = peaks
        }
    }
    return map
}

/** 时间码：mm:ss.d，剪辑台通用。 */
fun timeShort(t: Double): String {
    val safe = t.coerceAtLeast(0.0)
    val m = (safe / 60).toInt()
    val s = safe - m * 60
    return String.format(Locale.US, "%02d:%04.1f", m, s)
}

/** 画布比例字符串 → 宽高比。 */
fun ratioAspect(ratio: String): Float = when (ratio) {
    "9:16" -> 9f / 16f
    "1:1" -> 1f
    "4:3" -> 4f / 3f
    "21:9" -> 21f / 9f
    "2.39:1" -> 2.39f
    "1:2.39" -> 1f / 2.39f
    "3:4" -> 3f / 4f
    else -> 16f / 9f
}
