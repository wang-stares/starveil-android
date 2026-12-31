package cn.wangstares.starveil.core

import kotlin.math.roundToInt

/** 录制与导出帧率统一区间：15–240 fps 无级调节（1 fps 步进），覆盖 120/144/165/180/185/240Hz 高刷设备 */
const val FPS_MIN = 15
const val FPS_MAX = 240
const val FPS_DEFAULT = 30
val FPS_PRESETS = listOf(24, 30, 50, 60, 90, 120, 144, 165, 180, 185, 240)

/** 把任意帧率收拢到合法整数范围 */
fun clampFps(fps: Int): Int = fps.coerceIn(FPS_MIN, FPS_MAX)

/**
 * 按设备编码器能力上限收拢请求帧率：请求值先收进 15–240，
 * 硬件上限低于请求时回退到硬件上限（不会高于请求值），用于导出前避免 configure 失败。
 */
fun capFpsToHardware(fps: Int, hardwareMax: Int): Int {
    val requested = clampFps(fps)
    if (hardwareMax <= 0) return requested
    return minOf(requested, hardwareMax.coerceIn(FPS_MIN, FPS_MAX)).coerceAtLeast(FPS_MIN)
}

/** 按素材帧率给出默认导出帧率；过小或异常回退到 30 */
fun fpsFromAsset(assetFps: Double): Int {
    if (!assetFps.isFinite() || assetFps < FPS_MIN) return FPS_DEFAULT
    return clampFps(assetFps.roundToInt())
}
