package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.ClickEvent
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetsTest {
    private fun asset(file: String, duration: Double = 5.0, audio: Boolean = false) =
        Asset(file = file, width = 1080, height = 1920, duration = duration, hasAudio = audio)

    private fun project(assets: List<Asset> = emptyList(), segments: List<Segment> = emptyList(), clicks: List<ClickEvent> = emptyList()) =
        Project(
            id = "p1", name = "演示", createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
            asset = asset("a.mp4"),
            assets = assets,
            segments = segments,
            clicks = clicks,
        )

    @Test fun legacyProjectFallsBackToSingleAsset() {
        val p = project()
        assertEquals(1, projectAssets(p).size)
        assertEquals("a.mp4", projectAssets(p).first().file)
        assertFalse(assetHasAudio(p))
        assertEquals(5.0, assetDuration(p, 99), 1e-9)
    }

    @Test fun normalizeProjectClampsIndexesAndNamesAssets() {
        val p = project(
            assets = listOf(asset("clip-a.mp4", 3.0), asset("clip-b.mp4", 4.0, audio = true)),
            segments = listOf(Segment("s1", 0.0, 3.0, assetIndex = 9), Segment("s2", 0.0, 4.0, assetIndex = -2)),
            clicks = listOf(ClickEvent("c1", 1.0, 0.5, 0.5, assetIndex = 7)),
        )
        val n = normalizeProject(p)
        assertEquals(listOf(1, 0), n.segments.map { it.assetIndex })
        assertEquals(1, n.clicks.first().assetIndex)
        assertEquals("clip-a", n.assets[0].name)
        assertEquals("clip-a.mp4", n.asset.file)
        assertTrue(assetHasAudio(n))
        assertEquals(4.0, assetDuration(n, 1), 1e-9)
    }

    @Test fun appendAssetAddsSegmentAtEndWithNextIndex() {
        val p = normalizeProject(project(
            assets = listOf(asset("clip-a.mp4", 3.0)),
            segments = listOf(Segment("s1", 0.0, 3.0)),
        ))
        val (next, seg) = appendAssetToProject(p, asset("clip-b.mp4", 6.5, audio = true))
        assertEquals(2, next.assets.size)
        assertEquals(1, seg.assetIndex)
        assertEquals(6.5, seg.end, 1e-9)
        assertEquals(2, next.segments.size)
        assertEquals(seg.id, next.segments.last().id)
        assertEquals("clip-b", next.assets[1].name)
        assertEquals("clip-a.mp4", next.asset.file)
    }

    @Test fun copyProjectNameKeepsWithinLimitAndFallback() {
        assertEquals("未命名工程 副本", copyProjectName(null))
        assertEquals("未命名工程 副本", copyProjectName("   "))
        assertEquals("演示 副本", copyProjectName("演示"))
        val long = copyProjectName("一二三四五六七八九十一二三四五六七八九十一二三四五六")
        assertEquals(22 + 3, long.length)
        assertTrue(long.endsWith(" 副本"))
    }
}
