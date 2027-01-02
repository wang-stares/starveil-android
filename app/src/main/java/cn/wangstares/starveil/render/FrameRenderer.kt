package cn.wangstares.starveil.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import cn.wangstares.starveil.core.ColorGrade
import cn.wangstares.starveil.core.StageLayout
import cn.wangstares.starveil.core.clampAssetIndex
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.TimelineHit
import cn.wangstares.starveil.core.TransitionState
import cn.wangstares.starveil.core.VisibleRect
import cn.wangstares.starveil.core.animationAt
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.computeLayout
import cn.wangstares.starveil.core.effectiveSourceRect
import cn.wangstares.starveil.core.hexRgb
import cn.wangstares.starveil.core.rotationCoverScale
import cn.wangstares.starveil.core.sanitizeCrop
import cn.wangstares.starveil.core.smoothstep
import cn.wangstares.starveil.core.titleAnimState
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.core.visibleRect
import cn.wangstares.starveil.core.zoomAt
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** 单个活动片段的位图帧。 */
data class ClipInput(val hit: TimelineHit, val source: Bitmap?)

/**
 * 离线导出用的逐帧合成器（Android Canvas 软件渲染）。
 * 背景、阴影、圆角裁剪、玻璃描边、点击涟漪、双语字幕的几何与 Windows 端 exporter.rs 对齐。
 * 支持片段裁剪 / 旋转 / 入出场动画与双片段转场。
 */
