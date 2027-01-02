package cn.wangstares.starveil.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** 原声波形峰值（0–1）：把单声道 16-bit PCM 采样按时间均匀切桶取平均振幅。 */
fun waveformPeaksFromPcm(samples: ShortArray, bins: Int): List<Float> {
    if (samples.isEmpty() || bins <= 0) return emptyList()
    val out = ArrayList<Float>(bins)
    for (i in 0 until bins) {
        val from = (i.toLong() * samples.size / bins).toInt().coerceIn(0, samples.size)
        val to = ((i + 1).toLong() * samples.size / bins).toInt().coerceIn(from, samples.size)
        if (to <= from) {
            out.add(0f)
            continue
        }
        var sum = 0.0
        var peak = 0
        for (j in from until to) {
            val v = abs(samples[j].toInt())
            sum += v
            if (v > peak) peak = v
        }
        val amp = max(sum / (to - from) / 32768.0, peak / 32768.0 * 0.55)
        out.add(amp.coerceIn(0.0, 1.0).toFloat())
    }
    return out
}

/** 把原生 PCM 字节块（16-bit 小端、任意声道）折叠为单声道短采样并追加到列表。 */
fun appendMonoSamples(dst: MutableList<Short>, bytes: ByteArray, length: Int, channels: Int) {
    val ch = channels.coerceAtLeast(1)
    val frameBytes = 2 * ch
    var off = 0
    while (off + frameBytes <= length) {
        var sum = 0
        for (c in 0 until ch) {
            val lo = bytes[off + c * 2].toInt() and 0xFF
            val hi = bytes[off + c * 2 + 1].toInt()
            sum += (hi shl 8) or lo
        }
        dst.add((sum / ch).toShort())
        off += frameBytes
    }
}

fun peaksJson(peaks: List<Float>): String =
    peaks.joinToString(separator = ",", prefix = "{\"version\":1,\"peaks\":[", postfix = "]}") { v ->
        val scaled = (v.coerceIn(0f, 1f) * 1000f).roundToInt()
        val whole = scaled / 1000
        val frac = (scaled % 1000).toString().padStart(3, '0')
        "$whole.$frac"
    }
