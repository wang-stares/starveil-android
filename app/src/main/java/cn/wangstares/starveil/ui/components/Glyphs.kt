package cn.wangstares.starveil.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 星幕自绘线性图标：1.8 线宽、圆角端点，与桌面端 lucide 图标风格保持一致。 */
enum class GlyphKind { Back, Play, Pause, Stop, Plus, Trash, Scissors, Caption, Marker, Undo, Redo, Export, Sparkle, Close, Check, Record, Music, Video, ChevronRight, Orbit, Folder, Fullscreen, Focus, ChevronDown, Frame, ExitFullscreen, Pencil, Download, Refresh, Palette, Settings, Type, Copy }

@Composable
fun Glyph(kind: GlyphKind, modifier: Modifier = Modifier, tint: Color = Color.White, size: Dp = 20.dp, filled: Boolean = false) {
    Canvas(modifier.size(size)) {
        drawGlyph(kind, tint, filled)
    }
}

private fun DrawScope.drawGlyph(kind: GlyphKind, tint: Color, filled: Boolean) {
    val w = size.width
    val h = size.height
    val sw = (w * 0.095f).coerceAtLeast(1.6f)
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(w * x, h * y)
    when (kind) {
        GlyphKind.Back -> {
            val path = Path().apply { moveTo(w * 0.58f, h * 0.18f); lineTo(w * 0.28f, h * 0.5f); lineTo(w * 0.58f, h * 0.82f) }
            drawPath(path, tint, style = stroke)
            drawLine(tint, p(0.30f, 0.5f), p(0.84f, 0.5f), sw, StrokeCap.Round)
        }
        GlyphKind.Play -> {
            val path = Path().apply { moveTo(w * 0.30f, h * 0.18f); lineTo(w * 0.82f, h * 0.5f); lineTo(w * 0.30f, h * 0.82f); close() }
            drawPath(path, tint)
        }
        GlyphKind.Pause -> {
            drawRoundRect(tint, p(0.26f, 0.2f), Size(w * 0.16f, h * 0.6f), CornerRadius(sw * 0.6f))
            drawRoundRect(tint, p(0.58f, 0.2f), Size(w * 0.16f, h * 0.6f), CornerRadius(sw * 0.6f))
        }
        GlyphKind.Stop -> drawRoundRect(tint, p(0.24f, 0.24f), Size(w * 0.52f, h * 0.52f), CornerRadius(w * 0.1f))
        GlyphKind.Record -> drawCircle(tint, radius = w * 0.26f, center = p(0.5f, 0.5f))
        GlyphKind.Plus -> {
            drawLine(tint, p(0.5f, 0.2f), p(0.5f, 0.8f), sw, StrokeCap.Round)
            drawLine(tint, p(0.2f, 0.5f), p(0.8f, 0.5f), sw, StrokeCap.Round)
        }
        GlyphKind.Close -> {
            drawLine(tint, p(0.24f, 0.24f), p(0.76f, 0.76f), sw, StrokeCap.Round)
            drawLine(tint, p(0.76f, 0.24f), p(0.24f, 0.76f), sw, StrokeCap.Round)
        }
        GlyphKind.Check -> {
            val path = Path().apply { moveTo(w * 0.2f, h * 0.54f); lineTo(w * 0.42f, h * 0.76f); lineTo(w * 0.82f, h * 0.26f) }
            drawPath(path, tint, style = stroke)
        }
        GlyphKind.Trash -> {
            drawLine(tint, p(0.18f, 0.28f), p(0.82f, 0.28f), sw, StrokeCap.Round)
            drawLine(tint, p(0.4f, 0.2f), p(0.6f, 0.2f), sw, StrokeCap.Round)
            val body = Path().apply { moveTo(w * 0.27f, 0.32f); lineTo(w * 0.32f, 0.82f); lineTo(w * 0.68f, 0.82f); lineTo(w * 0.73f, 0.32f) }
            drawPath(body, tint, style = stroke)
            drawLine(tint, p(0.43f, 0.42f), p(0.44f, 0.70f), sw * 0.8f, StrokeCap.Round)
            drawLine(tint, p(0.57f, 0.42f), p(0.56f, 0.70f), sw * 0.8f, StrokeCap.Round)
        }
        GlyphKind.Scissors -> {
            drawCircle(tint, radius = w * 0.14f, center = p(0.28f, 0.74f), style = stroke)
            drawCircle(tint, radius = w * 0.14f, center = p(0.72f, 0.74f), style = stroke)
            drawLine(tint, p(0.38f, 0.64f), p(0.78f, 0.18f), sw, StrokeCap.Round)
            drawLine(tint, p(0.62f, 0.64f), p(0.22f, 0.18f), sw, StrokeCap.Round)
        }
        GlyphKind.Caption -> {
            drawRoundRect(tint, p(0.14f, 0.22f), Size(w * 0.72f, h * 0.56f), CornerRadius(w * 0.12f), style = stroke)
            drawLine(tint, p(0.28f, 0.56f), p(0.72f, 0.56f), sw, StrokeCap.Round)
            drawLine(tint, p(0.34f, 0.42f), p(0.66f, 0.42f), sw, StrokeCap.Round)
        }
        GlyphKind.Type -> {
            drawLine(tint, p(0.2f, 0.24f), p(0.8f, 0.24f), sw, StrokeCap.Round)
            drawLine(tint, p(0.5f, 0.24f), p(0.5f, 0.78f), sw, StrokeCap.Round)
            drawLine(tint, p(0.34f, 0.8f), p(0.66f, 0.8f), sw, StrokeCap.Round)
        }
        GlyphKind.Marker -> {
            drawLine(tint, p(0.3f, 0.16f), p(0.3f, 0.86f), sw, StrokeCap.Round)
            val flag = Path().apply { moveTo(w * 0.3f, 0.2f); lineTo(w * 0.8f, 0.32f); lineTo(w * 0.3f, 0.5f); close() }
            drawPath(flag, tint)
        }
        GlyphKind.Undo, GlyphKind.Redo -> {
            val mirror = kind == GlyphKind.Redo
            fun x(v: Float) = if (mirror) 1f - v else v
            drawArc(tint, startAngle = if (mirror) 200f else -20f, sweepAngle = if (mirror) 200f else -200f, useCenter = false,
                topLeft = p(0.2f, 0.26f), size = Size(w * 0.56f, h * 0.56f), style = stroke)
            val head = Path().apply {
                moveTo(w * x(0.16f), h * 0.42f); lineTo(w * x(0.2f), h * 0.64f); lineTo(w * x(0.42f), h * 0.58f)
            }
            drawPath(head, tint, style = stroke)
        }
        GlyphKind.Export -> {
            drawLine(tint, p(0.5f, 0.68f), p(0.5f, 0.16f), sw, StrokeCap.Round)
            val head = Path().apply { moveTo(w * 0.3f, 0.36f); lineTo(w * 0.5f, 0.16f); lineTo(w * 0.7f, 0.36f) }
            drawPath(head, tint, style = stroke)
            val tray = Path().apply { moveTo(w * 0.18f, 0.56f); lineTo(w * 0.18f, 0.82f); lineTo(w * 0.82f, 0.82f); lineTo(w * 0.82f, 0.56f) }
            drawPath(tray, tint, style = stroke)
        }
        GlyphKind.Sparkle -> {
            val path = Path().apply {
                moveTo(w * 0.5f, h * 0.08f)
                quadraticTo(w * 0.58f, h * 0.42f, w * 0.92f, h * 0.5f)
                quadraticTo(w * 0.58f, h * 0.58f, w * 0.5f, h * 0.92f)
                quadraticTo(w * 0.42f, h * 0.58f, w * 0.08f, h * 0.5f)
                quadraticTo(w * 0.42f, h * 0.42f, w * 0.5f, h * 0.08f)
                close()
            }
            if (filled) drawPath(path, tint) else drawPath(path, tint, style = stroke)
        }
        GlyphKind.Music -> {
            drawCircle(tint, radius = w * 0.13f, center = p(0.3f, 0.74f), style = stroke)
            drawCircle(tint, radius = w * 0.13f, center = p(0.72f, 0.64f), style = stroke)
            drawLine(tint, p(0.42f, 0.74f), p(0.42f, 0.22f), sw, StrokeCap.Round)
            drawLine(tint, p(0.84f, 0.64f), p(0.84f, 0.16f), sw, StrokeCap.Round)
            drawLine(tint, p(0.42f, 0.24f), p(0.84f, 0.18f), sw, StrokeCap.Round)
        }
        GlyphKind.Video -> {
            drawRoundRect(tint, p(0.12f, 0.26f), Size(w * 0.54f, h * 0.48f), CornerRadius(w * 0.1f), style = stroke)
            val lens = Path().apply { moveTo(w * 0.68f, 0.44f); lineTo(w * 0.9f, 0.30f); lineTo(w * 0.9f, 0.70f); lineTo(w * 0.68f, 0.56f); close() }
            drawPath(lens, tint, style = stroke)
        }
        GlyphKind.ChevronRight -> {
            val path = Path().apply { moveTo(w * 0.36f, h * 0.2f); lineTo(w * 0.66f, h * 0.5f); lineTo(w * 0.36f, h * 0.8f) }
            drawPath(path, tint, style = stroke)
        }
        GlyphKind.Orbit -> {
            rotateAroundOval(tint, w, h, sw)
        }
        GlyphKind.Folder -> {
            val path = Path().apply {
                moveTo(w * 0.14f, h * 0.28f); lineTo(w * 0.4f, h * 0.28f); lineTo(w * 0.48f, h * 0.38f); lineTo(w * 0.86f, h * 0.38f)
                lineTo(w * 0.86f, h * 0.78f); lineTo(w * 0.14f, h * 0.78f); close()
            }
            drawPath(path, tint, style = stroke)
        }
        GlyphKind.Fullscreen -> {
            // 四角向外的取景框
            drawLine(tint, p(0.14f, 0.34f), p(0.14f, 0.14f), sw, StrokeCap.Round)
            drawLine(tint, p(0.14f, 0.14f), p(0.34f, 0.14f), sw, StrokeCap.Round)
            drawLine(tint, p(0.66f, 0.14f), p(0.86f, 0.14f), sw, StrokeCap.Round)
            drawLine(tint, p(0.86f, 0.14f), p(0.86f, 0.34f), sw, StrokeCap.Round)
            drawLine(tint, p(0.86f, 0.66f), p(0.86f, 0.86f), sw, StrokeCap.Round)
            drawLine(tint, p(0.86f, 0.86f), p(0.66f, 0.86f), sw, StrokeCap.Round)
            drawLine(tint, p(0.34f, 0.86f), p(0.14f, 0.86f), sw, StrokeCap.Round)
            drawLine(tint, p(0.14f, 0.86f), p(0.14f, 0.66f), sw, StrokeCap.Round)
        }
        GlyphKind.ExitFullscreen -> {
            drawLine(tint, p(0.14f, 0.36f), p(0.36f, 0.36f), sw, StrokeCap.Round)
            drawLine(tint, p(0.36f, 0.36f), p(0.36f, 0.14f), sw, StrokeCap.Round)
            drawLine(tint, p(0.64f, 0.14f), p(0.64f, 0.36f), sw, StrokeCap.Round)
            drawLine(tint, p(0.64f, 0.36f), p(0.86f, 0.36f), sw, StrokeCap.Round)
            drawLine(tint, p(0.86f, 0.64f), p(0.64f, 0.64f), sw, StrokeCap.Round)
            drawLine(tint, p(0.64f, 0.64f), p(0.64f, 0.86f), sw, StrokeCap.Round)
            drawLine(tint, p(0.36f, 0.86f), p(0.36f, 0.64f), sw, StrokeCap.Round)
            drawLine(tint, p(0.36f, 0.64f), p(0.14f, 0.64f), sw, StrokeCap.Round)
        }
        GlyphKind.Focus -> {
            // 准星：圆 + 四向刻度 + 中心点
            drawCircle(tint, radius = w * 0.22f, center = p(0.5f, 0.5f), style = stroke)
            drawLine(tint, p(0.5f, 0.08f), p(0.5f, 0.26f), sw, StrokeCap.Round)
            drawLine(tint, p(0.5f, 0.74f), p(0.5f, 0.92f), sw, StrokeCap.Round)
            drawLine(tint, p(0.08f, 0.5f), p(0.26f, 0.5f), sw, StrokeCap.Round)
            drawLine(tint, p(0.74f, 0.5f), p(0.92f, 0.5f), sw, StrokeCap.Round)
            drawCircle(tint, radius = w * 0.055f, center = p(0.5f, 0.5f))
        }
        GlyphKind.ChevronDown -> {
            val path = Path().apply { moveTo(w * 0.2f, h * 0.36f); lineTo(w * 0.5f, h * 0.66f); lineTo(w * 0.8f, h * 0.36f) }
            drawPath(path, tint, style = stroke)
        }
        GlyphKind.Frame -> {
            // 画幅：外框 + 对角裁切角
            drawRoundRect(tint, p(0.14f, 0.22f), Size(w * 0.72f, h * 0.56f), CornerRadius(w * 0.1f), style = stroke)
            drawLine(tint, p(0.34f, 0.32f), p(0.34f, 0.68f), sw * 0.8f, StrokeCap.Round)
            drawLine(tint, p(0.34f, 0.68f), p(0.72f, 0.68f), sw * 0.8f, StrokeCap.Round)
        }
        GlyphKind.Palette -> {
            // 调色盘：圆形盘面 + 三颗色点 + 拇指缺口
            drawCircle(tint, radius = w * 0.34f, center = p(0.5f, 0.5f), style = stroke)
            drawCircle(tint, radius = w * 0.052f, center = p(0.36f, 0.39f))
            drawCircle(tint, radius = w * 0.052f, center = p(0.58f, 0.32f))
            drawCircle(tint, radius = w * 0.052f, center = p(0.68f, 0.52f))
            drawCircle(tint, radius = w * 0.075f, center = p(0.43f, 0.64f), style = stroke)
        }
        GlyphKind.Settings -> {
            // 三组滑杆：与桌面端设置按钮一致
            val ys = floatArrayOf(0.26f, 0.5f, 0.74f)
            val knobs = floatArrayOf(0.36f, 0.64f, 0.44f)
            ys.forEachIndexed { i, y ->
                drawLine(tint, p(0.16f, y), p(0.84f, y), sw * 0.9f, StrokeCap.Round)
                drawCircle(tint, radius = w * 0.085f, center = p(knobs[i], y))
            }
        }
        GlyphKind.Pencil -> {
            // 铅笔：斜向笔身 + 笔尖短线 + 底部落笔线
            val body = Path().apply {
                moveTo(w * 0.22f, h * 0.72f)
                lineTo(w * 0.28f, h * 0.54f)
                lineTo(w * 0.64f, h * 0.18f)
                lineTo(w * 0.82f, h * 0.36f)
                lineTo(w * 0.46f, h * 0.72f)
                close()
            }
            drawPath(body, tint, style = stroke)
            drawLine(tint, p(0.58f, 0.24f), p(0.76f, 0.42f), sw * 0.8f, StrokeCap.Round)
            drawLine(tint, p(0.24f, h * 0.84f), p(0.78f, h * 0.84f), sw * 0.8f, StrokeCap.Round)
        }
        GlyphKind.Download -> {
            // 向下箭头 + 托盘
            drawLine(tint, p(0.5f, 0.14f), p(0.5f, 0.62f), sw, StrokeCap.Round)
            val head = Path().apply { moveTo(w * 0.3f, 0.44f); lineTo(w * 0.5f, 0.66f); lineTo(w * 0.7f, 0.44f) }
            drawPath(head, tint, style = stroke)
            val tray = Path().apply { moveTo(w * 0.18f, 0.6f); lineTo(w * 0.18f, 0.84f); lineTo(w * 0.82f, 0.84f); lineTo(w * 0.82f, 0.6f) }
            drawPath(tray, tint, style = stroke)
        }
        GlyphKind.Refresh -> {
            // 环形刷新箭头
            drawArc(
                tint,
                startAngle = -55f,
                sweepAngle = 285f,
                useCenter = false,
                topLeft = p(0.18f, 0.18f),
                size = Size(w * 0.64f, h * 0.64f),
                style = stroke,
            )
            val head = Path().apply { moveTo(w * 0.72f, 0.14f); lineTo(w * 0.86f, 0.36f); lineTo(w * 0.62f, 0.38f) }
            drawPath(head, tint, style = stroke)
        }
        GlyphKind.Copy -> {
            drawRoundRect(tint, p(0.16f, 0.30f), Size(w * 0.50f, h * 0.54f), CornerRadius(w * 0.10f), style = stroke)
            val back = Path().apply {
                moveTo(w * 0.32f, h * 0.24f)
                lineTo(w * 0.32f, h * 0.18f)
                lineTo(w * 0.82f, h * 0.18f)
                lineTo(w * 0.82f, h * 0.66f)
                lineTo(w * 0.70f, h * 0.66f)
            }
            drawPath(back, tint, style = stroke)
        }

    }
}

private fun DrawScope.rotateAroundOval(tint: Color, w: Float, h: Float, sw: Float) {
    val c = Offset(w * 0.5f, h * 0.5f)
    drawCircle(tint, radius = w * 0.12f, center = c)
    drawOval(
        tint,
        topLeft = Offset(w * 0.08f, h * 0.28f),
        size = Size(w * 0.84f, h * 0.44f),
        style = Stroke(sw),
    )
}