class FrameRenderer(
    private val project: Project,
    val width: Int,
    val height: Int,
    private val bgDir: File? = null,
) {

    private val scene: Scene = project.scene
    private val contentPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val gradePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorGrade.matrix(scene)?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val text2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleShapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noisePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var noiseTile: Bitmap? = null
    private val noiseMatrix = Matrix()
    private val noiseTileSize = max(width, height).coerceIn(512, 1920)
    private val srcRect = RectF()
    private val dstRect = RectF()
    private val matrix = Matrix()
    private val bgImage: Bitmap? = loadBackgroundImage()

    private data class AssetStage(
        val asset: Asset,
        val aspect: Double,
        val layout: StageLayout,
        val bg: Bitmap,
        val clipPath: Path,
    )

    // 多素材工程里不同素材可能有不同宽高比：背景、样机底图与圆角裁剪按素材下标分别缓存（与桌面 v0.18.7 一致）
    private val stages = HashMap<Int, AssetStage>()

    private fun loadBackgroundImage(): Bitmap? {
        val name = scene.bgImage.trim()
        val dir = bgDir ?: return null
        if (name.isEmpty() || name.contains("..") || name.contains("/") || name.contains("\\")) return null
        val img = runCatching { BitmapFactory.decodeFile(File(dir, name).absolutePath) }.getOrNull() ?: return null
        if (img.width <= 0 || img.height <= 0) {
            img.recycle()
            return null
        }
        return img
    }

    private fun stageFor(assetIndex: Int): AssetStage {
        val assets = projectAssets(project)
        val idx = clampAssetIndex(assetIndex, assets)
        stages[idx]?.let { return it }
        val asset = assets.getOrElse(idx) { project.asset }
        val sw = asset.width.coerceAtLeast(16)
        val sh = asset.height.coerceAtLeast(16)
        val aspect = sw.toDouble() / sh.toDouble()
        val l = computeLayout(width, height, scene, aspect)
        val bg = buildBackground(width, height, scene)
        bgImage?.let { drawBackgroundImage(Canvas(bg), it) }
        val baseCanvas = Canvas(bg)
        drawShadow(baseCanvas, l)
        drawFrameBack(baseCanvas, l)
        val path = Path().apply {
            addRoundRect(
                RectF(l.x.toFloat(), l.y.toFloat(), (l.x + l.w).toFloat(), (l.y + l.h).toFloat()),
                l.radius.toFloat(), l.radius.toFloat(), Path.Direction.CW
            )
        }
        return AssetStage(asset, aspect, l, bg, path).also { stages[idx] = it }
    }

    /** 自定义背景图片：等比铺满画布（cover）并居中裁切，与桌面预览 / 导出规则一致。 */
    private fun drawBackgroundImage(canvas: Canvas, img: Bitmap) {
        val scale = max(width.toFloat() / img.width, height.toFloat() / img.height)
        val cropW = (width / scale).coerceAtMost(img.width.toFloat())
        val cropH = (height / scale).coerceAtMost(img.height.toFloat())
        val sx = (img.width - cropW) / 2f
        val sy = (img.height - cropH) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        srcRect.set(sx, sy, sx + cropW, sy + cropH)
        dstRect.set(0f, 0f, width.toFloat(), height.toFloat())
        matrix.reset()
        matrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL)
        canvas.drawBitmap(img, matrix, paint)
    }

    /** 兼容旧调用：单片段渲染（无转场、无动画）。 */
    fun render(canvas: Canvas, srcT: Double, timelineT: Double, source: Bitmap?) {
        val idx = project.segments.indexOfFirst { srcT >= it.start && srcT <= it.end }.let { if (it < 0) 0 else it }
        val seg = project.segments.getOrNull(idx)
        if (seg == null) {
            render(canvas, timelineT, emptyList(), null)
            return
        }
        val hit = TimelineHit(idx, srcT, srcT - seg.start, seg.id, srcT - seg.start, null, maxOf(0, seg.assetIndex))
        render(canvas, timelineT, listOf(ClipInput(hit, source)), null)
    }

    /**
     * 合成一帧：背景 + 片段图层（转场中叠加 prev/next）+ 字幕。
     */
    fun render(canvas: Canvas, timelineT: Double, clips: List<ClipInput>, transition: TransitionState?) {
        canvas.drawBitmap(stageFor(clips.lastOrNull()?.hit?.assetIndex ?: 0).bg, 0f, 0f, null)
        val w = width.toFloat()
        val h = height.toFloat()
        if (transition != null && clips.size >= 2) {
            val prev = clips[0]
            val next = clips[clips.size - 1]
            val p = clamp(transition.progress, 0.0, 1.0)
            when (transition.type) {
                "dissolve" -> {
                    renderClipLayer(canvas, prev, timelineT)
                    canvas.saveLayerAlpha(0f, 0f, w, h, (p * 255.0).roundToInt().coerceIn(0, 255))
                    renderClipLayer(canvas, next, timelineT)
                    canvas.restore()
                }
                "black", "white" -> {
                    if (p < 0.5) {
                        renderClipLayer(canvas, prev, timelineT)
                        val a = (p * 2.0 * 255.0).roundToInt().coerceIn(0, 255)
                        if (a > 0) {
                            shapePaint.shader = null
                            shapePaint.style = Paint.Style.FILL
                            shapePaint.alpha = 255
                            shapePaint.color = if (transition.type == "black") Color.argb(a, 0, 0, 0) else Color.argb(a, 255, 255, 255)
                            canvas.drawRect(0f, 0f, w, h, shapePaint)
                        }
                    } else {
                        renderClipLayer(canvas, next, timelineT)
                        val a = ((1.0 - p) * 2.0 * 255.0).roundToInt().coerceIn(0, 255)
                        if (a > 0) {
                            shapePaint.shader = null
                            shapePaint.style = Paint.Style.FILL
                            shapePaint.alpha = 255
                            shapePaint.color = if (transition.type == "black") Color.argb(a, 0, 0, 0) else Color.argb(a, 255, 255, 255)
                            canvas.drawRect(0f, 0f, w, h, shapePaint)
                        }
                    }
                }
                "push-left", "push-right" -> {
                    val dir = if (transition.type == "push-left") 1.0 else -1.0
                    canvas.save()
                    canvas.translate((-dir * p * w).toFloat(), 0f)
                    renderClipLayer(canvas, prev, timelineT)
                    canvas.restore()
                    canvas.save()
                    canvas.translate((dir * (1.0 - p) * w).toFloat(), 0f)
                    renderClipLayer(canvas, next, timelineT)
                    canvas.restore()
                }
                else -> renderClipLayer(canvas, next, timelineT)
            }
        } else {
            val hit = clips.lastOrNull()
            if (hit != null) renderClipLayer(canvas, hit, timelineT)
        }
        // 字幕在转场之外只画一次，避免重影
        drawCaptions(canvas, timelineT)
        // 独立标题图层叠在画面与字幕之上
        drawTitles(canvas, timelineT)
    }

    /** 渲染单个片段图层：底图（背景+阴影+背框）+ 裁剪/旋转/动画后的画面 + 质感 + 涟漪 + 描边 + 前框。 */
    private fun renderClipLayer(canvas: Canvas, clip: ClipInput, timelineT: Double) {
        val seg = project.segments.getOrNull(clip.hit.index) ?: return
        val hit = clip.hit
        val st = stageFor(hit.assetIndex)
        canvas.drawBitmap(st.bg, 0f, 0f, null)
        val l = st.layout
        val source = clip.source
        val anim = animationAt(seg, hit.localOut, width.toDouble(), height.toDouble())
        val alphaAnim = clamp(anim.alpha, 0.0, 1.0)
        val sample = zoomAt(hit.sourceT, project.clicks, project.zoom, timelineT, timelineDuration(project), hit.assetIndex)
        val vis = visibleRect(sample)
        val crop = sanitizeCrop(seg.crop)
        val eff = effectiveSourceRect(crop, vis)

        val x = l.x
        val y = l.y
        val cw = l.w
        val ch = l.h
        val sw = st.asset.width.coerceAtLeast(16).toDouble()
        val sh = st.asset.height.coerceAtLeast(16).toDouble()
        val cropAspect = maxOf(1.0, eff.w * sw) / maxOf(1.0, eff.h * sh)
        var vw = cw
        var vh = cw / cropAspect
        if (vh > ch) {
            vh = ch
            vw = ch * cropAspect
        }
        val vx = x + (cw - vw) / 2.0
        val vy = y + (ch - vh) / 2.0
        val cx = x + cw / 2.0
        val cy = y + ch / 2.0
        val rotScale = if (kotlin.math.abs(seg.rotation) > 1e-6) rotationCoverScale(seg.rotation, cropAspect) else 1.0

        // 内容层（可能带淡入/淡出透明度）
        val useLayerAlpha = alphaAnim < 0.999
        if (useLayerAlpha) {
            canvas.saveLayerAlpha(
                (x - 2).toFloat(), (y - 2).toFloat(), (x + cw + 2).toFloat(), (y + ch + 2).toFloat(),
                (alphaAnim * 255.0).roundToInt().coerceIn(0, 255)
            )
        }
        canvas.save()
        canvas.clipPath(st.clipPath)
        // 深色底衬（裁剪比例与画布不一致时露出的部分）
        shapePaint.shader = null
        shapePaint.style = Paint.Style.FILL
        shapePaint.alpha = 255
        shapePaint.color = parseColor("#0B0913")
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + cw).toFloat(), (y + ch).toFloat(), shapePaint)

        // 入场 / 出场动画：内容框内缩放与位移
        canvas.save()
        canvas.translate((cx + anim.dx).toFloat(), (cy + anim.dy).toFloat())
        canvas.scale(anim.scale.coerceAtLeast(1e-4).toFloat(), anim.scale.coerceAtLeast(1e-4).toFloat())
        canvas.translate((-cx).toFloat(), (-cy).toFloat())

        if (source != null && source.width > 0 && source.height > 0) {
            canvas.save()
            canvas.translate(cx.toFloat(), cy.toFloat())
            canvas.scale(if (scene.flipH) -1f else 1f, if (scene.flipV) -1f else 1f)
            if (kotlin.math.abs(seg.rotation) > 1e-6) {
                canvas.rotate(seg.rotation.toFloat())
                canvas.scale(rotScale.toFloat(), rotScale.toFloat())
            }
            canvas.translate((-cx).toFloat(), (-cy).toFloat())
            srcRect.set(
                (eff.x * source.width).toFloat(),
                (eff.y * source.height).toFloat(),
                ((eff.x + eff.w) * source.width).toFloat(),
                ((eff.y + eff.h) * source.height).toFloat(),
            )
            dstRect.set(vx.toFloat(), vy.toFloat(), (vx + vw).toFloat(), (vy + vh).toFloat())
            matrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL)
            canvas.drawBitmap(source, matrix, gradePaint)
            canvas.restore()
        }

        // 画面质感与点击涟漪跟随动画 / 裁剪 / 旋转
        drawContentEffects(canvas, hit.sourceT, eff, l, hit.assetIndex)
        if (scene.showClicks && source != null) {
            drawRipples(canvas, hit.sourceT, eff, l, hit.assetIndex, vx, vy, vw, vh, cx, cy, seg.rotation, rotScale)
        }
        canvas.restore()
        canvas.restore()

        if (useLayerAlpha) canvas.restore()

        // 玻璃描边
        shapePaint.shader = null
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = max(1f, width * 0.0012f)
        shapePaint.color = Color.argb((0x1A * alphaAnim).roundToInt().coerceIn(0, 255), 255, 255, 255)
        shapePaint.alpha = 255
        canvas.drawPath(st.clipPath, shapePaint)

        // 手机灵动岛与 Home 指示条
        drawFrameFront(canvas, l)
    }

    /* ------------------------------ 镜头质感 ------------------------------ */

    private fun drawContentEffects(canvas: Canvas, srcT: Double, vis: VisibleRect, l: StageLayout, currentAssetIndex: Int = 0) {
        val x = l.x.toFloat()
        val y = l.y.toFloat()
        val w = l.w.toFloat()
        val h = l.h.toFloat()

        if (scene.vignette > 0.5) {
            val maxA = (scene.vignette / 100.0 * 0.72 * 255.0).roundToInt().coerceIn(0, 255)
            val rMax = (0.5 * hypot(w.toDouble(), h.toDouble())).toFloat().coerceAtLeast(1f)
            val cx = x + w / 2f
            val cy = y + h / 2f
            shapePaint.shader = RadialGradient(
                cx, cy, rMax,
                intArrayOf(
                    0,
                    0,
                    Color.argb((maxA * 0.347).roundToInt().coerceIn(0, 255), 0, 0, 0),
                    Color.argb((maxA * 0.80).roundToInt().coerceIn(0, 255), 0, 0, 0),
                    Color.argb(maxA, 0, 0, 0),
                    Color.argb(maxA, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.247f, 0.5f, 0.7f, 0.885f, 1f),
                Shader.TileMode.CLAMP,
            )
            shapePaint.style = Paint.Style.FILL
            shapePaint.alpha = 255
            canvas.drawRect(x, y, x + w, y + h, shapePaint)
            shapePaint.shader = null
        }

        if (scene.spotlight > 0.5) {
            val spot = activeSpotlight(srcT, vis, currentAssetIndex)
            if (spot != null) {
                val (nx, ny, fade) = spot
                val strength = scene.spotlight / 100.0 * 0.68 * fade
                val cx = x + nx * w
                val cy = y + ny * h
                val radius = min(w, h) * 0.34f
                shapePaint.shader = RadialGradient(
                    cx, cy, radius * 2.05f,
                    intArrayOf(
                        0,
                        0,
                        Color.argb((strength * 0.5 * 255).roundToInt().coerceIn(0, 255), 0, 0, 0),
                        Color.argb((strength * 255).roundToInt().coerceIn(0, 255), 0, 0, 0),
                        Color.argb((strength * 255).roundToInt().coerceIn(0, 255), 0, 0, 0),
                    ),
                    floatArrayOf(0f, 0.488f, 0.732f, 0.976f, 1f),
                    Shader.TileMode.CLAMP,
                )
                shapePaint.style = Paint.Style.FILL
                shapePaint.alpha = 255
                canvas.drawRect(x, y, x + w, y + h, shapePaint)
                shapePaint.shader = null
            }
        }

        if (scene.grain > 0.5) {
            val tile = ensureNoiseTile() ?: return
            val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val ox = (kotlin.math.floor(srcT * 1000.0).toLong() % noiseTileSize.toLong()).toFloat()
            noiseMatrix.reset()
            noiseMatrix.setTranslate(ox, 0f)
            shader.setLocalMatrix(noiseMatrix)
            noisePaint.shader = shader
            noisePaint.alpha = (scene.grain / 100.0 * 24.0).roundToInt().coerceIn(0, 255)
            canvas.drawRect(x, y, x + w, y + h, noisePaint)
            noisePaint.shader = null
        }
    }

    private fun ensureNoiseTile(): Bitmap? {
        noiseTile?.let { return it }
        val size = noiseTileSize
        val tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val rnd = java.util.Random(20261230L)
        for (i in pixels.indices) {
            val white = rnd.nextBoolean()
            pixels[i] = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
        tile.setPixels(pixels, 0, size, 0, 0, size, size)
        noiseTile = tile
        return tile
    }

    private data class Spot(val nx: Float, val ny: Float, val fade: Double)

    private fun activeSpotlight(srcT: Double, vis: VisibleRect, assetIndex: Int): Spot? {
        var best: ClickEvent? = null
        var bestDt = 0.0
        for (c in project.clicks) {
            if (!c.enabled || c.assetIndex != assetIndex) continue
            val dt = srcT - c.t
            if (dt < 0.0 || dt > 1.2) continue
            if (best == null || c.t > best.t) {
                best = c
                bestDt = dt
            }
        }
        val c = best ?: return null
        val fade = smoothstep(0.0, 0.12, bestDt) * (1.0 - smoothstep(0.75, 1.2, bestDt))
        if (fade <= 0.002) return null
        val nx = ((c.x - vis.x) / max(1e-4, vis.w)).toFloat()
        val ny = ((c.y - vis.y) / max(1e-4, vis.h)).toFloat()
        if (nx < -0.25f || nx > 1.25f || ny < -0.25f || ny > 1.25f) return null
        return Spot(nx, ny, fade)
    }

    /* ------------------------------ 场景外框 ------------------------------ */

    private fun parseColor(hex: String): Int = runCatching { Color.parseColor(hex) }.getOrDefault(Color.BLACK)

    private fun drawFrameBack(canvas: Canvas, l: StageLayout) {
        val f = l.frame
        if (f == "none") return
        val o = l.outer
        val left = o.x.toFloat()
        val top = o.y.toFloat()
        val right = (o.x + o.w).toFloat()
        val bottom = (o.y + o.h).toFloat()
        val rad = l.outerRadius.toFloat()
        val body = parseColor(
            when (f) {
                "window-light" -> "#F2F4F9"
                "window-dark" -> "#1D202B"
                "browser-light" -> "#E9EDF5"
                "browser-dark" -> "#202431"
                else -> "#111318"
            }
        )
        shapePaint.shader = null
        shapePaint.style = Paint.Style.FILL
        shapePaint.alpha = 255
        shapePaint.color = body
        canvas.drawRoundRect(left, top, right, bottom, rad, rad, shapePaint)

        if (f == "phone" || f == "tablet") {
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = max(1f, l.minSide.toFloat() * 0.002f)
            shapePaint.color = Color.argb(36, 255, 255, 255)
            canvas.drawRoundRect(left + 0.5f, top + 0.5f, right - 0.5f, bottom - 0.5f, rad, rad, shapePaint)
        }

        val bar = l.barHeight.toFloat()
        if (bar > 0f) {
            val cy = top + bar * 0.5f
            val dr = max(2f, l.minSide.toFloat() * 0.0062f)
            val gap = max(dr * 2.6f, l.minSide.toFloat() * 0.018f)
            val startX = left + bar * 0.62f + dr
            val dots = intArrayOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt())
            val ringW = max(0.6f, l.minSide.toFloat() * 0.0007f)
            shapePaint.style = Paint.Style.FILL
            for (i in dots.indices) {
                val cx = startX + i * gap
                shapePaint.color = Color.argb(41, 0, 0, 0)
                canvas.drawCircle(cx, cy, dr + ringW, shapePaint)
                shapePaint.color = dots[i]
                canvas.drawCircle(cx, cy, dr, shapePaint)
            }
            if (f.startsWith("browser")) {
                val light = f == "browser-light"
                val ax = left + o.w.toFloat() * 0.2f
                val aw = o.w.toFloat() * 0.6f
                val ah = bar * 0.56f
                val ay = top + bar * 0.22f
                shapePaint.style = Paint.Style.FILL
                shapePaint.color = if (light) Color.WHITE else Color.parseColor("#141722")
                canvas.drawRoundRect(ax, ay, ax + aw, ay + ah, ah * 0.5f, ah * 0.5f, shapePaint)
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = max(1f, l.minSide.toFloat() * 0.001f)
                shapePaint.color = if (light) Color.argb(26, 20, 30, 50) else Color.argb(20, 255, 255, 255)
                canvas.drawRoundRect(ax, ay, ax + aw, ay + ah, ah * 0.5f, ah * 0.5f, shapePaint)
                shapePaint.style = Paint.Style.FILL
                shapePaint.color = if (light) parseColor("#A6B2C6") else parseColor("#5B667A")
                canvas.drawCircle(ax + ah * 0.58f, ay + ah * 0.5f, ah * 0.13f, shapePaint)
            }
        }
        if (f == "tablet") {
            val portrait = l.w <= l.h
            val cx = if (portrait) (l.x + l.w / 2.0).toFloat() else (l.x - l.bezel / 2.0).toFloat()
            val cy = if (portrait) (l.y - l.bezel / 2.0).toFloat() else (l.y + l.h / 2.0).toFloat()
            val cr = max(1.5f, l.bezel.toFloat() * 0.3f)
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = Color.parseColor("#262B38")
            canvas.drawCircle(cx, cy, cr, shapePaint)
            shapePaint.color = Color.parseColor("#0C1220")
            canvas.drawCircle(cx, cy, cr * 0.45f, shapePaint)
        }
        shapePaint.alpha = 255
        shapePaint.shader = null
        shapePaint.style = Paint.Style.FILL
    }

    private fun drawFrameFront(canvas: Canvas, l: StageLayout) {
        if (l.frame != "phone") return
        val cxf = l.x.toFloat()
        val cyf = l.y.toFloat()
        val cwf = l.w.toFloat()
        val chf = l.h.toFloat()
        val portrait = l.w <= l.h
        val margin = min(cwf, chf) * 0.02f
        val px: Float
        val py: Float
        val pw: Float
        val ph: Float
        if (portrait) {
            pw = cwf * 0.25f
            ph = max(6f, min(cwf * 0.07f, chf * 0.045f))
            px = cxf + (cwf - pw) / 2f
            py = cyf + margin
        } else {
            ph = chf * 0.25f
            pw = max(6f, min(chf * 0.07f, cwf * 0.045f))
            px = cxf + margin
            py = cyf + (chf - ph) / 2f
        }
        shapePaint.shader = null
        shapePaint.style = Paint.Style.FILL
        shapePaint.alpha = 255
        shapePaint.color = Color.parseColor("#050608")
        val pr = min(pw, ph) / 2f
        canvas.drawRoundRect(px, py, px + pw, py + ph, pr, pr, shapePaint)
        val m = min(pw, ph)
        shapePaint.color = Color.argb(128, 54, 72, 110)
        canvas.drawCircle(px + pw - m * 0.62f, py + ph * 0.5f, m * 0.16f, shapePaint)
        val hh = max(2f, min(cwf, chf) * 0.005f)
        val hw = min(cwf * 0.34f, cwf - margin * 2f)
        val hx = cxf + (cwf - hw) / 2f
        val hy = cyf + chf - margin - hh
        shapePaint.color = Color.argb(158, 255, 255, 255)
        canvas.drawRoundRect(hx, hy, hx + hw, hy + hh, hh * 0.5f, hh * 0.5f, shapePaint)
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
            val o = l.outer
            canvas.drawRoundRect(
                (o.x - e).toFloat(), (o.y + dy - e).toFloat(), (o.x + o.w + e).toFloat(), (o.y + o.h + dy + e).toFloat(),
                (l.outerRadius + e).toFloat(), (l.outerRadius + e).toFloat(), shapePaint
            )
        }
    }

    /* ------------------------------ 涟漪 ------------------------------ */

    private fun drawRipples(
        canvas: Canvas,
        srcT: Double,
        eff: VisibleRect,
        l: StageLayout,
        assetIndex: Int,
        vx: Double,
        vy: Double,
        vw: Double,
        vh: Double,
        cx: Double,
        cy: Double,
        rotationDeg: Double,
        rotScale: Double,
    ) {
        val unit = min(vw, vh)
        val rad = rotationDeg * Math.PI / 180.0
        val cosR = kotlin.math.cos(rad)
        val sinR = kotlin.math.sin(rad)
        for (c in project.clicks) {
            if (!c.enabled || c.assetIndex != assetIndex) continue
            val dt = srcT - c.t
            if (dt < 0.0 || dt > 0.72) continue
            val nx = (c.x - eff.x) / max(1e-4, eff.w)
            val ny = (c.y - eff.y) / max(1e-4, eff.h)
            if (nx < -0.08 || nx > 1.08 || ny < -0.08 || ny > 1.08) continue
            val p = clamp(dt / 0.72, 0.0, 1.0)
            val eased = 1.0 - (1.0 - p).pow(3)
            val alpha = (1.0 - p).pow(1.4)
            val bx = vx + clamp(nx, 0.0, 1.0) * vw
            val by = vy + clamp(ny, 0.0, 1.0) * vh
            val dx = (bx - cx) * rotScale
            val dy = (by - cy) * rotScale
            val px = (cx + dx * cosR - dy * sinR).toFloat()
            val py = (cy + dx * sinR + dy * cosR).toFloat()
            val ringR = ((0.014 + 0.05 * eased) * unit).toFloat()
            val ringLw = max(1.5, unit * 0.0075).toFloat()
            // 内圈柔光
            shapePaint.shader = null
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = Color.argb((0.16 * alpha * 255).roundToInt().coerceIn(0, 255), 46, 107, 255)
            canvas.drawCircle(px, py, ringR * 0.55f, shapePaint)
            // 外环
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = ringLw
            shapePaint.color = Color.argb((0.9 * alpha * 255).roundToInt().coerceIn(0, 255), 86, 136, 255)
            canvas.drawCircle(px, py, ringR, shapePaint)
            // 中心星点
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = Color.argb((0.95 * alpha * 255).roundToInt().coerceIn(0, 255), 255, 255, 255)
            canvas.drawCircle(px, py, (unit * 0.011).toFloat(), shapePaint)
        }
    }

    /* ------------------------------ 独立标题图层 ------------------------------ */

    private fun titleColor(hex: String, alpha: Double): Int {
        val c = hexRgb(hex)
        return Color.argb(
            (alpha.coerceIn(0.0, 1.0) * 255.0).roundToInt().coerceIn(0, 255),
            c[0].roundToInt().coerceIn(0, 255),
            c[1].roundToInt().coerceIn(0, 255),
            c[2].roundToInt().coerceIn(0, 255),
        )
    }

    /** 布局与桌面 compose.ts 的 drawTitleLayer、Rust build_title_raster 对齐。 */
    private fun drawTitles(canvas: Canvas, timelineT: Double) {
        val wf = width.toFloat()
        val hf = height.toFloat()
        val regularFace = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        for (title in project.titles) {
            val anim = titleAnimState(title, timelineT) ?: continue
            val rawText = title.text
            val rawSub = title.subtext.trim()
            val hasSub = rawSub.isNotEmpty()
            val lines = if (rawText.isEmpty()) emptyList() else rawText.split('\n')
            if (lines.none { it.trim().isNotEmpty() } && !hasSub) continue

            val baseFs = max(10f, (height * title.size.coerceIn(2.2, 18.0) / 100.0).toFloat())
            val baseFs2 = baseFs * 0.46f
            val mainFace = Typeface.create(Typeface.DEFAULT, if (title.bold) Typeface.BOLD else Typeface.NORMAL)

            var measuredMain = 0f
            if (lines.isNotEmpty()) {
                titlePaint.typeface = mainFace
                titlePaint.textSize = baseFs
                for (line in lines) measuredMain = max(measuredMain, titlePaint.measureText(line))
            }
            var measuredSub = 0f
            if (hasSub) {
                titlePaint.typeface = regularFace
                titlePaint.textSize = baseFs2
                measuredSub = titlePaint.measureText(rawSub)
            }
            val maxMeasured = max(measuredMain, measuredSub)
            val maxTextW = wf * 0.86f
            val fit = if (maxMeasured > maxTextW && maxMeasured > 0f) maxTextW / maxMeasured else 1f
            val fs = baseFs * fit
            val fs2 = baseFs2 * fit
            val padX = fs * 0.62f
            val padY = fs * 0.34f
            val lineH1 = fs * 1.18f
            val lineH2 = fs2 * 1.35f
            val gap = if (hasSub && lines.isNotEmpty()) fs * 0.12f else 0f
            val boxW = max(4f, maxMeasured * fit + padX * 2f)
            val boxH = max(4f, padY * 2f + lines.size * lineH1 + gap + if (hasSub) lineH2 else 0f)
            val cx = wf * (title.x.coerceIn(0.0, 100.0) / 100.0).toFloat()
            val cy = hf * (title.y.coerceIn(0.0, 100.0) / 100.0).toFloat()
            val bx = cx - boxW / 2f
            val by = cy - boxH / 2f
            val align = if (title.align == "left" || title.align == "right") title.align else "center"
            val anchorX = when (align) {
                "left" -> bx + padX
                "right" -> bx + boxW - padX
                else -> cx
            }
            val textAlign = when (align) {
                "left" -> Paint.Align.LEFT
                "right" -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }

            canvas.save()
            canvas.translate(cx, cy + (anim.dyEm * fs).toFloat())
            canvas.scale(anim.scale.toFloat(), anim.scale.toFloat())
            canvas.translate(-cx, -cy)

            val bgAlpha = (title.bgOpacity / 100.0).coerceIn(0.0, 1.0)
            if (bgAlpha > 0.005) {
                val radius = min(boxH * 0.34f, fs * 0.42f)
                titleShapePaint.style = Paint.Style.FILL
                titleShapePaint.color = titleColor(title.bgColor, bgAlpha * anim.alpha)
                canvas.drawRoundRect(bx, by, bx + boxW, by + boxH, radius, radius, titleShapePaint)
                titleShapePaint.style = Paint.Style.STROKE
                titleShapePaint.strokeWidth = max(1f, hf * 0.0014f)
                titleShapePaint.color = Color.argb((0.08 * anim.alpha * 255.0).roundToInt().coerceIn(0, 255), 255, 255, 255)
                canvas.drawRoundRect(bx, by, bx + boxW, by + boxH, radius, radius, titleShapePaint)
                titleShapePaint.style = Paint.Style.FILL
            }

            titlePaint.textAlign = textAlign
            titlePaint.typeface = mainFace
            titlePaint.textSize = fs
            val shadowColor = Color.argb((0.42 * anim.alpha * 255.0).roundToInt().coerceIn(0, 255), 0, 0, 0)
            val fm1 = titlePaint.fontMetrics
            for (i in lines.indices) {
                val centerY = by + padY + lineH1 * (i + 0.5f)
                val baseline = centerY - (fm1.ascent + fm1.descent) / 2f
                titlePaint.color = shadowColor
                canvas.drawText(lines[i], anchorX + fs * 0.03f, baseline + fs * 0.045f, titlePaint)
            }
            titlePaint.color = titleColor(title.color, anim.alpha)
            for (i in lines.indices) {
                val centerY = by + padY + lineH1 * (i + 0.5f)
                val baseline = centerY - (fm1.ascent + fm1.descent) / 2f
                canvas.drawText(lines[i], anchorX, baseline, titlePaint)
            }
            if (hasSub) {
                titlePaint.typeface = regularFace
                titlePaint.textSize = fs2
                val fm2 = titlePaint.fontMetrics
                val centerY = by + padY + lines.size * lineH1 + gap + lineH2 * 0.5f
                val baseline = centerY - (fm2.ascent + fm2.descent) / 2f
                titlePaint.color = Color.argb((0.32 * anim.alpha * 255.0).roundToInt().coerceIn(0, 255), 0, 0, 0)
                canvas.drawText(rawSub, anchorX + fs2 * 0.03f, baseline + fs2 * 0.045f, titlePaint)
                titlePaint.color = titleColor(title.color, anim.alpha * 0.82)
                canvas.drawText(rawSub, anchorX, baseline, titlePaint)
            }
            canvas.restore()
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
                        r = r * (1 - a) + 46.0 * a
                        g = g * (1 - a) + 107.0 * a
                        b = b * (1 - a) + 255.0 * a
                    }
                    val dm = hypot(px - mx, py - my)
                    if (dm < mr) {
                        val a = 0.08 * (1.0 - dm / mr).pow(2)
                        r = r * (1 - a) + 207.0 * a
                        g = g * (1 - a) + 224.0 * a
                        b = b * (1 - a) + 255.0 * a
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
