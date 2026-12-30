package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Scene
import kotlin.math.cos
import kotlin.math.sin

/** 剪映式滤镜预设：与桌面端 FILTER_PRESETS 保持同一组参数。 */
data class ColorFilterPreset(
    val id: String,
    val name: String,
    val blurb: String,
    val brightness: Double,
    val contrast: Double,
    val saturation: Double,
    val hue: Double,
    val swatchFrom: Long,
    val swatchTo: Long,
)

object ColorFilters {
    val all: List<ColorFilterPreset> = listOf(
        ColorFilterPreset("none", "原图", "不做调色", 0.0, 0.0, 0.0, 0.0, 0xFFDCE6F4, 0xFFF7F9FE),
        ColorFilterPreset("clear", "清透", "提亮、轻提对比", 4.0, 6.0, 10.0, 0.0, 0xFFC9E6FF, 0xFFF2FBFF),
        ColorFilterPreset("warm", "暖阳", "微暖肤色与日光", 5.0, 4.0, 12.0, -8.0, 0xFFFFD7A8, 0xFFFFF0D9),
        ColorFilterPreset("cool", "冷调", "清冷蓝调", 0.0, 6.0, 8.0, 14.0, 0xFFB8D5FF, 0xFFEAF4FF),
        ColorFilterPreset("film", "胶片", "低饱和电影感", -3.0, 10.0, -14.0, -6.0, 0xFFC9B99B, 0xFFEFE6D4),
        ColorFilterPreset("vivid", "鲜明", "高对比高饱和", 3.0, 12.0, 24.0, 0.0, 0xFFFF9D7A, 0xFFFFE37A),
        ColorFilterPreset("mono", "黑白", "经典灰度", 0.0, 8.0, -100.0, 0.0, 0xFF9FA4AD, 0xFFE5E7EB),
        ColorFilterPreset("dusk", "暮色", "压暗、偏紫蓝", -6.0, 10.0, 6.0, -18.0, 0xFF7A78B8, 0xFFD8C7E8),
    )

    fun byId(id: String): ColorFilterPreset = all.firstOrNull { it.id == id } ?: all.first()
}

/**
 * 与桌面端一致的调色管线：亮度 → 对比度 → 饱和度 → 色相。
 * 输出 Android ColorMatrix 可直接使用的 4×5 浮点矩阵；中性参数返回 null 跳过绘制滤镜。
 */
object ColorGrade {
    fun isNeutral(scene: Scene): Boolean =
        scene.brightness == 0.0 && scene.contrast == 0.0 && scene.saturation == 0.0 && scene.hue == 0.0

    fun matrix(scene: Scene): FloatArray? {
        if (isNeutral(scene)) return null
        val bf = (1.0 + scene.brightness.coerceIn(-100.0, 100.0) / 100.0)
        val cf = (1.0 + scene.contrast.coerceIn(-100.0, 100.0) / 100.0)
        val s = (1.0 + scene.saturation.coerceIn(-100.0, 100.0) / 100.0)
        val rad = Math.toRadians(scene.hue.coerceIn(-180.0, 180.0))
        val cosH = cos(rad)
        val sinH = sin(rad)

        val sat = arrayOf(
            doubleArrayOf(0.213 + 0.787 * s, 0.715 - 0.715 * s, 0.072 - 0.072 * s),
            doubleArrayOf(0.213 - 0.213 * s, 0.715 + 0.285 * s, 0.072 - 0.072 * s),
            doubleArrayOf(0.213 - 0.213 * s, 0.715 - 0.715 * s, 0.072 + 0.928 * s),
        )
        val hue = arrayOf(
            doubleArrayOf(0.213 + cosH * 0.787 - sinH * 0.213, 0.715 - cosH * 0.715 - sinH * 0.715, 0.072 - cosH * 0.072 + sinH * 0.928),
            doubleArrayOf(0.213 - cosH * 0.213 + sinH * 0.143, 0.715 + cosH * 0.285 + sinH * 0.140, 0.072 - cosH * 0.072 - sinH * 0.283),
            doubleArrayOf(0.213 - cosH * 0.213 - sinH * 0.787, 0.715 - cosH * 0.715 + sinH * 0.715, 0.072 + cosH * 0.928 + sinH * 0.072),
        )
        val hs = mul3(hue, sat)
        val scale = bf * cf
        val bias = 0.5 * (1.0 - cf) // 归一化 0..1 下的对比度偏移
        val biasOut = add3(mulVec3(hs, doubleArrayOf(bias, bias, bias)), doubleArrayOf(0.0, 0.0, 0.0))

        val m = FloatArray(20)
        for (r in 0..2) {
            for (c in 0..2) m[r * 5 + c] = (hs[r][c] * scale).toFloat()
            m[r * 5 + 3] = 0f
            m[r * 5 + 4] = (biasOut[r] * 255.0).toFloat()
        }
        m[15] = 0f; m[16] = 0f; m[17] = 0f; m[18] = 1f; m[19] = 0f
        return m
    }

    /** 0..255 RGB → 0..255 RGB，供单测验证矩阵行为。 */
    fun applyMatrix(m: FloatArray, r: Double, g: Double, b: Double): DoubleArray {
        fun row(i: Int): Double = m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b + m[i * 5 + 4]
        return doubleArrayOf(row(0).coerceIn(0.0, 255.0), row(1).coerceIn(0.0, 255.0), row(2).coerceIn(0.0, 255.0))
    }

    private fun mul3(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> =
        Array(3) { r -> DoubleArray(3) { c -> a[r][0] * b[0][c] + a[r][1] * b[1][c] + a[r][2] * b[2][c] } }

    private fun mulVec3(a: Array<DoubleArray>, v: DoubleArray): DoubleArray =
        DoubleArray(3) { r -> a[r][0] * v[0] + a[r][1] * v[1] + a[r][2] * v[2] }

    private fun add3(a: DoubleArray, b: DoubleArray): DoubleArray = DoubleArray(3) { a[it] + b[it] }
}
