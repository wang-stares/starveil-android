package cn.wangstares.starveil.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import cn.wangstares.starveil.core.StageLayout
import cn.wangstares.starveil.core.VisibleRect
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.computeLayout
import cn.wangstares.starveil.core.hexRgb
import cn.wangstares.starveil.core.smoothstep
import cn.wangstares.starveil.core.visibleRect
import cn.wangstares.starveil.core.zoomAt
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 离线导出用的逐帧合成器（Android Canvas 软件渲染）。
 * 背景、阴影、圆角裁剪、玻璃描边、点击涟漪、双语字幕的几何与 Windows 端 exporter.rs 对齐。
 */
class FrameRenderer(private val project: Project, val width: Int, val height: Int) {

    private val scene: Scene = project.scene
    val layout: StageLayout
    private val bg: Bitmap
    private val contentPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val text2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val clipPath = Path()
    private val srcRect = RectF()
    private val dstRect = RectF()
    private val matrix = Matrix()
    private val srcAspect: Double

    init {
        val sw = project.asset.width.coerceAtLeast(16)
        val sh = project.asset.height.coerceAtLeast(16)
        srcAspect = sw.toDouble() / sh.toDouble()
        layout = computeLayout(width, height, scene, srcAspect)
        bg = buildBackground(width, height, scene)
        clipPath.addRoundRect(
            RectF(layout.x.toFloat(), layout.y.toFloat(), (layout.x + layout.w).toFloat(), (layout.y + layout.h).toFloat()),
            layout.radius.toFloat(), layout.radius.toFloat(), Path.Direction.CW
        )
    }

    fun render(canvas: Canvas, srcT: Double, timelineT: Double, source: Bitmap?) {
        canvas.drawBitmap(bg, 0f, 0f, null)
        val l = layout
        drawShadow(canvas, l)

        val sample = zoomAt(srcT, project.clicks, project.zoom)
        val vis = visibleRect(sample)

        // 画面内容：从源帧按 visibleRect 裁剪并缩放到内容框
        if (source != null && source.width > 0 && source.height > 0) {
            canvas.save()
            canvas.clipPath(clipPath)
            srcRect.set(
                (vis.x * source.width).toFloat(),
                (vis.y * source.height).toFloat(),
                ((vis.x + vis.w) * source.width).toFloat(),
                ((vis.y + vis.h) * source.height).toFloat(),
            )
            dstRect.set(l.x.toFloat(), l.y.toFloat(), (l.x + l.w).toFloat(), (l.y + l.h).toFloat())
            matrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL)
            canvas.drawBitmap(source, matrix, contentPaint)
            canvas.restore()
        }

        // 玻璃描边
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = max(1f, width * 0.0012f)
        shapePaint.color = Color.argb(0x1A, 255, 255, 255)
        canvas.drawPath(clipPath, shapePaint)

        // 点击涟漪（裁剪在内容圆角内）
        if (scene.showClicks) {
            canvas.save()
            canvas.clipPath(clipPath)
            drawRipples(canvas, srcT, vis, l)
            canvas.restore()
        }

