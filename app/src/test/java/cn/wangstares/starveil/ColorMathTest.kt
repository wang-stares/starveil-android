package cn.wangstares.starveil

import cn.wangstares.starveil.core.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {

    @Test fun hsvToHex_primaryColors_areExact() {
        assertEquals("#FF0000", ColorMath.hsvToHex(0f, 1f, 1f))
        assertEquals("#00FF00", ColorMath.hsvToHex(120f, 1f, 1f))
        assertEquals("#0000FF", ColorMath.hsvToHex(240f, 1f, 1f))
        assertEquals("#FFFFFF", ColorMath.hsvToHex(0f, 0f, 1f))
        assertEquals("#000000", ColorMath.hsvToHex(123f, 0.8f, 0f))
    }

    @Test fun hsvToHex_wrapsHueOutsideRange() {
        assertEquals("#FF0000", ColorMath.hsvToHex(360f, 1f, 1f))
        assertEquals("#FF0000", ColorMath.hsvToHex(-360f, 1f, 1f))
        assertEquals(ColorMath.hsvToHex(300f, 0.7f, 0.9f), ColorMath.hsvToHex(-60f, 0.7f, 0.9f))
    }

    @Test fun hsvToHex_clampsSaturationAndValue() {
        // 饱和度、明度超界时夹到 1，色相仍为 200° → 全饱和天蓝
        assertEquals("#00AAFF", ColorMath.hsvToHex(200f, 5f, 3f))
        assertEquals("#000000", ColorMath.hsvToHex(200f, -1f, -2f))
    }

    @Test fun hexToHsv_roundTripsKnownColors() {
        val samples = listOf("#2E6BFF", "#22397D", "#080D1F", "#7CE0C3", "#FFC97A", "#FFFFFF", "#000000", "#12141C", "#35275F")
        for (hex in samples) {
            val hsv = ColorMath.hexToHsv(hex)
            assertTrue("应能解析 $hex", hsv != null)
            assertEquals("往返后应还原 $hex", hex, ColorMath.hsvToHex(hsv!!.h, hsv.s, hsv.v))
        }
    }

    @Test fun hexToHsv_knownValues() {
        val red = ColorMath.hexToHsv("#FF0000")!!
        assertEquals(0f, red.h, 1e-3f)
        assertEquals(1f, red.s, 1e-3f)
        assertEquals(1f, red.v, 1e-3f)

        val blue = ColorMath.hexToHsv("#0000FF")!!
        assertEquals(240f, blue.h, 1e-3f)
        assertEquals(1f, blue.s, 1e-3f)

        val grey = ColorMath.hexToHsv("#808080")!!
        assertEquals(0f, grey.s, 1e-3f)
        assertEquals(128f / 255f, grey.v, 1e-3f)

        val magenta = ColorMath.hexToHsv("#FF00FF")!!
        assertEquals(300f, magenta.h, 1e-2f)
    }

    @Test fun normalizeHex_handlesShorthandCaseAndPrefix() {
        assertEquals("#2E6BFF", ColorMath.normalizeHex("2e6bff"))
        assertEquals("#2E6BFF", ColorMath.normalizeHex("#2E6BFF"))
        assertEquals("#2E6BFF", ColorMath.normalizeHex("  #2e6bFf  "))
        assertEquals("#AABBCC", ColorMath.normalizeHex("#abc"))
        assertEquals("#FFFFFF", ColorMath.normalizeHex("fff"))
    }

    @Test fun normalizeHex_rejectsInvalid() {
        assertNull(ColorMath.normalizeHex(""))
        assertNull(ColorMath.normalizeHex("#12"))
        assertNull(ColorMath.normalizeHex("#12345"))
        assertNull(ColorMath.normalizeHex("#1234567"))
        assertNull(ColorMath.normalizeHex("#GGGGGG"))
        assertNull(ColorMath.normalizeHex("#12 456"))
        assertNull(ColorMath.hexToHsv("not-a-color"))
    }

    @Test fun luminance_ordersLightAndDark() {
        assertEquals(1f, ColorMath.luminance("#FFFFFF"), 1e-3f)
        assertEquals(0f, ColorMath.luminance("#000000"), 1e-3f)
        assertTrue(ColorMath.luminance("#EDF3FF") > 0.85f)
        assertTrue(ColorMath.luminance("#080D1F") < 0.1f)
        // "bad" 其实是合法的 3 位十六进制颜色（#BBAADD），非法输入用 zzz
        assertEquals(1f, ColorMath.luminance("zzz"), 1e-3f)
        assertTrue(ColorMath.luminance("bad") < 1f)
    }
}