package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.ClipAnimation
import cn.wangstares.starveil.model.ClipTransition
import cn.wangstares.starveil.model.CropRect
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 与桌面端 src/lib/timeline.ts 对齐的片段变速、转场、动画与裁剪数学。 */

const val SPEED_MIN = 0.25
const val SPEED_MAX = 4.0
const val ROTATION_LIMIT = 45.0
const val TRANSITION_MIN = 0.2
const val TRANSITION_MAX = 1.5
const val ANIMATION_MIN = 0.2
const val ANIMATION_MAX = 2.0
const val DEFAULT_ANIM_DURATION = 0.5
const val DEFAULT_TRANSITION_DURATION = 0.5

data class ClipOption(val id: String, val label: String)

val TRANSITIONS: List<ClipOption> = listOf(
    ClipOption("none", "无转场"),
    ClipOption("dissolve", "叠化"),
    ClipOption("black", "闪黑"),
    ClipOption("white", "闪白"),
    ClipOption("push-left", "左推"),
    ClipOption("push-right", "右推"),
)

val ENTER_ANIMATIONS: List<ClipOption> = listOf(
    ClipOption("none", "无"),
    ClipOption("fade", "淡入"),
    ClipOption("zoom", "放大"),
    ClipOption("slide-up", "上滑"),
    ClipOption("slide-left", "左滑"),
)

val EXIT_ANIMATIONS: List<ClipOption> = listOf(
    ClipOption("none", "无"),
    ClipOption("fade", "淡出"),
    ClipOption("zoom", "缩小"),
    ClipOption("slide-down", "下滑"),
    ClipOption("slide-right", "右滑"),
)

data class CropPreset(val id: String, val label: String, val w: Double, val h: Double)

val CROP_PRESETS: List<CropPreset> = listOf(
    CropPreset("original", "原始", 1.0, 1.0),
    CropPreset("16:9", "16:9", 16.0, 9.0),
    CropPreset("9:16", "9:16", 9.0, 16.0),
    CropPreset("1:1", "1:1", 1.0, 1.0),
    CropPreset("4:3", "4:3", 4.0, 3.0),
    CropPreset("3:4", "3:4", 3.0, 4.0),
)

val FULL_CROP = CropRect()

private val ENTER_TYPES = setOf("none", "fade", "zoom", "slide-up", "slide-left")
private val EXIT_TYPES = setOf("none", "fade", "zoom", "slide-down", "slide-right")
private val TRANSITION_TYPES = setOf("none", "dissolve", "black", "white", "push-left", "push-right")

fun clampNum(v: Double, a: Double, b: Double): Double = min(b, maxOf(a, v))

fun defaultAnimation(type: String = "none") = ClipAnimation(type, DEFAULT_ANIM_DURATION)
fun defaultTransition(type: String = "none") = ClipTransition(type, DEFAULT_TRANSITION_DURATION)

fun defaultSegment(id: String, start: Double, end: Double) = Segment(id = id, start = start, end = end)

fun sanitizeCrop(raw: CropRect?): CropRect {
    if (raw == null) return FULL_CROP
    val w = clampNum(if (raw.w.isFinite()) raw.w else 1.0, 0.05, 1.0)
    val h = clampNum(if (raw.h.isFinite()) raw.h else 1.0, 0.05, 1.0)
    val x = clampNum(if (raw.x.isFinite()) raw.x else 0.0, 0.0, 1.0 - w)
    val y = clampNum(if (raw.y.isFinite()) raw.y else 0.0, 0.0, 1.0 - h)
    return CropRect(x, y, w, h)
}

