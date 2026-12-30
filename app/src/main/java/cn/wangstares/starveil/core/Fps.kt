package cn.wangstares.starveil.core

import kotlin.math.roundToInt

/** 录制与导出帧率统一区间：15–60 fps 无级调节（1 fps 步进） */
const val FPS_MIN = 15
const val FPS_MAX = 60
const val FPS_DEFAULT = 30
val FPS_PRESETS = listOf(24, 30, 50, 60)

/** 把任意帧率收拢到合法整数范围 */
fun clampFps(fps: Int): Int = fps.coerceIn(FPS_MIN, FPS_MAX)

/** 按素材帧率给出默认导出帧率；过小或异常回退到 30 */
fun fpsFromAsset(assetFps: Double): Int {
    if (!assetFps.isFinite() || assetFps < FPS_MIN) return FPS_DEFAULT
    return clampFps(assetFps.roundToInt())
}
