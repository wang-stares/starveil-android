package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Project
import kotlin.math.abs

/** 与桌面端 src/lib/snap.ts 对齐的时间线吸附工具。 */

fun snapTime(value: Double, candidates: List<Double>, tolerance: Double): Double {
    var best = value
    var bestDist = tolerance + 1e-9
    for (c in candidates) {
        if (!c.isFinite()) continue
        val d = abs(c - value)
        if (d <= tolerance && d < bestDist) {
            best = c
            bestDist = d
        }
    }
    return best
}

data class SnapExclude(val kind: String, val id: String)

/** 收集时间线上可吸附的边界：首尾、播放头、标记、其它片段 / 字幕 / 标题的起止点。 */
fun snapCandidates(project: Project, playhead: Double, exclude: SnapExclude? = null): List<Double> {
    val out = ArrayList<Double>()
    out.add(0.0)
    out.add(timelineDuration(project))
    if (playhead.isFinite() && playhead > 0) out.add(playhead)
    for (m in project.markers) {
        if (exclude?.kind == "marker" && m.id == exclude.id) continue
        out.add(m.t)
    }
    val layout = buildTimelineLayout(project.segments)
    project.segments.forEachIndexed { i, seg ->
        if (exclude?.kind == "segment" && seg.id == exclude.id) return@forEachIndexed
        val span = layout.spans.getOrNull(i) ?: return@forEachIndexed
        out.add(span.start)
        out.add(span.end)
    }
    for (c in project.captions) {
        if (exclude?.kind == "caption" && c.id == exclude.id) continue
        out.add(c.start)
        out.add(c.end)
    }
    for (t in project.titles) {
        if (exclude?.kind == "title" && t.id == exclude.id) continue
        out.add(t.start)
        out.add(t.end)
    }
    return out
}

/** 拖动整段字幕 / 标题时同时尝试起点和终点吸附，选择离原始位置更近的结果。 */
fun snapMoveStart(rawStart: Double, length: Double, candidates: List<Double>, tolerance: Double): Double {
    val rawEnd = rawStart + length
    val a = snapTime(rawStart, candidates, tolerance)
    val bEnd = snapTime(rawEnd, candidates, tolerance)
    val aHit = a != rawStart
    val bHit = bEnd != rawEnd
    if (!aHit && !bHit) return rawStart
    if (!aHit) return bEnd - length
    if (!bHit) return a
    return if (abs(a - rawStart) <= abs(bEnd - length - rawStart)) a else bEnd - length
}
