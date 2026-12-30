package cn.wangstares.starveil

import cn.wangstares.starveil.core.Srt
import cn.wangstares.starveil.model.Caption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtTest {

    private fun cap(start: Double, end: Double, text: String, text2: String? = null) =
        Caption(id = "cap_$start", start = start, end = end, text = text, text2 = text2)

    @Test fun formatTime_zeroAndRounding() {
        assertEquals("00:00:00,000", Srt.formatTime(0.0))
        assertEquals("00:00:00,000", Srt.formatTime(-5.0))
        assertEquals("00:00:01,500", Srt.formatTime(1.5))
        assertEquals("01:01:01,500", Srt.formatTime(3661.5))
        assertEquals("00:01:00,000", Srt.formatTime(59.9999))
        assertEquals("99:59:59,999", Srt.formatTime(99 * 3600.0 + 59 * 60 + 59.999))
    }

    @Test fun parseTime_variousFormats() {
        assertEquals(1.5, Srt.parseTime("00:00:01,500")!!, 1e-9)
        assertEquals(1.5, Srt.parseTime("00:00:01.500")!!, 1e-9)
        assertEquals(3723.25, Srt.parseTime("01:02:03,250")!!, 1e-9)
        assertEquals(0.5, Srt.parseTime("00:00:00,5")!!, 1e-9)
        assertEquals(1.234, Srt.parseTime("  00:00:01,234  ")!!, 1e-9)
        assertNull(Srt.parseTime(""))
        assertNull(Srt.parseTime("abc"))
        assertNull(Srt.parseTime("00:00:01"))
    }

    @Test fun build_sortsByStartAndSkipsBlankSecondLine() {
        val out = Srt.build(
            listOf(
                cap(3.0, 4.0, "第二句", "second"),
                cap(1.0, 2.0, " 第一句 ", "  "),
            )
        )
        val expected = buildString {
            append("1\n")
            append("00:00:01,000 --> 00:00:02,000\n")
            append("第一句\n")
            append("\n")
            append("2\n")
            append("00:00:03,000 --> 00:00:04,000\n")
            append("第二句\n")
            append("second\n")
            append("\n")
        }
        assertEquals(expected, out)
    }

    @Test fun build_emptyListIsEmpty() {
        assertEquals("", Srt.build(emptyList()))
    }

    @Test fun parse_emptyOrGarbageReturnsEmpty() {
        assertTrue(Srt.parse("").isEmpty())
        assertTrue(Srt.parse("   \n\n  ").isEmpty())
        assertTrue(Srt.parse("这不是字幕文件").isEmpty())
        assertTrue(Srt.parse("1\n00:00:01,000 --> 00:00:02,000\n").isEmpty()) // 只有时间没有正文
    }

    @Test fun parse_handlesCrlfAndMissingIndexLine() {
        val content = "1\r\n00:00:01,000 --> 00:00:02,500\r\n你好\r\nHello\r\n\r\n" +
            "00:00:03,000 --> 00:00:04,000\r\n没有序号也可以\r\n"
        val caps = Srt.parse(content)
        assertEquals(2, caps.size)
        assertEquals(1.0, caps[0].start, 1e-9)
        assertEquals(2.5, caps[0].end, 1e-9)
        assertEquals("你好", caps[0].text)
        assertEquals("Hello", caps[0].text2)
        assertEquals("没有序号也可以", caps[1].text)
        assertNull(caps[1].text2)
    }

    @Test fun parse_coercesBadEndAndSorts() {
        val content = "1\n00:00:05,000 --> 00:00:04,000\n时间倒置\n\n" +
            "2\n00:00:01,000 --> 00:00:02,000\n更早\n"
        val caps = Srt.parse(content)
        assertEquals(2, caps.size)
        // 按 start 排序
        assertEquals("更早", caps[0].text)
        assertEquals("时间倒置", caps[1].text)
        assertEquals(5.0, caps[1].start, 1e-9)
        assertEquals(5.2, caps[1].end, 1e-9) // 终点不早于起点 + 0.2s
    }

    @Test fun parse_roundTripsBuildOutput() {
        val original = listOf(
            cap(0.0, 1.25, "把屏幕", "Record the screen"),
            cap(1.5, 3.0, "录成一块星幕", "into a starveil"),
            cap(3.5, 4.75, "只写中文"),
        )
        val parsed = Srt.parse(Srt.build(original))
        assertEquals(original.size, parsed.size)
        for (i in original.indices) {
            assertEquals(original[i].start, parsed[i].start, 0.0015)
            assertEquals(original[i].end, parsed[i].end, 0.0015)
            assertEquals(original[i].text, parsed[i].text)
            assertEquals(original[i].text2, parsed[i].text2)
        }
    }

    @Test fun parse_extraLinesBeyondTwoAreIgnoredSafely() {
        val content = "1\n00:00:01,000 --> 00:00:02,000\n主行\n副行\n多余的第三行\n"
        val caps = Srt.parse(content)
        assertEquals(1, caps.size)
        assertEquals("主行", caps[0].text)
        assertEquals("副行", caps[0].text2)
    }
}