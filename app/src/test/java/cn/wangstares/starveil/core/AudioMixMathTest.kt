package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixMathTest {
    @Test fun frameCountMatchesDuration() {
        assertEquals(44100L, mixFrameCount(1.0))
        assertEquals(0L, mixFrameCount(-2.0))
    }

    @Test fun segmentFrameCountsFollowTimelineOrder() {
        val segs = listOf(Segment("a", 0.0, 1.5), Segment("b", 4.0, 5.0))
        assertEquals(listOf(66150L, 44100L), segmentMixFrameCounts(segs))
    }

    @Test fun musicLoopsAtBoundary() {
        assertEquals(0L, loopFrameIndex(0, 100))
        assertEquals(50L, loopFrameIndex(350, 100))
        assertEquals(0L, loopFrameIndex(100, 100))
        assertEquals(0L, loopFrameIndex(10, 0))
    }

    @Test fun mixKeepsOriginalAndScalesMusic() {
        assertEquals(1400, mixSample(1000, 500, 80.0).toInt())
        assertEquals(1500, mixSample(1000, 500, 100.0).toInt())
        assertEquals(0, mixSample(0, 500, 0.0).toInt())
    }

    @Test fun mixLimitsOverflow() {
        val loud = mixSample(32000, 32000, 100.0).toInt()
        assertTrue(loud <= MIX_PEAK_LIMIT)
        assertEquals(MIX_PEAK_LIMIT, loud)
        assertEquals(-MIX_PEAK_LIMIT, mixSample(-32000, -32000, 100.0).toInt())
    }
}
