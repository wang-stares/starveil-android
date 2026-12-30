package cn.wangstares.starveil.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 纯 Kotlin 的颜色换算工具（不依赖 android.graphics），方便单元测试。
 * HSV：h ∈ [0,360)、s ∈ [0,1]、v ∈ [0,1]；十六进制统一输出大写 "#RRGGBB"。
 */
object ColorMath {

    data class Hsv(val h: Float, val s: Float, val v: Float)

    /** HSV → "#RRGGBB"。超出范围的值会被收敛到合法区间。 */
    fun hsvToHex(h: Float, s: Float, v: Float): String {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        val (r1, g1, b1) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    /**
     * 把用户输入的任意颜色写法规范化成 "#RRGGBB"：
     * 支持带不带 "#"、3 位缩写、大小写、首尾空格；非法输入返回 null。
     */
    fun normalizeHex(input: String): String? {
        var s = input.trim()
        if (s.startsWith("#")) s = s.substring(1)
        if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
        if (s.length != 6) return null
        if (!s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return "#" + s.uppercase(Locale.US)
    }

    /** "#RRGGBB" / "RRGGBB" / "#RGB" → HSV；非法输入返回 null。 */
    fun hexToHsv(hex: String): Hsv? {
        val norm = normalizeHex(hex) ?: return null
        val r = norm.substring(1, 3).toInt(16) / 255f
        val g = norm.substring(3, 5).toInt(16) / 255f
        val b = norm.substring(5, 7).toInt(16) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val v = max
        val s = if (max <= 0f) 0f else d / max
        var h = when {
            d <= 1e-6f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        if (h < 0f) h += 360f
        return Hsv(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
    }

    /** 十六进制颜色对应的简单相对亮度（0..1），用于决定叠在上面的文字用深色还是浅色。 */
    fun luminance(hex: String): Float {
        val norm = normalizeHex(hex) ?: return 1f
        val r = norm.substring(1, 3).toInt(16) / 255f
        val g = norm.substring(3, 5).toInt(16) / 255f
        val b = norm.substring(5, 7).toInt(16) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}