fun sanitizeSegment(seg: Segment, duration: Double? = null): Segment {
    var start = if (seg.start.isFinite()) seg.start else 0.0
    var end = if (seg.end.isFinite()) seg.end else start
    if (duration != null && duration > 0) {
        start = clampNum(start, 0.0, duration)
        end = clampNum(end, 0.0, duration)
    }
    if (end < start) { val tmp = start; start = end; end = tmp }
    val enterType = if (seg.enter.type in ENTER_TYPES) seg.enter.type else "none"
    val exitType = if (seg.exit.type in EXIT_TYPES) seg.exit.type else "none"
    val transType = if (seg.transition.type in TRANSITION_TYPES) seg.transition.type else "none"
    return seg.copy(
        start = start,
        end = end,
        speed = clampNum(if (seg.speed.isFinite()) seg.speed else 1.0, SPEED_MIN, SPEED_MAX),
        crop = sanitizeCrop(seg.crop),
        rotation = clampNum(if (seg.rotation.isFinite()) seg.rotation else 0.0, -ROTATION_LIMIT, ROTATION_LIMIT),
        enter = ClipAnimation(
            enterType,
            clampNum(if (seg.enter.duration.isFinite()) seg.enter.duration else DEFAULT_ANIM_DURATION, ANIMATION_MIN, ANIMATION_MAX),
        ),
        exit = ClipAnimation(
            exitType,
            clampNum(if (seg.exit.duration.isFinite()) seg.exit.duration else DEFAULT_ANIM_DURATION, ANIMATION_MIN, ANIMATION_MAX),
        ),
        transition = ClipTransition(
            transType,
            clampNum(if (seg.transition.duration.isFinite()) seg.transition.duration else DEFAULT_TRANSITION_DURATION, TRANSITION_MIN, TRANSITION_MAX),
        ),
    )
}

fun sanitizeSegments(segments: List<Segment>, duration: Double): List<Segment> =
    segments.map { sanitizeSegment(it, duration) }

fun clipSpeed(seg: Segment): Double =
    clampNum(if (seg.speed.isFinite()) seg.speed else 1.0, SPEED_MIN, SPEED_MAX)

/** 片段在成片时间线上的时长（考虑变速）。 */
fun clipOutDuration(seg: Segment): Double = maxOf(0.0, seg.end - seg.start) / clipSpeed(seg)

/** 本片段片头转场的实际生效时长（受两侧片段时长限制）。 */
fun effectiveTransitionDuration(segments: List<Segment>, index: Int): Double {
    if (index <= 0 || index >= segments.size) return 0.0
    val tr = segments[index].transition
    if (tr.type == "none" || tr.type !in TRANSITION_TYPES) return 0.0
    val want = if (tr.duration.isFinite()) tr.duration else DEFAULT_TRANSITION_DURATION
    val max = min(clipOutDuration(segments[index - 1]), clipOutDuration(segments[index])) * 0.5
    if (max < TRANSITION_MIN - 1e-9) return 0.0
    return maxOf(TRANSITION_MIN, min(want, max))
}

data class TimelineSpan(
    val index: Int,
    val start: Double,
    val end: Double,
    val duration: Double,
    val sourceStart: Double,
    val sourceEnd: Double,
    val speed: Double,
    val transitionType: String,
    val transitionDuration: Double,
    val transitionStart: Double,
    val transitionEnd: Double,
)

data class TimelineLayout(val spans: List<TimelineSpan>, val total: Double)

fun buildTimelineLayout(segments: List<Segment>): TimelineLayout {
    val spans = ArrayList<TimelineSpan>(segments.size)
    var prevEnd = 0.0
    for ((i, seg) in segments.withIndex()) {
        val duration = clipOutDuration(seg)
        val td = effectiveTransitionDuration(segments, i)
        val start = if (i == 0) 0.0 else maxOf(0.0, prevEnd - td)
        val end = start + duration
        val trType = if (td > 0.0) seg.transition.type else "none"
        spans.add(
            TimelineSpan(
                index = i,
                start = start,
                end = end,
                duration = duration,
                sourceStart = seg.start,
                sourceEnd = seg.end,
                speed = clipSpeed(seg),
                transitionType = trType,
                transitionDuration = td,
                transitionStart = start,
                transitionEnd = start + td,
            )
        )
        prevEnd = end
    }
    return TimelineLayout(spans, if (spans.isEmpty()) 0.0 else spans.last().end)
}

fun timelineDuration(project: Project): Double = buildTimelineLayout(project.segments).total

