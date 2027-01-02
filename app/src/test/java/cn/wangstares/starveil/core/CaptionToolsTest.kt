package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Caption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionToolsTest {
    private val caps = listOf(
        Caption("c1", 1.0, 2.0, "星幕 星幕", "StarVeil"),
        Caption("c2", 3.0, 4.5, "你好", "hello 星幕"),
    )

    @Test fun replaceWorksOnBothLinesAndCounts() {
        val (next, count) = replaceCaptionText(caps, "星幕", "StarVeil")
        assertEquals(3, count)
        assertEquals("StarVeil StarVeil", next[0].text)
        assertEquals("hello StarVeil", next[1].text2)
        val (again, zero) = replaceCaptionText(caps, "", "x")
        assertEquals(0, zero)
        assertEquals(caps, again)
        val (none, c0) = replaceCaptionText(caps, "不存在", "x")
        assertEquals(0, c0)
        assertEquals(caps, none)
    }

    @Test fun replaceCanDeleteText() {
        val (next, count) = replaceCaptionText(listOf(Caption("c", 0.0, 1.0, "啊 你好 啊")), "啊", "")
        assertEquals(2, count)
        assertEquals(" 你好 ", next.first().text)
    }

    @Test fun shiftCaptionsClampsToTimeline() {
        val (next, changed) = shiftCaptions(caps, 1.0, 10.0)
        assertTrue(changed)
        assertEquals(2.0, next[0].start, 1e-9)
        assertEquals(3.0, next[0].end, 1e-9)
        assertEquals(4.0, next[1].start, 1e-9)
        val (clamped, moved) = shiftCaptions(caps, 20.0, 5.0)
        assertTrue(moved)
        assertTrue(clamped.all { it.end <= 5.0 + 1e-9 && it.start >= 0.0 })
        val (atStart, movedLeft) = shiftCaptions(caps, -100.0, 10.0)
        assertTrue(movedLeft)
        assertTrue(atStart.all { it.start == 0.0 })
        val (same, none) = shiftCaptions(caps, 0.0, 10.0)
        assertFalse(none)
        assertEquals(caps, same)
        val (empty, off) = shiftCaptions(emptyList(), 1.0, 10.0)
        assertFalse(off)
        assertTrue(empty.isEmpty())
    }

    @Test fun duplicateStartAfterPlacesAfterOriginalOrClamps() {
        assertEquals(2.0, duplicateStartAfter(1.0, 2.0, 10.0, 0.1), 1e-9)
        val nearEnd = duplicateStartAfter(8.0, 9.5, 10.0, 0.1)
        assertTrue(nearEnd >= 0.0)
        assertTrue(nearEnd + 1.5 <= 10.0 + 1e-9)
        val full = duplicateStartAfter(0.0, 10.0, 10.0, 0.1)
        assertTrue(full.isFinite())
    }
}
