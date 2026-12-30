package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Segment
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 混音管线统一使用 44.1 kHz 双声道 16-bit PCM。 */
const val MIX_SAMPLE_RATE = 44100
const val MIX_CHANNELS = 2
const val MIX_BYTES_PER_FRAME = 4

/** 混音峰值上限：约 0.96 满刻度，避免原声与配乐叠加后硬削波。 */
const val MIX_PEAK_LIMIT = 31456

fun mixFrameCount(durationSeconds: Double): Long =
    if (durationSeconds <= 0.0) 0L else (durationSeconds * MIX_SAMPLE_RATE).roundToLong()

/** 主时间线每段在混音 PCM 中的输出帧数，按时间线顺序累计。 */
fun segmentMixFrameCounts(segments: List<Segment>): List<Long> =
    segments.map { seg ->
        val len = (seg.end - seg.start).coerceAtLeast(0.0)
        (len * MIX_SAMPLE_RATE).roundToLong().coerceAtLeast(0L)
    }

/** 配乐循环取帧：超出配乐长度后从头再来。 */
fun loopFrameIndex(frame: Long, musicFrames: Long): Long =
    if (musicFrames <= 0L) 0L else ((frame % musicFrames) + musicFrames) % musicFrames

/** 单帧混合：原声保持原音量，配乐按 0–100 音量缩放，最后做限幅。 */
fun mixSample(original: Int, music: Int, musicVolumePercent: Double): Short {
    val gain = musicVolumePercent.coerceIn(0.0, 100.0) / 100.0
    val sum = original + music * gain
    return sum.coerceIn(-MIX_PEAK_LIMIT.toDouble(), MIX_PEAK_LIMIT.toDouble()).roundToInt().toShort()
}
