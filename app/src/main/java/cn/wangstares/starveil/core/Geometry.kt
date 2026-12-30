package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.ZoomStyle
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 与 Windows 端 src/lib/{zoom,scene}.ts 保持逐项一致的几何与运镜公式。
 */

const val EASING_SILKY = "silky"
const val EASING_SNAPPY = "snappy"
const val EASING_GENTLE = "gentle"

data class EasingSpec(val zoomIn: Double, val zoomOut: Double, val pan: Double, val label: String)

val EASINGS: Map<String, EasingSpec> = mapOf(
    EASING_SILKY to EasingSpec(0.46, 0.62, 0.58, "丝滑"),
    EASING_SNAPPY to EasingSpec(0.27, 0.36, 0.36, "迅捷"),
    EASING_GENTLE to EasingSpec(0.62, 0.82, 0.72, "柔和"),
)

fun easingOf(key: String): EasingSpec = EASINGS[key] ?: EASINGS.getValue(EASING_SILKY)

fun clamp(v: Double, a: Double, b: Double): Double = min(b, max(a, v))
fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

fun smoothstep(a: Double, b: Double, x: Double): Double {
    if (b <= a) return if (x >= b) 1.0 else 0.0
    val t = clamp((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

fun smootherstep(a: Double, b: Double, x: Double): Double {
    if (b <= a) return if (x >= b) 1.0 else 0.0
    val t = clamp((x - a) / (b - a), 0.0, 1.0)
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0)
}

data class ZoomSession(
    val id: String,
    val start: Double,
    val holdEnd: Double,
    val end: Double,
    val clicks: List<ClickEvent>,
)

data class ZoomSample(val z: Double, val fx: Double, val fy: Double)

/** 把相邻点击合并为一次运镜会话。 */
fun buildZoomSessions(clicks: List<ClickEvent>, style: ZoomStyle): List<ZoomSession> {
    if (!style.enabled || style.mode == "push") return emptyList()
    val enabled = clicks.filter { it.enabled }.sortedBy { it.t }
    if (enabled.isEmpty()) return emptyList()
    val e = easingOf(style.easing)
    val sessions = ArrayList<ZoomSession>()
    var group = ArrayList<ClickEvent>()
    fun flush() {
        if (group.isEmpty()) return
        val first = group.first()
        val last = group.last()
        sessions.add(
            ZoomSession(
                id = first.id,
                start = max(0.0, first.t),
                holdEnd = last.t + style.dwell,
                end = last.t + style.dwell + e.zoomOut,
                clicks = group.toList(),
            )
        )
        group = ArrayList()
    }
    for (c in enabled) {
        if (group.isEmpty()) {
            group.add(c)
            continue
        }
        val last = group.last()
        if (c.t - last.t <= style.dwell + e.zoomOut * 0.55) group.add(c) else {
            flush()
            group.add(c)
        }
    }
    flush()
    return sessions
}

/** 给定源时间，返回镜头倍率与焦点（0..1）。 */
fun zoomAt(t: Double, clicks: List<ClickEvent>, style: ZoomStyle): ZoomSample =
    zoomAt(t, clicks, style, t, 0.0)

/**
 * 给定源时间与成片时间，返回镜头倍率与焦点（0..1）。
 * mode = "push" 时不依赖点击，按成片时间从 1.0× 缓慢推进到设定倍率，焦点保持画面中心。
 */
fun zoomAt(
    t: Double,
    clicks: List<ClickEvent>,
    style: ZoomStyle,
    timelineT: Double,
    duration: Double,
): ZoomSample {
    if (!style.enabled) return ZoomSample(1.0, 0.5, 0.5)
    if (style.mode == "push") {
        if (duration <= 0.001) return ZoomSample(1.0, 0.5, 0.5)
        val p = clamp(timelineT / duration, 0.0, 1.0)
        val k = smootherstep(0.0, 1.0, p)
        val peak = max(1.02, style.scale)
        return ZoomSample(1.0 + (peak - 1.0) * k, 0.5, 0.5)
    }
    val e = easingOf(style.easing)
    for (s in buildZoomSessions(clicks, style)) {
        if (t < s.start || t > s.end) continue
        val zoomIn = smootherstep(s.start, s.start + e.zoomIn, t)
        val zoomOut = 1.0 - smootherstep(s.holdEnd, s.end, t)
        val k = clamp(zoomIn * zoomOut, 0.0, 1.0)
        val z = 1.0 + (style.scale - 1.0) * k
        var fx = clamp(s.clicks[0].x, 0.0, 1.0)
        var fy = clamp(s.clicks[0].y, 0.0, 1.0)
        for (i in 1 until s.clicks.size) {
            val c = s.clicks[i]
            val a = smootherstep(c.t - e.pan * 0.35, c.t + e.pan * 0.65, t)
            fx = lerp(fx, clamp(c.x, 0.0, 1.0), a)
            fy = lerp(fy, clamp(c.y, 0.0, 1.0), a)
        }
        // flow 模式：在连续点击之间平移时额外推进 0.08×，镜头更贴近内容；classic 保持克制（与桌面端一致）
        var panBoost = 0.0
        if (style.mode == "flow") {
            for (i in 1 until s.clicks.size) {
                val c = s.clicks[i]
                val a = smootherstep(c.t - e.pan * 0.35, c.t + e.pan * 0.65, t)
                if (a > panBoost) panBoost = a
            }
        }
        val effective = min(3.2, z + 0.08 * panBoost)
        return ZoomSample(effective, fx, fy)
    }
    return ZoomSample(1.0, 0.5, 0.5)
}

data class VisibleRect(val x: Double, val y: Double, val w: Double, val h: Double)

fun visibleRect(sample: ZoomSample): VisibleRect {
    val w = 1.0 / sample.z
    val h = 1.0 / sample.z
    val x = clamp(sample.fx - w / 2.0, 0.0, 1.0 - w)
    val y = clamp(sample.fy - h / 2.0, 0.0, 1.0 - h)
    return VisibleRect(x, y, w, h)
}

/**
 * 画布宽高：以 1080p 基准尺寸（16:9 = 1920×1080，9:16 = 1080×1920 …）按所选高度档位等比缩放，
 * 与桌面端 scene.ts / 导出器 canvas_size 完全一致。竖屏选 1080p 得到 1080×1920，而不是 608×1080。
 */
fun canvasSize(ratio: String, height: Int): Pair<Int, Int> {
    val (bw, bh) = when (ratio) {
        "9:16" -> 1080.0 to 1920.0
        "1:1" -> 1080.0 to 1080.0
        "4:3" -> 1440.0 to 1080.0
        "3:4" -> 1080.0 to 1440.0
        "21:9" -> 2520.0 to 1080.0
        "2.39:1" -> 2580.0 to 1080.0
        "1:2.39" -> 1080.0 to 2580.0
        else -> 1920.0 to 1080.0
    }
    val k = height.coerceAtLeast(240) / 1080.0
    fun even(v: Double): Int = ((v * k) / 2.0).roundToInt() * 2
    return Pair(even(bw).coerceAtLeast(16), even(bh).coerceAtLeast(16))
}

data class RectBox(val x: Double, val y: Double, val w: Double, val h: Double)

data class StageLayout(
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val radius: Double,
    val shadowBlur: Double,
    val shadowOffsetY: Double,
    val shadowAlpha: Double,
    val outer: RectBox,
    val outerRadius: Double,
    val frame: String,
    val barHeight: Double,
    val bezel: Double,
    val minSide: Double,
) {
    val content: RectBox get() = RectBox(x, y, w, h)
}

fun computeLayout(canvasW: Int, canvasH: Int, scene: Scene, srcAspect: Double): StageLayout {
    val wf = canvasW.toDouble()
    val hf = canvasH.toDouble()
    val minSide = min(wf, hf)
    val pad = scene.padding / 100.0 * minSide
    val frame = scene.frame.ifBlank { "none" }
    val isWindow = frame == "window-light" || frame == "window-dark"
    val isBrowser = frame == "browser-light" || frame == "browser-dark"
    val isBarFrame = isWindow || isBrowser
    val isPhone = frame == "phone"
    val isTablet = frame == "tablet"
    val barHeight = if (isBarFrame) minSide * 0.046 else 0.0
    val bezel = when {
        isPhone -> minSide * 0.024
        isTablet -> minSide * 0.03
        else -> 0.0
    }
    val insetTop = if (isBarFrame) barHeight else bezel
    val insetSide = if (isBarFrame) 0.0 else bezel
    val insetBottom = if (isBarFrame) 0.0 else bezel
    val boxX = pad + insetSide
    val boxY = pad + insetTop
    val boxW = max(1.0, wf - pad * 2.0 - insetSide * 2.0)
    val boxH = max(1.0, hf - pad * 2.0 - insetTop - insetBottom)
    var cw = boxW
    var ch = cw / max(0.01, srcAspect)
    if (ch > boxH) {
        ch = boxH
        cw = ch * max(0.01, srcAspect)
    }
    val x = boxX + (boxW - cw) / 2.0
    val y = boxY + (boxH - ch) / 2.0
    val radius = scene.radius / 100.0 * min(cw, ch)
    val outer: RectBox
    val outerRadius: Double
    if (isBarFrame) {
        val oh = ch + barHeight
        outer = RectBox(x, y - barHeight, cw, oh)
        outerRadius = min(radius + minSide * 0.006, min(cw, oh) / 2.0)
    } else if (bezel > 0.0) {
        val ow = cw + bezel * 2.0
        val oh = ch + bezel * 2.0
        outer = RectBox(x - bezel, y - bezel, ow, oh)
        outerRadius = min(radius + bezel * 1.6, min(ow, oh) / 2.0)
    } else {
        outer = RectBox(x, y, cw, ch)
        outerRadius = radius
    }
    val strength = scene.shadow / 100.0
    return StageLayout(
        x = x, y = y, w = cw, h = ch, radius = radius,
        shadowBlur = strength * minSide * 0.075,
        shadowOffsetY = strength * minSide * 0.028,
        shadowAlpha = strength * 0.62,
        outer = outer,
        outerRadius = outerRadius,
        frame = frame,
        barHeight = barHeight,
        bezel = bezel,
        minSide = minSide,
    )
}

/** 画布背景：线性渐变 + 星幕蓝光晕 + 月白余辉（与 FrameRenderer.buildBackground 一致，仅作预览兜底）。 */
fun backgroundAt(px: Double, py: Double, w: Double, h: Double, scene: Scene): Triple<Double, Double, Double> {
    val c0 = hexRgb(scene.bgFrom)
    val c1 = hexRgb(scene.bgTo)
    val rad = Math.toRadians(scene.bgAngle - 90.0)
    val dx = cos(rad)
    val dy = sin(rad)
    val half = max(w, h) * 0.62
    val cx = w / 2.0
    val cy = h / 2.0
    val t = clamp(((px - cx) * dx + (py - cy) * dy) / (2.0 * half) + 0.5, 0.0, 1.0)
    var r = c0[0] + (c1[0] - c0[0]) * t
    var g = c0[1] + (c1[1] - c0[1]) * t
    var b = c0[2] + (c1[2] - c0[2]) * t
    val maxSide = max(w, h)
    // 紫星光晕
    val gx = w * 0.78
    val gy = h * 0.16
    val gr = maxSide * 0.55
    val d = Math.hypot(px - gx, py - gy)
    if (d < gr) {
        val k = 1.0 - d / gr
        val a = if (k > 0.5) 0.16 + (0.04 - 0.16) * ((k - 0.5) / 0.5) else 0.04 * (k / 0.5)
        r = r * (1 - a) + 46.0 * a
        g = g * (1 - a) + 107.0 * a
        b = b * (1 - a) + 255.0 * a
    }
    // 月银余辉
    val mx = w * 0.08
    val my = h * 0.96
    val mr = maxSide * 0.42
    val dm = Math.hypot(px - mx, py - my)
    if (dm < mr) {
        val a = 0.08 * (1.0 - dm / mr).pow(2)
        r = r * (1 - a) + 207.0 * a
        g = g * (1 - a) + 224.0 * a
        b = b * (1 - a) + 255.0 * a
    }
    return Triple(r, g, b)
}

fun hexRgb(hex: String): DoubleArray {
    var s = hex.trim().removePrefix("#")
    if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
    val n = s.take(6).toIntOrNull(16) ?: 0xFFFFFF
    return doubleArrayOf(
        ((n shr 16) and 0xFF).toDouble(),
        ((n shr 8) and 0xFF).toDouble(),
        (n and 0xFF).toDouble(),
    )
}

/* ------------------------------ 时间线 ------------------------------ */

fun timelineDuration(project: Project): Double =
    project.segments.sumOf { max(0.0, it.end - it.start) }

data class TimelineHit(val index: Int, val sourceT: Double, val localT: Double, val segmentId: String)

/** 成片时间 → 源时间。 */
fun timelineToSource(segments: List<Segment>, t: Double): TimelineHit? {
    var acc = 0.0
    for ((i, s) in segments.withIndex()) {
        val len = max(0.0, s.end - s.start)
        if (len <= 0.0) continue
        if (t <= acc + len || i == segments.lastIndex) {
            val local = clamp(t - acc, 0.0, len)
            return TimelineHit(i, s.start + local, local, s.id)
        }
        acc += len
    }
    return null
}

fun timelineStarts(segments: List<Segment>): List<Double> {
    val out = ArrayList<Double>(segments.size)
    var acc = 0.0
    for (s in segments) {
        out.add(acc)
        acc += max(0.0, s.end - s.start)
    }
    return out
}
