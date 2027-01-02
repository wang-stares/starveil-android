package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Project
import java.text.Collator
import java.util.Locale

/** 与桌面端 src/lib/projectTools.ts 对齐的首页项目搜索 / 排序。 */

enum class ProjectSort(val id: String, val label: String) {
    Recent("recent", "最近编辑"),
    Created("created", "最近创建"),
    Name("name", "名称 A→Z"),
    Longest("longest", "时长最长");

    companion object {
        fun fromId(raw: String?): ProjectSort = entries.firstOrNull { it.id == raw } ?: Recent
    }
}

/** 首页项目列表：按名称即时过滤，再按用户选择的排序规则排序（不改动原数组）。 */
fun filterAndSortProjects(projects: List<Project>, rawQuery: String, sort: ProjectSort): List<Project> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    val list = if (query.isNotEmpty()) projects.filter { it.name.lowercase(Locale.ROOT).contains(query) } else projects.toList()
    val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply { strength = Collator.SECONDARY }
    return when (sort) {
        ProjectSort.Created -> list.sortedByDescending { it.createdAt }
        ProjectSort.Name -> list.sortedWith { a, b -> collator.compare(a.name, b.name) }
        ProjectSort.Longest -> list.sortedByDescending { timelineDuration(it) }
        ProjectSort.Recent -> list.sortedByDescending { it.updatedAt }
    }
}
