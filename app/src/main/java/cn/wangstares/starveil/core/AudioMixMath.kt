package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import kotlin.math.abs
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

/** 主时间线每段在混音 PCM 中的输出帧数（考虑变速），按时间线顺序累计。 */
fun segmentMixFrameCounts(segments: List<Segment>): List<Long> =
    buildTimelineLayout(segments).spans.map { sp ->
        (sp.duration * MIX_SAMPLE_RATE).roundToLong().coerceAtLeast(0L)
    }

/** 原声是否需要走混音管线：变速、转场交叉淡化或原声音量改动任一命中。 */
fun needsOriginalAudioMix(project: Project): Boolean {
    if (!project.audioMute && abs(project.originalVolume - 100.0) > 1e-6) return true
    val segs = project.segments
    for ((i, seg) in segs.withIndex()) {
        if (abs(clipSpeed(seg) - 1.0) > 1e-6) return true
        if (effectiveTransitionDuration(segs, i) > 0.001) return true
    }
    return false
}

/** 原生 PCM 输出帧数：变速后 segments 的时长（浮点）乘以采样率。 */
fun stretchedFrameCount(srcFrames: Long, speed: Double): Long =
    if (srcFrames <= 0L) 0L else (srcFrames / clipSpeedValue(speed)).roundToLong().coerceAtLeast(1L)

private fun clipSpeedValue(speed: Double): Double =
    if (!speed.isFinite()) 1.0 else speed.coerceIn(SPEED_MIN, SPEED_MAX)

/** 配乐循环取帧：超出配乐长度后从头再来。 */
fun loopFrameIndex(frame: Long, musicFrames: Long): Long =
    if (musicFrames <= 0L) 0L else ((frame % musicFrames) + musicFrames) % musicFrames

/** 单帧混合：原声保持原音量，配乐按 0–100 音量缩放，最后做限幅。 */
fun mixSample(original: Int, music: Int, musicVolumePercent: Double): Short {
    val gain = musicVolumePercent.coerceIn(0.0, 100.0) / 100.0
    val sum = original + music * gain
    return sum.coerceIn(-MIX_PEAK_LIMIT.toDouble(), MIX_PEAK_LIMIT.toDouble()).roundToInt().toShort()
}
