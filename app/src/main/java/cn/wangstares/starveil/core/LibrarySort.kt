package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.LibraryItem

/** 素材库排序方式：导入时间 / 文件时间 / 文件大小，各自正序与倒序。 */
enum class LibrarySort(val label: String) {
    ADDED_DESC("导入时间 · 新 → 旧"),
    ADDED_ASC("导入时间 · 旧 → 新"),
    MODIFIED_DESC("文件时间 · 新 → 旧"),
    MODIFIED_ASC("文件时间 · 旧 → 新"),
    SIZE_DESC("文件大小 · 大 → 小"),
    SIZE_ASC("文件大小 · 小 → 大"),
}

fun sortLibraryItems(items: List<LibraryItem>, sort: LibrarySort): List<LibraryItem> {
    val comparator: Comparator<LibraryItem> = when (sort) {
        LibrarySort.ADDED_DESC -> compareByDescending { it.addedAt }
        LibrarySort.ADDED_ASC -> compareBy { it.addedAt }
        LibrarySort.MODIFIED_DESC -> compareByDescending { it.modifiedAt }
        LibrarySort.MODIFIED_ASC -> compareBy { it.modifiedAt }
        LibrarySort.SIZE_DESC -> compareByDescending { it.size }
        LibrarySort.SIZE_ASC -> compareBy { it.size }
    }
    return items.sortedWith(comparator.thenBy { it.name }.thenBy { it.id })
}
