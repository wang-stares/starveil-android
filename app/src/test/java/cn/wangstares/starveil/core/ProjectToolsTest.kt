package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectToolsTest {
    private fun proj(id: String, name: String, updated: String, created: String, dur: Double) = Project(
        id = id, name = name, createdAt = created, updatedAt = updated,
        asset = Asset("a.mp4", duration = dur),
        segments = listOf(Segment("s$id", 0.0, dur)),
    )

    private val list = listOf(
        proj("1", "Beta 方案", "2026-01-02T00:00:00Z", "2026-01-01T00:00:00Z", 5.0),
        proj("2", "alpha 旅行", "2026-01-03T00:00:00Z", "2026-01-03T00:00:00Z", 12.0),
        proj("3", "Gamma", "2026-01-01T00:00:00Z", "2026-01-05T00:00:00Z", 8.0),
    )

    @Test fun filterByQueryCaseInsensitiveAndTrimmed() {
        assertEquals(listOf("2"), filterAndSortProjects(list, "  ALPHA ", ProjectSort.Recent).map { it.id })
        assertEquals(listOf("1"), filterAndSortProjects(list, "方案", ProjectSort.Recent).map { it.id })
        assertEquals(0, filterAndSortProjects(list, "没有这个", ProjectSort.Recent).size)
        assertEquals(3, filterAndSortProjects(list, "", ProjectSort.Recent).size)
    }

    @Test fun sortsByRecentCreatedLongest() {
        assertEquals(listOf("2", "1", "3"), filterAndSortProjects(list, "", ProjectSort.Recent).map { it.id })
        assertEquals(listOf("3", "2", "1"), filterAndSortProjects(list, "", ProjectSort.Created).map { it.id })
        assertEquals(listOf("2", "3", "1"), filterAndSortProjects(list, "", ProjectSort.Longest).map { it.id })
    }

    @Test fun fromIdFallsBackToRecent() {
        assertEquals(ProjectSort.Longest, ProjectSort.fromId("longest"))
        assertEquals(ProjectSort.Recent, ProjectSort.fromId("unknown"))
        assertEquals(ProjectSort.Recent, ProjectSort.fromId(null))
    }
}