data class TimelineHit(
    val index: Int,
    val sourceT: Double,
    val localT: Double,
    val segmentId: String,
    val localOut: Double = 0.0,
    val span: TimelineSpan? = null,
    val assetIndex: Int = 0,
)

data class TransitionState(
    val prev: TimelineHit,
    val next: TimelineHit,
    val type: String,
    val progress: Double,
    val duration: Double,
)

data class TimelineHits(val hits: List<TimelineHit>, val transition: TransitionState?)

private fun makeHit(segments: List<Segment>, span: TimelineSpan, t: Double): TimelineHit {
    val seg = segments[span.index]
    val localOut = clampNum(t - span.start, 0.0, span.duration)
    val sourceT = clampNum(span.sourceStart + localOut * span.speed, seg.start, seg.end)
    return TimelineHit(span.index, sourceT, sourceT - seg.start, seg.id, localOut, span, maxOf(0, seg.assetIndex))
}

/** 成片时间 → 当前活动片段（转场重叠时返回 prev/next 两段）。 */
fun timelineHits(segments: List<Segment>, t: Double): TimelineHits {
    val layout = buildTimelineLayout(segments)
    if (layout.spans.isEmpty()) return TimelineHits(emptyList(), null)
    val tt = clampNum(t, 0.0, layout.total)
    val active = layout.spans.filterIndexed { i, s ->
        when {
            i == 0 && tt == 0.0 -> true
            i == layout.spans.lastIndex && tt >= layout.total -> true
            else -> tt >= s.start - 1e-9 && tt < s.end - 1e-9
        }
    }.toMutableList()
    if (active.isEmpty()) active.add(layout.spans.last())
    val hits = active.map { makeHit(segments, it, tt) }
    if (active.size >= 2) {
        val prevSpan = active.first()
        val nextSpan = active.last()
        if (nextSpan.transitionDuration > 0.0 && nextSpan.transitionType != "none" &&
            tt >= nextSpan.transitionStart - 1e-9 && tt <= nextSpan.transitionEnd + 1e-9
        ) {
            val progress = clampNum((tt - nextSpan.transitionStart) / nextSpan.transitionDuration, 0.0, 1.0)
            return TimelineHits(
                hits,
                TransitionState(
                    prev = makeHit(segments, prevSpan, tt),
                    next = makeHit(segments, nextSpan, tt),
                    type = nextSpan.transitionType,
                    progress = progress,
                    duration = nextSpan.transitionDuration,
                )
            )
        }
    }
    return TimelineHits(hits, null)
}

/** 成片时间 → 主片段（转场重叠时取后一段）；找不到返回 null。 */
fun timelineToSource(segments: List<Segment>, t: Double): TimelineHit? {
    val layout = buildTimelineLayout(segments)
    if (layout.spans.isEmpty()) return null
    val tt = clampNum(t, 0.0, layout.total)
    // 非转场接缝恰好踩在边界时归前一段末尾（与旧版行为兼容；转场接缝另按 timelineHits 处理）
    for (i in 0 until layout.spans.size - 1) {
        val sp = layout.spans[i]
        val next = layout.spans[i + 1]
        if (next.transitionDuration <= 0.0 && kotlin.math.abs(tt - sp.end) < 1e-7) {
            return makeHit(segments, sp, tt)
        }
    }
    return timelineHits(segments, t).hits.lastOrNull()
}

/** 源时间 → 成片时间（指定素材里第一个包含该源时间的片段；单素材默认 0）。 */
fun sourceToTimeline(segments: List<Segment>, sourceT: Double, assetIndex: Int = 0): Double? {
    val spans = buildTimelineLayout(segments).spans
    for (sp in spans) {
        val seg = segments[sp.index]
        if (seg.assetIndex != assetIndex) continue
        if (sourceT >= seg.start && sourceT <= seg.end) return sp.start + (sourceT - seg.start) / sp.speed
    }
    return null
}

fun sourceToTimeline(project: Project, sourceT: Double, assetIndex: Int = 0): Double? =
    sourceToTimeline(project.segments, sourceT, assetIndex)

fun timelineStarts(segments: List<Segment>): List<Double> =
    buildTimelineLayout(segments).spans.map { it.start }

