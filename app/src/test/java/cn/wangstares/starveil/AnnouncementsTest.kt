package cn.wangstares.starveil

import cn.wangstares.starveil.updater.findRelease
import cn.wangstares.starveil.updater.parseChangelog
import cn.wangstares.starveil.updater.splitReleaseItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnnouncementsTest {
    private val sample = """
        # 更新记录

        ## v0.16.0 · 多素材同工程

        ### 新功能
        - **同一工程多段素材：** 按顺序拼进同一个工程。
        - 普通条目没有加粗标题

        ### 改进
        - **预览更流畅：** 预取下一帧。

        ## v0.15.0 · 独立标题

        ### 新功能
        - **标题工具：** 四种预设。
    """.trimIndent()

    @Test fun parsesVersionsSectionsAndItems() {
        val list = parseChangelog(sample)
        assertEquals(listOf("0.16.0", "0.15.0"), list.map { it.version })
        assertEquals("多素材同工程", list[0].title)
        assertEquals(listOf("新功能", "改进"), list[0].sections.map { it.heading })
        assertEquals(2, list[0].sections[0].items.size)
        assertEquals("普通条目没有加粗标题", list[0].sections[0].items[1])
        assertEquals("标题工具：", splitReleaseItem(list[1].sections[0].items[0]).first)
    }

    @Test fun splitsBoldLeadAndBody() {
        val (lead, body) = splitReleaseItem("**同一工程多段素材：** 按顺序拼进同一个工程。")
        assertEquals("同一工程多段素材：", lead)
        assertEquals("按顺序拼进同一个工程。", body)
        val (noLead, rawBody) = splitReleaseItem("只有正文")
        assertEquals("", noLead)
        assertEquals("只有正文", rawBody)
    }

    @Test fun findsReleaseByVersion() {
        val list = parseChangelog(sample)
        assertNotNull(findRelease("0.15.0", list))
        assertEquals("独立标题", findRelease("0.15.0", list)?.title)
        assertEquals(null, findRelease("9.9.9", list))
    }

    @Test fun bundledChangelogContainsCurrentReleaseWithSections() {
        val candidates = listOf(File("src/main/assets/CHANGELOG.md"), File("app/src/main/assets/CHANGELOG.md"))
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("应在模块目录下找到内置 CHANGELOG.md", file)
        val releases = parseChangelog(file!!.readText())
        assertEquals("0.17.0", releases.first().version)
        assertTrue(releases.first().sections.isNotEmpty())
        releases.first().sections.flatMap { it.items }.forEach { item ->
            assertTrue("条目应以加粗短标题开头: $item", splitReleaseItem(item).first.isNotEmpty())
        }
        assertTrue(releases.any { it.version == "0.15.0" })
    }
}