        // 字幕
        drawCaptions(canvas, timelineT)
    }

    /* ------------------------------ 阴影 ------------------------------ */

    private fun drawShadow(canvas: Canvas, l: StageLayout) {
        if (l.shadowAlpha <= 0.004) return
        val n = 14
        val ext = max(1.0, l.shadowBlur * 1.7)
        val dy = l.shadowOffsetY
        shapePaint.style = Paint.Style.FILL
        // 由外向内叠加柔化阴影（离边缘越远越淡）
        var prevA = 0.0
        val alphas = DoubleArray(n)
        for (k in 1..n) {
            val target = l.shadowAlpha * ((n - k + 1).toDouble() / n).pow(2.0)
            val a = if (k == 1) target else 1.0 - (1.0 - target) / (1.0 - prevA)
            alphas[k - 1] = a.coerceIn(0.0, 1.0)
            prevA = target
        }
        for (k in n downTo 1) {
            val e = ext * (k - 1).toDouble() / n.toDouble()
            shapePaint.color = Color.argb((alphas[k - 1] * 255).roundToInt().coerceIn(0, 255), 2, 1, 8)
            canvas.drawRoundRect(
                (l.x - e).toFloat(), (l.y + dy - e).toFloat(), (l.x + l.w + e).toFloat(), (l.y + l.h + dy + e).toFloat(),
                (l.radius + e).toFloat(), (l.radius + e).toFloat(), shapePaint
            )
        }
    }

    /* ------------------------------ 涟漪 ------------------------------ */

    private fun drawRipples(canvas: Canvas, srcT: Double, vis: VisibleRect, l: StageLayout) {
        val unit = if (l.w / srcAspect > l.h) l.h else l.w / srcAspect
        for (c in project.clicks) {
            if (!c.enabled) continue
            val dt = srcT - c.t
            if (dt < 0.0 || dt > 0.72) continue
            if (c.x < vis.x || c.x > vis.x + vis.w || c.y < vis.y || c.y > vis.y + vis.h) continue
            val nx = (c.x - vis.x) / vis.w
            val ny = (c.y - vis.y) / vis.h
            if (nx < -0.08 || nx > 1.08 || ny < -0.08 || ny > 1.08) continue
            val p = clamp(dt / 0.72, 0.0, 1.0)
            val eased = 1.0 - (1.0 - p).pow(3)
            val alpha = (1.0 - p).pow(1.4)
            val cx = (l.x + nx * l.w).toFloat()
            val cy = (l.y + ny * l.h).toFloat()
            val ringR = ((0.014 + 0.05 * eased) * unit).toFloat()
            val ringLw = max(1.5, unit * 0.0075).toFloat()
            // 内圈柔光
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = Color.argb((0.14 * alpha * 255).roundToInt().coerceIn(0, 255), 190, 168, 255)
            canvas.drawCircle(cx, cy, ringR * 0.55f, shapePaint)
            // 外环
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = ringLw
            shapePaint.color = Color.argb((0.85 * alpha * 255).roundToInt().coerceIn(0, 255), 232, 220, 255)
            canvas.drawCircle(cx, cy, ringR, shapePaint)
            // 中心星点
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = Color.argb((0.95 * alpha * 255).roundToInt().coerceIn(0, 255), 255, 250, 240)
            canvas.drawCircle(cx, cy, (unit * 0.011).toFloat(), shapePaint)
        }
    }

    /* ------------------------------ 字幕 ------------------------------ */

    private fun drawCaptions(canvas: Canvas, timelineT: Double) {
        val wf = width.toFloat()
        val hf = height.toFloat()
        for (cap in project.captions) {
            if (timelineT < cap.start || timelineT > cap.end) continue
            val enter = smoothstep(cap.start, cap.start + 0.18, timelineT)
            val exit = 1.0 - smoothstep(cap.end - 0.16, cap.end, timelineT)
            val alpha = clamp(enter * exit, 0.0, 1.0)
            if (alpha <= 0.001) continue
            val offsetY = ((1.0 - enter) * height * 0.012).toFloat()
            val fs = (height * scene.captionSize / 100.0).roundToInt().coerceAtLeast(10).toFloat()
            val fs2 = fs * 0.68f
            val text2 = cap.text2?.trim().orEmpty()
            val has2 = text2.isNotEmpty()

            textPaint.textSize = fs
            text2Paint.textSize = fs2
            var w1 = textPaint.measureText(cap.text)
            var w2 = if (has2) text2Paint.measureText(text2) else 0f
            val padX = fs * 0.55f
            val padY = fs * 0.30f
            val lineH1 = fs * 1.22f
            val lineH2 = fs2 * 1.35f
            val boxW = min(wf * 0.92f, max(w1, w2) + padX * 2f)
            val boxH = padY * 2f + lineH1 + (if (has2) lineH2 * 0.92f else 0f)
            val cx = wf / 2f
            val bottom = hf * (scene.captionBottom / 100.0).toFloat()
            val bx = cx - boxW / 2f
            val by = bottom - boxH + offsetY

            val col = hexRgb(scene.captionColor)
            val aBox = clamp(scene.captionBg / 100.0, 0.0, 1.0) * alpha
            if (aBox > 0.005) {
                shapePaint.style = Paint.Style.FILL
                shapePaint.color = Color.argb((aBox * 255).roundToInt().coerceIn(0, 255), 9, 7, 18)
                val r = fs * 0.26f
                canvas.drawRoundRect(bx, by, bx + boxW, by + boxH, r, r, shapePaint)
            }
            // 玻璃描边
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = max(1f, hf * 0.0014f)
            shapePaint.color = Color.argb((0.08 * alpha * 255).roundToInt().coerceIn(0, 255), 255, 255, 255)
            canvas.drawRoundRect(bx, by, bx + boxW, by + boxH, fs * 0.26f, fs * 0.26f, shapePaint)

            // 主行（超宽时按比例缩小字号）
            val maxTextW = wf * 0.88f
            val mainSize = if (w1 > maxTextW && w1 > 0f) fs * (maxTextW / w1) else fs
            textPaint.textSize = mainSize
            w1 = textPaint.measureText(cap.text)
            val fm1 = textPaint.fontMetrics
            val centerY1 = by + padY + lineH1 * 0.46f
            val baseline1 = centerY1 - (fm1.ascent + fm1.descent) / 2f
            textPaint.color = Color.argb((alpha * 255).roundToInt().coerceIn(0, 255), col[0].toInt(), col[1].toInt(), col[2].toInt())
            canvas.drawText(cap.text, cx, baseline1, textPaint)

            if (has2) {
                val secSize = if (w2 > maxTextW && w2 > 0f) fs2 * (maxTextW / w2) else fs2
                text2Paint.textSize = secSize
                val fm2 = text2Paint.fontMetrics
                val centerY2 = by + padY + lineH1 + lineH2 * 0.42f
                val baseline2 = centerY2 - (fm2.ascent + fm2.descent) / 2f
                text2Paint.color = Color.argb((alpha * 0.82 * 255).roundToInt().coerceIn(0, 255), col[0].toInt(), col[1].toInt(), col[2].toInt())
                canvas.drawText(text2, cx, baseline2, text2Paint)
            }
        }
    }

    companion object {
        /** 预计算整幅背景（线性渐变 + 两处径向光晕）。 */
        fun buildBackground(w: Int, h: Int, scene: Scene): Bitmap {
            val c0 = hexRgb(scene.bgFrom)
            val c1 = hexRgb(scene.bgTo)
            val wf = w.toDouble()
            val hf = h.toDouble()
            val rad = Math.toRadians(scene.bgAngle - 90.0)
            val dx = cos(rad)
            val dy = sin(rad)
            val half = max(wf, hf) * 0.62
            val cx = wf / 2.0
            val cy = hf / 2.0
            val maxSide = max(wf, hf)
            val gx = wf * 0.78
            val gy = hf * 0.16
            val gr = maxSide * 0.55
            val mx = wf * 0.08
            val my = hf * 0.96
            val mr = maxSide * 0.42
            val pixels = IntArray(w * h)
            var idx = 0
            for (y in 0 until h) {
                val py = y + 0.5
                for (x in 0 until w) {
                    val px = x + 0.5
                    val t = clamp(((px - cx) * dx + (py - cy) * dy) / (2.0 * half) + 0.5, 0.0, 1.0)
                    var r = c0[0] + (c1[0] - c0[0]) * t
                    var g = c0[1] + (c1[1] - c0[1]) * t
                    var b = c0[2] + (c1[2] - c0[2]) * t
                    val d = hypot(px - gx, py - gy)
                    if (d < gr) {
                        val k = 1.0 - d / gr
                        val a = if (k > 0.5) 0.16 + (0.04 - 0.16) * ((k - 0.5) / 0.5) else 0.04 * (k / 0.5)
                        r = r * (1 - a) + 155.0 * a
                        g = g * (1 - a) + 123.0 * a
                        b = b * (1 - a) + 255.0 * a
                    }
                    val dm = hypot(px - mx, py - my)
                    if (dm < mr) {
                        val a = 0.07 * (1.0 - dm / mr).pow(2)
                        r = r * (1 - a) + 244.0 * a
                        g = g * (1 - a) + 230.0 * a
                        b = b * (1 - a) + 198.0 * a
                    }
                    pixels[idx++] = Color.rgb(
                        r.roundToInt().coerceIn(0, 255),
                        g.roundToInt().coerceIn(0, 255),
                        b.roundToInt().coerceIn(0, 255),
                    )
                }
            }
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