/** 返回在片段成片时长约束下实际生效的入场 / 出场动画。 */
fun effectiveAnimations(seg: Segment): Pair<ClipAnimation, ClipAnimation> {
    val dur = maxOf(0.0, clipOutDuration(seg))
    val cap = dur * 0.4
    var ent = if (seg.enter.type == "none" || cap <= 0.0) 0.0 else min(seg.enter.duration, cap)
    var ext = if (seg.exit.type == "none" || cap <= 0.0) 0.0 else min(seg.exit.duration, cap)
    val total = ent + ext
    if (total > dur * 0.8 && total > 1e-9) {
        val k = dur * 0.8 / total
        ent *= k
        ext *= k
    }
    return Pair(
        ClipAnimation(if (ent > 0.001) seg.enter.type else "none", ent),
        ClipAnimation(if (ext > 0.001) seg.exit.type else "none", ext),
    )
}

data class AnimationState(val alpha: Double = 1.0, val scale: Double = 1.0, val dx: Double = 0.0, val dy: Double = 0.0)

private fun smooth(p: Double): Double {
    val c = clampNum(p, 0.0, 1.0)
    return c * c * (3.0 - 2.0 * c)
}

fun animationAt(seg: Segment, localOut: Double, canvasW: Double, canvasH: Double): AnimationState {
    var st = AnimationState()
    val (enter, exit) = effectiveAnimations(seg)
    val dur = clipOutDuration(seg)
    fun apply(type: String, p: Double, isEnter: Boolean) {
        val e = smooth(p)
        when (type) {
            "fade" -> st = st.copy(alpha = st.alpha * if (isEnter) e else 1.0 - e)
            "zoom" -> {
                st = st.copy(
                    alpha = st.alpha * if (isEnter) e else 1.0 - e,
                    scale = st.scale * if (isEnter) 0.86 + 0.14 * e else 1.0 - 0.14 * e,
                )
            }
            "slide-up" -> if (isEnter) st = st.copy(dy = st.dy + (1.0 - e) * canvasH * 0.08)
            "slide-down" -> if (!isEnter) st = st.copy(dy = st.dy + e * canvasH * 0.08)
            "slide-left" -> if (isEnter) st = st.copy(dx = st.dx + (1.0 - e) * canvasW * 0.08)
            "slide-right" -> if (!isEnter) st = st.copy(dx = st.dx + e * canvasW * 0.08)
        }
    }
    if (enter.type != "none" && enter.duration > 0.0 && localOut < enter.duration) apply(enter.type, localOut / enter.duration, true)
    if (exit.type != "none" && exit.duration > 0.0 && localOut > dur - exit.duration) {
        apply(exit.type, (localOut - (dur - exit.duration)) / exit.duration, false)
    }
    return st
}

/** 把裁剪框与点击缩放（完整源画面归一化可见矩形）合并为最终源矩形。 */
fun effectiveSourceRect(crop: CropRect, vis: VisibleRect): VisibleRect {
    val c = sanitizeCrop(crop)
    val zoom = 1.0 / maxOf(1e-6, min(1.0, vis.w))
    val cx = clampNum(vis.x + vis.w / 2.0, 0.0, 1.0)
    val cy = clampNum(vis.y + vis.h / 2.0, 0.0, 1.0)
    val lx = clampNum((cx - c.x) / c.w, 0.0, 1.0)
    val ly = clampNum((cy - c.y) / c.h, 0.0, 1.0)
    val lw = min(1.0, 1.0 / zoom)
    val lh = lw
    val vx = clampNum(lx - lw / 2.0, 0.0, 1.0 - lw)
    val vy = clampNum(ly - lh / 2.0, 0.0, 1.0 - lh)
    return VisibleRect(c.x + vx * c.w, c.y + vy * c.h, lw * c.w, lh * c.h)
}

