package cn.wangstares.starveil

import cn.wangstares.starveil.core.EASING_GENTLE
import cn.wangstares.starveil.core.EASING_SILKY
import cn.wangstares.starveil.core.EASING_SNAPPY
import cn.wangstares.starveil.core.EASINGS
import cn.wangstares.starveil.core.ZoomSample
import cn.wangstares.starveil.core.buildZoomSessions
import cn.wangstares.starveil.core.canvasSize
import cn.wangstares.starveil.core.clamp
import cn.wangstares.starveil.core.computeLayout
import cn.wangstares.starveil.core.easingOf
import cn.wangstares.starveil.core.hexRgb
import cn.wangstares.starveil.core.lerp
import cn.wangstares.starveil.core.smoothstep
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.core.timelineStarts
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.core.visibleRect
import cn.wangstares.starveil.core.zoomAt
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.ZoomStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {

    /* ---------------- 基础数学 ---------------- */

    @Test fun clamp_and_lerp() {
        assertEquals(5.0, clamp(5.0, 0.0, 10.0), 0.0)
        assertEquals(0.0, clamp(-3.0, 0.0, 10.0), 0.0)
        assertEquals(10.0, clamp(99.0, 0.0, 10.0), 0.0)
        assertEquals(2.5, lerp(0.0, 10.0, 0.25), 1e-9)
    }

    @Test fun smoothstep_endpointsAndMonotonic() {
        assertEquals(0.0, smoothstep(0.0, 1.0, 0.0), 1e-9)
        assertEquals(1.0, smoothstep(0.0, 1.0, 1.0), 1e-9)
        assertEquals(0.5, smoothstep(0.0, 1.0, 0.5), 1e-9)
        assertEquals(0.0, smoothstep(0.0, 1.0, -5.0), 1e-9)
        assertEquals(1.0, smoothstep(0.0, 1.0, 5.0), 1e-9)
        var prev = -1.0
        for (i in 0..20) {
            val v = smoothstep(0.0, 1.0, i / 20.0)
            assertTrue(v >= prev)
            prev = v
        }
        // 区间退化时不除零
        assertEquals(1.0, smoothstep(1.0, 1.0, 1.0), 1e-9)
        assertEquals(0.0, smoothstep(1.0, 1.0, 0.5), 1e-9)
    }

    @Test fun easings_allThreeProfilesPresent() {
        assertEquals(setOf(EASING_SILKY, EASING_SNAPPY, EASING_GENTLE), EASINGS.keys)
        // 未知缓动名回退到 silky
        assertEquals(easingOf(EASING_SILKY), easingOf("不存在"))
        assertEquals(0.46, easingOf("不存在").zoomIn, 1e-9)
        assertEquals(0.62, easingOf(EASING_SILKY).zoomOut, 1e-9)
    }

    /* ---------------- 画布 ---------------- */

    @Test fun canvasSize_commonRatios() {
        assertEquals(Pair(1920, 1080), canvasSize("16:9", 1080))
        assertEquals(Pair(1280, 720), canvasSize("16:9", 720))
        // 竖屏 1080p 是 1080×1920，与桌面端、预览画布预览尺寸保持一致
        assertEquals(Pair(1080, 1920), canvasSize("9:16", 1080))
        assertEquals(Pair(720, 1280), canvasSize("9:16", 720))
        assertEquals(Pair(2160, 3840), canvasSize("9:16", 2160))
        assertEquals(Pair(720, 720), canvasSize("1:1", 720))
        assertEquals(Pair(1440, 1080), canvasSize("4:3", 1080))
        assertEquals(Pair(1080, 1440), canvasSize("3:4", 1080))
        assertEquals(Pair(720, 960), canvasSize("3:4", 720))
        assertEquals(Pair(2580, 1080), canvasSize("2.39:1", 1080))
        assertEquals(Pair(1080, 2580), canvasSize("1:2.39", 1080))
        assertEquals(Pair(1680, 720), canvasSize("21:9", 720))
        assertEquals(Pair(2520, 1080), canvasSize("21:9", 1080))
        assertEquals(Pair(1920, 1080), canvasSize("未知比例", 1080))
    }

    @Test fun canvasSize_alwaysEvenAndClampsSmallHeight() {
        for (ratio in listOf("16:9", "9:16", "1:1", "4:3", "21:9")) {
            for (h in listOf(100, 360, 480, 720, 1080, 2160)) {
                val (w, hh) = canvasSize(ratio, h)
                assertTrue("$ratio/$h 宽应为偶数", w % 2 == 0)
                assertTrue(w >= 16)
                assertTrue(hh >= 240)
            }
        }
    }

    @Test fun computeLayout_fullBleedZeroPadding() {
        val scene = Scene(padding = 0.0, radius = 0.0, shadow = 0.0)
        val l = computeLayout(1920, 1080, scene, 16.0 / 9.0)
        assertEquals(0.0, l.x, 1e-6)
        assertEquals(0.0, l.y, 1e-6)
        assertEquals(1920.0, l.w, 1e-6)
        assertEquals(1080.0, l.h, 1e-6)
        assertEquals(0.0, l.radius, 1e-6)
        assertEquals(0.0, l.shadowBlur, 1e-6)
        assertEquals(0.0, l.shadowAlpha, 1e-6)
    }

    @Test fun computeLayout_paddingAndLetterbox() {
        val scene = Scene(padding = 5.0, radius = 2.0, shadow = 50.0)
        // 竖屏素材放进横屏画布：应受高度约束并水平居中
        val l = computeLayout(1920, 1080, scene, 9.0 / 16.0)
        val pad = 0.05 * 1080.0
        val boxH = 1080.0 - pad * 2
        val expectW = boxH * 9.0 / 16.0
        assertEquals(pad, l.y, 1e-6)
        assertEquals(boxH, l.h, 1e-6)
        assertEquals(expectW, l.w, 1e-6)
        assertEquals((1920.0 - expectW) / 2.0, l.x, 1e-6)
        assertEquals(0.02 * expectW, l.radius, 1e-6)
        assertEquals(0.5 * 1080.0 * 0.075, l.shadowBlur, 1e-6)
        assertEquals(0.5 * 1080.0 * 0.028, l.shadowOffsetY, 1e-6)
        assertEquals(0.5 * 0.62, l.shadowAlpha, 1e-6)
    }

    @Test fun hexRgb_parsesAndFallsBackToWhite() {
        assertEquals(listOf(46.0, 107.0, 255.0), hexRgb("#2E6BFF").toList())
        assertEquals(listOf(255.0, 255.0, 255.0), hexRgb("#FFF").toList())
        assertEquals(listOf(0.0, 0.0, 0.0), hexRgb("000000").toList())
        assertEquals(listOf(255.0, 255.0, 255.0), hexRgb("zzz").toList())
    }

    @Test fun computeLayout_framesExpandOuterAndShrinkContent() {
        val base = computeLayout(1920, 1080, Scene(padding = 5.0, radius = 2.0, shadow = 50.0), 16.0 / 9.0)
        val win = computeLayout(1920, 1080, Scene(padding = 5.0, radius = 2.0, shadow = 50.0, frame = "window-dark"), 16.0 / 9.0)
        assertTrue(win.barHeight > 0.0)
        assertTrue(win.h < base.h)
        assertEquals(win.content.y - win.barHeight, win.outer.y, 1e-6)
        assertEquals(win.content.h + win.barHeight, win.outer.h, 1e-6)
        val phone = computeLayout(1920, 1080, Scene(padding = 5.0, radius = 2.0, shadow = 50.0, frame = "phone"), 16.0 / 9.0)
        assertTrue(phone.bezel > 0.0)
        assertTrue(phone.w < base.w && phone.h < base.h)
        assertEquals(phone.content.x - phone.bezel, phone.outer.x, 1e-6)
        assertEquals(phone.content.w + phone.bezel * 2.0, phone.outer.w, 1e-6)
        assertEquals(phone.content.y - phone.bezel, phone.outer.y, 1e-6)
    }

    @Test fun zoomAt_pushModeUsesTimelineAndIgnoresClicks() {
        val style = ZoomStyle(enabled = true, mode = "push", scale = 1.12)
        val clicks = listOf(click(1.0, 0.2, 0.2))
        assertEquals(1.0, zoomAt(0.0, clicks, style, 0.0, 8.0).z, 1e-9)
        assertEquals(1.06, zoomAt(4.0, clicks, style, 4.0, 8.0).z, 1e-3)
        val end = zoomAt(8.0, clicks, style, 8.0, 8.0)
        assertEquals(1.12, end.z, 1e-9)
        assertEquals(0.5, end.fx, 1e-9)
        assertEquals(0.5, end.fy, 1e-9)
        assertEquals(0, buildZoomSessions(clicks, style).size)
        // 时长未知时退回 1.0×
        assertEquals(1.0, zoomAt(4.0, clicks, style).z, 1e-9)
    }

    /* ---------------- 运镜 ---------------- */

    private fun click(t: Double, x: Double = 0.5, y: Double = 0.5, enabled: Boolean = true) =
        ClickEvent(id = "c$t", t = t, x = x, y = y, enabled = enabled)

    @Test fun buildZoomSessions_disabledOrEmpty() {
        val c = listOf(click(1.0))
        assertTrue(buildZoomSessions(c, ZoomStyle(enabled = false)).isEmpty())
        assertTrue(buildZoomSessions(emptyList(), ZoomStyle()).isEmpty())
        assertTrue(buildZoomSessions(listOf(click(1.0, enabled = false)), ZoomStyle()).isEmpty())
    }

    @Test fun buildZoomSessions_singleClickTiming() {
        val style = ZoomStyle(scale = 1.9, dwell = 2.4, easing = EASING_SILKY, mode = "classic")
        val s = buildZoomSessions(listOf(click(1.0)), style).single()
        assertEquals(1.0, s.start, 1e-9)
        assertEquals(1.0 + 2.4, s.holdEnd, 1e-9)
        assertEquals(1.0 + 2.4 + 0.62, s.end, 1e-9)
        assertEquals(1, s.clicks.size)
    }

    @Test fun buildZoomSessions_nearClicksMergeFarClicksSplit() {
        val style = ZoomStyle(dwell = 2.4, easing = EASING_SILKY)
        // 间隔 1.0s < dwell + zoomOut*0.55 = 2.741s → 合并为一次连续运镜
        val merged = buildZoomSessions(listOf(click(1.0, 0.3, 0.3), click(2.0, 0.7, 0.7)), style)
        assertEquals(1, merged.size)
        assertEquals(2, merged[0].clicks.size)
        assertEquals(2.0 + 2.4, merged[0].holdEnd, 1e-9)

        // 间隔 3.5s > 2.741s → 拆成两次独立运镜
        val split = buildZoomSessions(listOf(click(1.0), click(4.5)), style)
        assertEquals(2, split.size)
        assertEquals(1.0, split[0].start, 1e-9)
        assertEquals(4.5, split[1].start, 1e-9)
    }

    @Test fun buildZoomSessions_filtersDisabledAndSorts() {
        val style = ZoomStyle(dwell = 1.0, easing = EASING_SNAPPY)
        val list = listOf(click(5.0, enabled = false), click(3.0), click(1.0))
        val sessions = buildZoomSessions(list, style)
        // 3.0 与 1.0 间隔 2.0 > 1.0 + 0.36*0.55 ≈ 1.198 → 两次
        assertEquals(2, sessions.size)
        assertEquals(1.0, sessions[0].start, 1e-9)
        assertEquals(3.0, sessions[1].start, 1e-9)
    }

    @Test fun zoomAt_noZoomOutsideSessions() {
        val style = ZoomStyle()
        val clicks = listOf(click(2.0))
        assertEquals(1.0, zoomAt(0.0, clicks, style).z, 1e-9)
        assertEquals(1.0, zoomAt(1.99, clicks, style).z, 1e-9)
        assertEquals(1.0, zoomAt(10.0, clicks, style).z, 1e-9)
        assertEquals(1.0, zoomAt(2.5, clicks, ZoomStyle(enabled = false)).z, 1e-9)
        assertEquals(ZoomSample(1.0, 0.5, 0.5), zoomAt(2.5, emptyList(), style))
    }

    @Test fun zoomAt_peaksOnHoldAndReturnsToWide() {
        val style = ZoomStyle(scale = 1.9, dwell = 2.4, easing = EASING_SILKY, mode = "classic")
        val clicks = listOf(click(1.0, 0.3, 0.7))
        // 停留区间内：完全放大
        assertEquals(1.9, zoomAt(2.0, clicks, style).z, 1e-6)
        assertEquals(1.9, zoomAt(3.3, clicks, style).z, 1e-6)
        // 回落结束后回到 1.0
        assertEquals(1.0, zoomAt(1.0 + 2.4 + 0.62 + 0.01, clicks, style).z, 1e-6)
        // 焦点跟随点击位置
        val z = zoomAt(2.0, clicks, style)
        assertEquals(0.3, z.fx, 1e-9)
        assertEquals(0.7, z.fy, 1e-9)
    }

    @Test fun zoomAt_flowModePushesCloserWhilePanning() {
        val classic = ZoomStyle(scale = 1.9, dwell = 2.4, easing = EASING_SILKY, mode = "classic")
        val flow = classic.copy(mode = "flow")
        val clicks = listOf(click(0.5, 0.2, 0.5), click(1.6, 0.8, 0.5))
        val c = zoomAt(1.8, clicks, classic).z
        val f = zoomAt(1.8, clicks, flow).z
        assertTrue("flow($f) 应比 classic($c) 额外推近", f > c + 0.01)
        assertTrue("flow 倍率不应超过 3.2", f <= 3.2 + 1e-9)
        // 单次点击没有平移，两种模式完全一致
        val single = listOf(click(0.5, 0.2, 0.5))
        assertEquals(zoomAt(1.2, single, classic).z, zoomAt(1.2, single, flow).z, 1e-9)
    }

    @Test fun zoomAt_pansBetweenMultipleClicks() {
        val style = ZoomStyle(scale = 2.0, dwell = 3.0, easing = EASING_SILKY)
        val clicks = listOf(click(1.0, 0.2, 0.2), click(2.0, 0.8, 0.8))
        // 第二次点击后一段时间，焦点应明显偏向第二个点
        val after = zoomAt(2.6, clicks, style)
        assertTrue("焦点应向右移动: ${after.fx}", after.fx > 0.5)
        assertTrue("焦点应向下移动: ${after.fy}", after.fy > 0.5)
        assertTrue("移动过程中仍在放大: ${after.z}", after.z > 1.0)
    }

    @Test fun visibleRect_clampsToFrame() {
        assertEquals(1.0, visibleRect(ZoomSample(1.0, 0.5, 0.5)).w, 1e-9)
        val r = visibleRect(ZoomSample(2.0, 0.5, 0.5))
        assertEquals(0.25, r.x, 1e-9)
        assertEquals(0.25, r.y, 1e-9)
        assertEquals(0.5, r.w, 1e-9)
        assertEquals(0.5, r.h, 1e-9)
        // 焦点在角落：窗口不能越出画面
        val corner = visibleRect(ZoomSample(4.0, 0.0, 1.0))
        assertEquals(0.0, corner.x, 1e-9)
        assertEquals(0.75, corner.y, 1e-9)
        assertEquals(0.25, corner.w, 1e-9)
        assertEquals(0.25, corner.h, 1e-9)
    }

    /* ---------------- 时间线映射 ---------------- */

    private fun projectWith(segments: List<Segment>) = Project(
        id = "p", name = "t", createdAt = "", updatedAt = "",
        asset = Asset(file = "source.mp4", width = 1920, height = 1080, duration = 10.0, fps = 30.0, hasAudio = true),
        segments = segments,
    )

    @Test fun timelineDuration_sumsAndIgnoresNegative() {
        assertEquals(0.0, timelineDuration(projectWith(emptyList())), 1e-9)
        val segs = listOf(Segment("a", 0.0, 2.0), Segment("b", 5.0, 7.0), Segment("c", 8.0, 6.0))
        assertEquals(4.0, timelineDuration(projectWith(segs)), 1e-9)
        assertEquals(listOf(0.0, 2.0, 4.0), timelineStarts(segs))
    }

    @Test fun timelineToSource_withinAndAcrossSegments() {
        val segs = listOf(Segment("a", 0.0, 2.0), Segment("b", 5.0, 7.0))
        val h0 = timelineToSource(segs, 0.0)!!
        assertEquals(0, h0.index)
        assertEquals(0.0, h0.sourceT, 1e-9)
        assertEquals("a", h0.segmentId)

        val h1 = timelineToSource(segs, 1.25)!!
        assertEquals(0, h1.index)
        assertEquals(1.25, h1.sourceT, 1e-9)
        assertEquals(1.25, h1.localT, 1e-9)

        // 第二段的第 0.5 秒 → 源时间 5.5
        val h2 = timelineToSource(segs, 2.5)!!
        assertEquals(1, h2.index)
        assertEquals(5.5, h2.sourceT, 1e-9)
        assertEquals(0.5, h2.localT, 1e-9)
        assertEquals("b", h2.segmentId)

        // 恰好踩在两段交界：归前一段末尾
        val hEdge = timelineToSource(segs, 2.0)!!
        assertEquals(0, hEdge.index)
        assertEquals(2.0, hEdge.sourceT, 1e-9)

        // 超出总时长：夹到最后一段结尾
        val hEnd = timelineToSource(segs, 99.0)!!
        assertEquals(1, hEnd.index)
        assertEquals(7.0, hEnd.sourceT, 1e-9)
        assertEquals(2.0, hEnd.localT, 1e-9)

        // 负数：夹到第一段开头
        val hNeg = timelineToSource(segs, -1.0)!!
        assertEquals(0, hNeg.index)
        assertEquals(0.0, hNeg.sourceT, 1e-9)

        assertNull(timelineToSource(emptyList(), 0.5))
    }

    @Test fun timelineToSource_skipsEmptySegments() {
        val segs = listOf(Segment("zero", 2.0, 2.0), Segment("real", 3.0, 5.0))
        val hit = timelineToSource(segs, 0.5)
        assertNotNull(hit)
        assertEquals("real", hit!!.segmentId)
        assertEquals(3.5, hit.sourceT, 1e-9)
    }
}