package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Caption
import cn.wangstares.starveil.model.Marker
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapTest {
    private val asset = Asset("a.mp4", duration = 10.0)
    private val p = Project(
        id = "p", name = "p", createdAt = "", updatedAt = "", asset = asset,
        segments = listOf(Segment("s1", 0.0, 5.0), Segment("s2", 0.0, 5.0)),
        captions = listOf(Caption("cap1", 2.0, 3.5, "你好")),
        markers = listOf(Marker("m1", 4.2)),
    )

    @Test fun snapTimePicksNearestWithinTolerance() {
        assertEquals(2.1, snapTime(2.0, listOf(1.0, 2.1), 0.2), 1e-9)
        assertEquals(5.0, snapTime(4.95, listOf(5.0), 0.1), 1e-9)
        assertEquals(3.0, snapTime(3.0, listOf(5.0), 0.1), 1e-9)
        assertEquals(3.0, snapTime(3.0, listOf(Double.NaN), 1.0), 1e-9)
    }

    @Test fun snapCandidatesCollectsEdgesAndExcludesSelf() {
        val all = snapCandidates(p, 1.0)
        assertTrue(all.contains(0.0))
        assertTrue(all.contains(10.0))
        assertTrue(all.contains(1.0))
        assertTrue(all.contains(5.0))
        assertTrue(all.contains(2.0))
        assertTrue(all.contains(3.5))
        assertTrue(all.contains(4.2))
        val excluded = snapCandidates(p, 1.0, SnapExclude("caption", "cap1"))
        assertFalse(excluded.contains(2.0))
        assertFalse(excluded.contains(3.5))
        val noSeg = snapCandidates(p, 1.0, SnapExclude("segment", "s2"))
        // s1 的 0-5 仍保留；s2 的 5-10 被排除后 10 仍来自时间线末尾
        assertTrue(noSeg.contains(5.0))
        assertTrue(noSeg.contains(10.0))
        val noMarker = snapCandidates(p, 1.0, SnapExclude("marker", "m1"))
        assertFalse(noMarker.contains(4.2))
    }

    @Test fun snapMoveStartSnapsEitherEdge() {
        // 起点 1.98 距 2.0 只差 0.02；终点 3.48 距 3.5 差 0.02 -> 两种都可，应落在 2.0 或 2.0
        assertEquals(2.0, snapMoveStart(1.98, 1.5, listOf(2.0), 0.1), 1e-9)
        // 终点 5.02 离 5.0 在容差内，整段往左贴 5.0
        assertEquals(2.0, snapMoveStart(2.02, 3.0, listOf(5.0), 0.06), 1e-9)
        // 都不在容差内保持原位
        assertEquals(1.0, snapMoveStart(1.0, 1.0, listOf(5.0), 0.1), 1e-9)
    }
}
