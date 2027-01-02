package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Caption
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 与桌面端 src/lib/captionTools.ts 对齐的字幕批量工具。 */

/** 在全部字幕（含双语副行）里查找替换文字，返回新数组与替换次数。 */
fun replaceCaptionText(captions: List<Caption>, find: String, replace: String): Pair<List<Caption>, Int> {
    if (find.isEmpty()) return captions to 0
    var count = 0
    val next = captions.map { cap ->
        var changed = false
        fun swap(text: String?): String? {
            if (text.isNullOrEmpty() || !text.contains(find)) return text
            val parts = text.split(find)
            count += parts.size - 1
            changed = true
            return parts.joinToString(replace)
        }
        val text = swap(cap.text) ?: cap.text
        val text2 = swap(cap.text2)
        if (changed) cap.copy(text = text, text2 = text2) else cap
    }
    return next to count
}

/** 全部字幕整体时间平移 delta 秒，保持每条字幕时长并限制在 [0, total] 内。 */
fun shiftCaptions(captions: List<Caption>, delta: Double, total: Double): Pair<List<Caption>, Boolean> {
    if (captions.isEmpty() || !delta.isFinite() || delta == 0.0) return captions to false
    val dur = max(0.0, total)
    var any = false
    val next = captions.map { cap ->
        val len = max(0.05, cap.end - cap.start)
        var start = clampNum(cap.start + delta, 0.0, max(0.0, dur - min(len, max(0.05, dur))))
        if (start + len > dur) start = max(0.0, dur - len)
        var end = min(dur, start + len)
        if (end - start < min(0.05, dur) && dur >= 0.05) {
            end = min(dur, start + 0.05)
            start = max(0.0, end - 0.05)
        }
        val moved = abs(start - cap.start) > 1e-6 || abs(end - cap.end) > 1e-6
        if (!moved) cap else {
            any = true
            cap.copy(start = start, end = end)
        }
    }
    return if (any) next to true else captions to false
}

/** 复制字幕 / 标题时的顺延起点：接在原条目后，末尾放不下就收回时间线内，至少挪开 0.2s。 */
fun duplicateStartAfter(start: Double, end: Double, total: Double, minLen: Double): Double {
    val dur = max(minLen, end - start)
    var ns = end
    if (ns + dur > total) ns = max(0.0, total - dur)
    if (abs(ns - start) < 1e-4) ns = min(start + 0.2, max(0.0, total - dur))
    return clampNum(ns, 0.0, max(0.0, total - minLen))
}
