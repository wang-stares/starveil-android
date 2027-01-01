package cn.wangstares.starveil

import cn.wangstares.starveil.core.TITLE_PRESETS
import cn.wangstares.starveil.core.applyTitlePresetStyle
import cn.wangstares.starveil.core.buildTitleFromPreset
import cn.wangstares.starveil.core.sanitizeTitle
import cn.wangstares.starveil.core.titleAnimState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlesTest {

    @Test fun presetCreatesTitleAtPlayheadWithSafeDuration() {
        val t = buildTitleFromPreset("lower", "t1", 2.0, 10.0, "自定义文字")
        assertEquals("t1", t.id)
        assertEquals("自定义文字", t.text)
        assertEquals("补充说明文字", t.subtext)
        assertEquals(2.0, t.start, 0.0)
        assertEquals(5.2, t.end, 1e-9)
        assertEquals("left", t.align)
        assertEquals("rise", t.enter)
    }

    @Test fun presetClampsNearTimelineEnd() {
        val t = buildTitleFromPreset("hero", "t1", 9.7, 10.0)
        assertEquals(9.6, t.start, 1e-9)
        assertEquals(10.0, t.end, 0.0)
        assertTrue(t.end - t.start >= 0.4 - 1e-9)
    }

    @Test fun applyPresetStyleKeepsTextAndTiming() {
        val base = buildTitleFromPreset("hero", "t1", 1.2, 10.0, "保留我")
        val next = applyTitlePresetStyle(base.copy(end = 4.8, subtext = "副标题"), "tag")
        assertEquals("保留我", next.text)
        assertEquals("副标题", next.subtext)
        assertEquals(1.2, next.start, 0.0)
        assertEquals(4.8, next.end, 0.0)
        val tag = TITLE_PRESETS.first { it.id == "tag" }
        assertEquals(tag.size, next.size, 0.0)
        assertEquals("scale", next.enter)
        assertEquals(82.0, next.bgOpacity, 0.0)
    }

    @Test fun sanitizeClampsRangesAndFillsInvalidFields() {
        val raw = buildTitleFromPreset("hero", "t1", 0.0, 10.0).copy(
            start = -2.0, end = 50.0, x = 180.0, y = -20.0, size = 99.0,
            color = "red", bgColor = "blue", bgOpacity = 140.0, animDuration = 9.0,
            align = "justify", enter = "bounce", exit = "spin",
        )
        val t = sanitizeTitle(raw, 8.0)!!
        assertEquals(0.0, t.start, 0.0)
        assertEquals(8.0, t.end, 0.0)
        assertEquals(100.0, t.x, 0.0)
        assertEquals(0.0, t.y, 0.0)
        assertEquals(18.0, t.size, 0.0)
        assertEquals("#FFFFFF", t.color)
        assertEquals("#0B1220", t.bgColor)
        assertEquals(100.0, t.bgOpacity, 0.0)
        assertEquals(1.2, t.animDuration, 0.0)
        assertEquals("center", t.align)
        assertEquals("rise", t.enter)
        assertEquals("fade", t.exit)
    }

    @Test fun sanitizeDropsTitlesWithNoUsableDuration() {
        val raw = buildTitleFromPreset("hero", "t1", 2.0, 10.0).copy(end = 2.02)
        assertNull(sanitizeTitle(raw, 10.0))
    }

    @Test fun animationReturnsNullOutsideRangeAndWhenTransparent() {
        val t = buildTitleFromPreset("hero", "t1", 1.0, 10.0).copy(end = 3.0, enter = "fade", exit = "fade", animDuration = 0.4)
        assertNull(titleAnimState(t, 0.5))
        assertNull(titleAnimState(t, 3.2))
        assertNull(titleAnimState(t, 1.0))
    }

    @Test fun fadeAnimationHoldsAndAcceleratesOut() {
        val t = buildTitleFromPreset("hero", "t1", 1.0, 10.0).copy(end = 3.0, enter = "fade", exit = "fade", animDuration = 0.4)
        assertEquals(0.5, titleAnimState(t, 1.2)!!.alpha, 1e-9)
        val hold = titleAnimState(t, 2.0)!!
        assertEquals(1.0, hold.alpha, 0.0)
        assertEquals(0.0, hold.dyEm, 0.0)
        assertEquals(1.0, hold.scale, 0.0)
        // 出场：r=0.5 → q=0.5 → easeInCubic(q)=0.125 → alpha 0.875
        assertEquals(0.875, titleAnimState(t, 2.8)!!.alpha, 1e-9)
    }

    @Test fun riseAndScaleAnimationsStartSmaller() {
        val rise = buildTitleFromPreset("hero", "t1", 1.0, 10.0).copy(end = 3.0, enter = "rise", exit = "none", animDuration = 0.4)
        val earlyRise = titleAnimState(rise, 1.1)!!
        assertTrue(earlyRise.dyEm > 0.0)
        assertTrue(earlyRise.alpha > 0.0 && earlyRise.alpha < 1.0)
        assertEquals(0.0, titleAnimState(rise, 2.0)!!.dyEm, 0.0)

        val scale = buildTitleFromPreset("hero", "t1", 1.0, 10.0).copy(end = 3.0, enter = "scale", exit = "scale", animDuration = 0.4)
        val earlyScale = titleAnimState(scale, 1.1)!!
        assertTrue(earlyScale.scale > 0.86 && earlyScale.scale < 1.0)
        assertEquals(1.0, titleAnimState(scale, 2.0)!!.scale, 1e-9)
        val late = titleAnimState(scale, 2.9)!!
        assertTrue(late.scale < 1.0 && late.scale >= 0.86)
        assertNotNull(titleAnimState(scale, 2.0))
    }
}
