package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.Ids
import java.util.Locale

/** SRT 字幕的生成与解析（主行 + 副行双语）。 */
object Srt {

    fun formatTime(sec: Double): String {
        val totalMs = Math.round(sec.coerceAtLeast(0.0) * 1000).toInt()
        val ms = totalMs % 1000
        val totalSec = totalMs / 1000
        val s = totalSec % 60
        val m = (totalSec / 60) % 60
        val h = totalSec / 3600
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    fun parseTime(text: String): Double? {
        val m = Regex("(\\d+):(\\d+):(\\d+)[,.](\\d+)").find(text.trim()) ?: return null
        val (h, mi, s, ms) = m.destructured
        val frac = ms.padEnd(3, '0').take(3).toIntOrNull() ?: 0
        return h.toInt() * 3600.0 + mi.toInt() * 60.0 + s.toInt() + frac / 1000.0
    }

    fun build(captions: List<Caption>): String {
        val sb = StringBuilder()
        captions.sortedBy { it.start }.forEachIndexed { i, c ->
            sb.append(i + 1).append('\n')
            sb.append(formatTime(c.start)).append(" --> ").append(formatTime(c.end)).append('\n')
            sb.append(c.text.trim()).append('\n')
            val second = c.text2?.trim().orEmpty()
            if (second.isNotEmpty()) sb.append(second).append('\n')
            sb.append('\n')
        }
        return sb.toString()
    }

    fun parse(content: String): List<Caption> {
        val normalized = content.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return emptyList()
        val blocks = normalized.split(Regex("\\n\\s*\\n"))
        val out = ArrayList<Caption>()
        for (block in blocks) {
            val lines = block.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val timeIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeIdx < 0) continue
            val range = lines[timeIdx].split("-->")
            val start = parseTime(range.getOrNull(0).orEmpty()) ?: continue
            val end = parseTime(range.getOrNull(1).orEmpty()) ?: continue
            val texts = lines.drop(timeIdx + 1)
            if (texts.isEmpty()) continue
            out.add(
                Caption(
                    id = Ids.new("cap"),
                    start = start,
                    end = end.coerceAtLeast(start + 0.2),
                    text = texts[0],
                    text2 = texts.getOrNull(1)?.takeIf { it.isNotBlank() },
                )
            )
        }
        return out.sortedBy { it.start }
    }
}