/** 旋转自动铺满系数：把宽高比 aspect 的虚拟内容框旋转后仍能盖满它，避免四角露空。 */
fun rotationCoverScale(rotationDeg: Double, aspect: Double = 1.0): Double {
    val rad = abs(rotationDeg) * Math.PI / 180.0
    val c = cos(rad)
    val s = sin(rad)
    val a = maxOf(1e-6, aspect)
    return c + maxOf(a, 1.0 / a) * s
}

/** 按裁剪比例生成居中的裁剪框（保持原图比例则返回整幅）。 */
fun cropForAspect(presetId: String, sourceAspect: Double, offsetX: Double = 0.0, offsetY: Double = 0.0): CropRect {
    val preset = CROP_PRESETS.find { it.id == presetId }
    if (preset == null || preset.id == "original") return FULL_CROP
    val target = preset.w / preset.h
    val ratio = target / maxOf(1e-6, sourceAspect)
    var w = 1.0
    var h = 1.0
    if (ratio > 1.0) h = 1.0 / ratio else w = ratio
    w = clampNum(w, 0.05, 1.0)
    h = clampNum(h, 0.05, 1.0)
    val x = clampNum((1.0 - w) / 2.0 + offsetX * (1.0 - w) * 0.5, 0.0, 1.0 - w)
    val y = clampNum((1.0 - h) / 2.0 + offsetY * (1.0 - h) * 0.5, 0.0, 1.0 - h)
    return CropRect(x, y, w, h)
}

/* ------------------------------ 导出帧布局 ------------------------------ */

data class FrameSpan(
    val index: Int,
    val startF: Long,
    val endF: Long,
    val durF: Long,
    val speed: Double,
    val sourceStart: Double,
    val sourceEnd: Double,
    val transitionType: String,
    val tdF: Long,
)

/** 按导出帧率量化的时间线布局，与桌面 Rust build_frame_layout 保持一致。 */
fun buildFrameLayout(segments: List<Segment>, fps: Double): List<FrameSpan> {
    val f = fps.coerceAtLeast(1.0)
    val spans = ArrayList<FrameSpan>(segments.size)
    var prevEnd = 0L
    var prevDur = 0L
    for ((i, seg) in segments.withIndex()) {
        val durF = (clipOutDuration(seg).coerceAtLeast(0.0) * f).let { kotlin.math.round(it).toLong() }
        val tdSec = effectiveTransitionDuration(segments, i)
        var tdF = kotlin.math.round(tdSec * f).toLong()
        val maxTd = min(prevDur, durF) / 2
        if (tdF > maxTd) tdF = maxTd
        if (i == 0 || tdF == 0L || durF == 0L) tdF = 0L
        val startF = if (i == 0) 0L else maxOf(0L, prevEnd - tdF)
        val endF = startF + durF
        spans.add(
            FrameSpan(
                index = i,
                startF = startF,
                endF = endF,
                durF = durF,
                speed = clipSpeed(seg),
                sourceStart = seg.start,
                sourceEnd = seg.end,
                transitionType = if (tdF > 0L) seg.transition.type else "none",
                tdF = tdF,
            )
        )
        prevEnd = endF
        prevDur = durF
    }
    return spans
}

/** 某一成片帧上的活跃片段下标（转场帧返回前一段与后一段，最多两段）。 */
fun activeFrameSpans(spans: List<FrameSpan>, frame: Long): List<Int> {
    val active = spans.mapIndexedNotNull { i, sp ->
        if (sp.durF > 0L && frame >= sp.startF && frame < sp.endF) i else null
    }
    return if (active.size > 2) listOf(active.first(), active.last()) else active
}

/** 某一帧在指定片段上的命中信息（源时间、片段内成片偏移）。 */
fun frameHit(segments: List<Segment>, span: FrameSpan, frame: Long, fps: Double): TimelineHit {
    val seg = segments[span.index]
    val f = fps.coerceAtLeast(1.0)
    val localOut = ((frame - span.startF).coerceAtLeast(0L)) / f
    val srcT = clampNum(span.sourceStart + localOut * span.speed, seg.start, seg.end)
    return TimelineHit(
        index = span.index,
        sourceT = srcT,
        localT = srcT - seg.start,
        segmentId = seg.id,
        localOut = localOut,
        span = null,
    )
}
