package cn.wangstares.starveil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.timelineStarts
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.ui.components.StarSlider
import cn.wangstares.starveil.ui.theme.StarColors
import kotlin.math.max

/** 拖动条 + 多轨时间线（片段 / 字幕 / 点击 / 标记 / 播放头）。 */
@Composable
fun TimelineScrubber(state: EditorState, modifier: Modifier = Modifier) {
    val duration = state.duration.coerceAtLeast(0.1)
    Column(modifier.fillMaxWidth()) {
        StarSlider(
            value = state.t.toFloat().coerceIn(0f, duration.toFloat()),
            onValueChange = {
                state.playing = false
                state.seekTo(it.toDouble())
            },
            range = 0f..duration.toFloat(),
            modifier = Modifier.fillMaxWidth().height(30.dp),
        )
        TimelineCanvas(state, Modifier.fillMaxWidth().height(58.dp))
    }
}

@Composable
private fun TimelineCanvas(state: EditorState, modifier: Modifier = Modifier) {
    val project = state.project
    val duration = state.duration.coerceAtLeast(0.1)
    Canvas(
        modifier
            .pointerInput(duration) {
                detectTapGestures { o -> state.playing = false; state.seekTo(o.x / size.width * duration) }
            }
            .pointerInput(duration) {
                detectDragGestures { change, _ ->
                    change.consume()
                    state.playing = false
                    state.seekTo(change.position.x / size.width * duration)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        // 轨道底板
        drawRoundRect(Color(0xFFE9ECF2), Offset.Zero, Size(w, h), CornerRadius(14.dp.toPx()))
        val top = 6.dp.toPx()
        val trackH = h - 22.dp.toPx()
        val starts = timelineStarts(project.segments)

        // 片段块
        project.segments.forEachIndexed { i, seg ->
            val len = max(0.0, seg.end - seg.start)
            val x0 = (starts[i] / duration * w).toFloat()
            val x1 = ((starts[i] + len) / duration * w).toFloat()
            val bw = (x1 - x0).coerceAtLeast(2f)
            val selected = seg.id == state.selectedSegmentId
            val base = if (i % 2 == 0) Color(0xFF2E6BFF) else Color(0xFF5B8BFF)
            drawRoundRect(base.copy(alpha = if (selected) 0.96f else 0.66f), Offset(x0 + 1.5f, top), Size((bw - 3f).coerceAtLeast(2f), trackH), CornerRadius(9.dp.toPx()))
            if (selected) {
                drawRoundRect(Color.White.copy(alpha = 0.95f), Offset(x0 + 1.5f, top), Size((bw - 3f).coerceAtLeast(2f), trackH), CornerRadius(9.dp.toPx()), style = Stroke(1.6f))
            }
        }

        // 字幕条（底部月银条）
        val capTop = top + trackH - 7.dp.toPx()
        project.captions.forEach { cap ->
            val x0 = (clamp(cap.start / duration, 0.0, 1.0) * w).toFloat()
            val x1 = (clamp(cap.end / duration, 0.0, 1.0) * w).toFloat()
            val sel = cap.id == state.selectedCaptionId
            drawRoundRect(
                if (sel) StarColors.Moon else StarColors.Moon.copy(alpha = 0.68f),
                Offset(x0, capTop + 2f), Size((x1 - x0).coerceAtLeast(2f), 3.5.dp.toPx()), CornerRadius(2.dp.toPx())
            )
        }

        // 点击点（顶部星点）
        project.clicks.forEach { c ->
            if (!c.enabled) return@forEach
            val x = (clamp(c.t / duration, 0.0, 1.0) * w).toFloat()
            drawCircle(StarColors.Violet300, radius = 3.dp.toPx(), center = Offset(x, top + 6.dp.toPx()))
        }

        // 标记（琥珀小旗）
        project.markers.forEach { m ->
            val x = (clamp(m.t / duration, 0.0, 1.0) * w).toFloat()
            val y = top + 1.dp.toPx()
            val path = Path().apply {
                moveTo(x, y)
                lineTo(x + 7.dp.toPx(), y + 5.dp.toPx())
                lineTo(x, y + 10.dp.toPx())
                close()
            }
            drawPath(path, StarColors.Amber)
        }

        // 播放头
        val px = (clamp(state.t / duration, 0.0, 1.0) * w).toFloat()
        drawLine(StarColors.Violet500, Offset(px, 2.dp.toPx()), Offset(px, h - 2.dp.toPx()), strokeWidth = 2.dp.toPx())
        drawCircle(StarColors.Violet500, radius = 5.5.dp.toPx(), center = Offset(px, 4.dp.toPx()))
        drawCircle(Color.White, radius = 2.4.dp.toPx(), center = Offset(px, 4.dp.toPx()))
    }
}