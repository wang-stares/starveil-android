package cn.wangstares.starveil

import cn.wangstares.starveil.core.VisibleRect
import cn.wangstares.starveil.core.activeFrameSpans
import cn.wangstares.starveil.core.animationAt
import cn.wangstares.starveil.core.buildFrameLayout
import cn.wangstares.starveil.core.buildTimelineLayout
import cn.wangstares.starveil.core.clipOutDuration
import cn.wangstares.starveil.core.cropForAspect
import cn.wangstares.starveil.core.defaultAnimation
import cn.wangstares.starveil.core.defaultSegment
import cn.wangstares.starveil.core.defaultTransition
import cn.wangstares.starveil.core.effectiveSourceRect
import cn.wangstares.starveil.core.effectiveTransitionDuration
import cn.wangstares.starveil.core.frameHit
import cn.wangstares.starveil.core.needsOriginalAudioMix
import cn.wangstares.starveil.core.rotationCoverScale
import cn.wangstares.starveil.core.sanitizeCrop
import cn.wangstares.starveil.core.segmentMixFrameCounts
import cn.wangstares.starveil.core.stretchedFrameCount
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.core.timelineHits
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.ClipAnimation
import cn.wangstares.starveil.model.ClipTransition
import cn.wangstares.starveil.model.CropRect
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.StarJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {

    private fun seg(id: String, start: Double, end: Double) = defaultSegment(id, start, end)

    private fun project(segments: List<Segment>) = Project(
        id = "p", name = "t", createdAt = "", updatedAt = "",
        asset = Asset("source.mp4", 1920, 1080, 12.0, 30.0, true),
        segments = segments,
    )

    @Test fun speedScalesOutDurationAndSourceMapping() {
        val s = seg("a", 0.0, 4.0).copy(speed = 2.0)
        assertEquals(2.0, clipOutDuration(s), 1e-9)
        val t = seg("b", 5.0, 9.0).copy(speed = 0.5)
        assertEquals(8.0, clipOutDuration(t), 1e-9)
        val layout = buildTimelineLayout(listOf(s, t))
        assertEquals(10.0, layout.total, 1e-9)
        val hit = timelineToSource(listOf(s, t), 3.0)!!
        assertEquals(1, hit.index)
        assertEquals(5.5, hit.sourceT, 1e-9)
        assertEquals(1.0, hit.localOut, 1e-9)
    }

    @Test fun transitionOverlapsAndClampsToHalfShorterClip() {
        val a = seg("a", 0.0, 2.0)
        val b = seg("b", 2.0, 4.0).copy(transition = ClipTransition("dissolve", 0.5))
        val c = seg("c", 4.0, 6.0).copy(transition = ClipTransition("push-left", 1.5))
        val layout = buildTimelineLayout(listOf(a, b, c))
        assertEquals(0.0, layout.spans[0].start, 1e-9)
        assertEquals(1.5, layout.spans[1].start, 1e-9)
        assertEquals(3.5, layout.spans[1].end, 1e-9)
        // b 与 c 各 2s，转场最长只能 1s
        val td = effectiveTransitionDuration(listOf(a, b, c), 2)
        assertEquals(1.0, td, 1e-9)
        assertEquals(2.5, layout.spans[2].start, 1e-9)
        assertEquals(4.5, layout.total, 1e-9)
        assertEquals("dissolve", layout.spans[1].transitionType)
        // 过短片段不能启用转场
        val tiny = listOf(seg("x", 0.0, 0.3), seg("y", 0.3, 0.6).copy(transition = defaultTransition("dissolve")))
        assertEquals(0.0, effectiveTransitionDuration(tiny, 1), 1e-9)
    }

    @Test fun timelineHitsReturnsBothClipsDuringTransition() {
        val a = seg("a", 0.0, 2.0)
        val b = seg("b", 2.0, 4.0).copy(transition = ClipTransition("dissolve", 0.5))
        val segs = listOf(a, b)
        val mid = timelineHits(segs, 1.75)
        assertNotNull(mid.transition)
        assertEquals(2, mid.hits.size)
        assertEquals(0, mid.hits[0].index)
        assertEquals(1, mid.hits[1].index)
        assertEquals("dissolve", mid.transition!!.type)
        assertEquals(0.5, mid.transition!!.progress, 1e-9)
        assertEquals(1.75, mid.hits[0].sourceT, 1e-9)
        assertEquals(2.25, mid.hits[1].sourceT, 1e-9)
        // 非转场区域只有一路
        val single = timelineHits(segs, 0.5)
        assertNull(single.transition)
        assertEquals(1, single.hits.size)
    }

    @Test fun animationStateRespectsCapAndSlides() {
        val s = seg("a", 0.0, 1.0).copy(
            enter = ClipAnimation("slide-up", 2.0),
            exit = ClipAnimation("fade", 2.0),
        )
        // 片段只有 1s，入场/出场各限到 0.4s，合计 0.8s 不再裁剪
        val start = animationAt(s, 0.0, 1000.0, 500.0)
        assertEquals(1.0, start.alpha, 1e-6)
        assertTrue(start.dy > 0.0)
        val mid = animationAt(s, 0.5, 1000.0, 500.0)
        assertEquals(0.0, mid.dy, 1e-6)
        assertEquals(1.0, mid.alpha, 1e-6)
        val end = animationAt(s, 0.9, 1000.0, 500.0)
        assertTrue(end.alpha < 1.0)
    }

    @Test fun cropAndRotationMath() {
        val c = sanitizeCrop(CropRect(x = 0.9, y = -0.2, w = 0.3, h = 2.0))
        assertEquals(0.3, c.w, 1e-9)
        assertEquals(1.0, c.h, 1e-9)
        assertEquals(0.7, c.x, 1e-9)
        assertEquals(0.0, c.y, 1e-9)
        val cropped = effectiveSourceRect(CropRect(0.25, 0.25, 0.5, 0.5), VisibleRect(0.0, 0.0, 1.0, 1.0))
        assertEquals(0.25, cropped.x, 1e-9)
        assertEquals(0.25, cropped.y, 1e-9)
        assertEquals(0.5, cropped.w, 1e-9)
        assertEquals(0.5, cropped.h, 1e-9)
        val zoomed = effectiveSourceRect(CropRect(0.25, 0.25, 0.5, 0.5), VisibleRect(0.25, 0.25, 0.5, 0.5))
        assertEquals(0.375, zoomed.x, 1e-9)
        assertEquals(0.25, zoomed.w, 1e-9)
        assertTrue(rotationCoverScale(45.0, 16.0 / 9.0) > 1.0)
        assertEquals(1.0, rotationCoverScale(0.0, 1.5), 1e-9)
        val preset = cropForAspect("1:1", 16.0 / 9.0)
        assertEquals(1.0, preset.h, 1e-9)
        assertTrue(preset.w < 1.0)
    }

    @Test fun frameLayoutQuantizesTransitionsAndActiveSpans() {
        val segs = listOf(
            seg("a", 0.0, 2.0),
            seg("b", 2.0, 4.0).copy(speed = 2.0, transition = ClipTransition("dissolve", 0.5)),
        )
        val spans = buildFrameLayout(segs, 30.0)
        assertEquals(2, spans.size)
        assertEquals(60L, spans[0].durF)
        assertEquals(30L, spans[1].durF)
        assertEquals(15L, spans[1].tdF)
        assertEquals(45L, spans[1].startF)
        assertEquals(75L, spans[1].endF)
        assertEquals(listOf(0, 1), activeFrameSpans(spans, 50L))
        assertEquals(listOf(0), activeFrameSpans(spans, 10L))
        assertEquals(listOf(1), activeFrameSpans(spans, 70L))
        val hit = frameHit(segs, spans[1], 60L, 30.0)
        assertEquals(1, hit.index)
        assertEquals(0.5, hit.localOut, 1e-9)
        assertEquals(3.0, hit.sourceT, 1e-9)
    }

    @Test fun audioMixMathFollowsSpeedAndFlagsProcessing() {
        val segs = listOf(seg("a", 0.0, 2.0).copy(speed = 2.0), seg("b", 2.0, 3.0))
        assertEquals(listOf(44100L, 44100L), segmentMixFrameCounts(segs))
        assertEquals(22050L, stretchedFrameCount(44100L, 2.0))
        assertEquals(88200L, stretchedFrameCount(44100L, 0.5))
        assertTrue(needsOriginalAudioMix(project(segs)))
        val plain = project(listOf(seg("a", 0.0, 2.0), seg("b", 2.0, 3.0)))
        assertEquals(false, needsOriginalAudioMix(plain))
        val weighted = project(listOf(seg("a", 0.0, 2.0))).copy(originalVolume = 150.0)
        assertTrue(needsOriginalAudioMix(weighted))
    }

    @Test fun newFieldsRoundTripAndOldProjectsGetDefaults() {
        val oldJson = """
            {
              "id": "old", "name": "旧工程", "createdAt": "", "updatedAt": "",
              "asset": { "file": "a.mp4", "width": 1280, "height": 720, "duration": 4.0, "fps": 30.0, "hasAudio": true },
              "segments": [ { "id": "s", "start": 0.0, "end": 4.0 } ]
            }
        """.trimIndent()
        val old = StarJson.decodeFromString(Project.serializer(), oldJson)
        assertEquals(1.0, old.segments[0].speed, 0.0)
        assertEquals(1.0, old.segments[0].crop.w, 0.0)
        assertEquals("none", old.segments[0].enter.type)
        assertEquals(100.0, old.originalVolume, 0.0)

        val rich = project(listOf(
            seg("a", 0.0, 2.0).copy(
                speed = 1.5,
                crop = CropRect(0.1, 0.2, 0.8, 0.6),
                rotation = 12.0,
                enter = ClipAnimation("zoom", 0.8),
                exit = ClipAnimation("fade", 0.4),
                transition = ClipTransition("white", 0.6),
            )
        )).copy(originalVolume = 140.0)
        val json = StarJson.encodeToString(Project.serializer(), rich)
        val back = StarJson.decodeFromString(Project.serializer(), json)
        assertEquals(rich, back)
        assertEquals(1.5, back.segments[0].speed, 0.0)
        assertEquals(12.0, back.segments[0].rotation, 0.0)
        assertEquals("white", back.segments[0].transition.type)
        assertEquals(140.0, back.originalVolume, 0.0)
    }
}
