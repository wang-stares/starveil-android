package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortTest {
    private fun item(id: String, added: Long, modified: Long, size: Long) = LibraryItem(
        id = id, kind = "video", name = "素材 $id", file = "lib_$id.mp4", sourcePath = "/v/$id.mp4",
        size = size, addedAt = added, modifiedAt = modified,
    )

    private val items = listOf(
        item("a", 300, 100, 50),
        item("b", 100, 400, 20),
        item("c", 200, 200, 90),
    )

    @Test fun addedTimeBothDirections() {
        assertEquals(listOf("a", "c", "b"), sortLibraryItems(items, LibrarySort.ADDED_DESC).map { it.id })
        assertEquals(listOf("b", "c", "a"), sortLibraryItems(items, LibrarySort.ADDED_ASC).map { it.id })
    }

    @Test fun fileTimeBothDirections() {
        assertEquals(listOf("b", "c", "a"), sortLibraryItems(items, LibrarySort.MODIFIED_DESC).map { it.id })
        assertEquals(listOf("a", "c", "b"), sortLibraryItems(items, LibrarySort.MODIFIED_ASC).map { it.id })
    }

    @Test fun fileSizeBothDirections() {
        assertEquals(listOf("c", "a", "b"), sortLibraryItems(items, LibrarySort.SIZE_DESC).map { it.id })
        assertEquals(listOf("b", "a", "c"), sortLibraryItems(items, LibrarySort.SIZE_ASC).map { it.id })
    }

    @Test fun sixSortOptionsAndStableInput() {
        assertEquals(6, LibrarySort.entries.size)
        val before = items.map { it.id }
        sortLibraryItems(items, LibrarySort.SIZE_DESC)
        assertEquals(before, items.map { it.id })
    }
}
