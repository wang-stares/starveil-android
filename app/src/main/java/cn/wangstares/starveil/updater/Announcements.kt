package cn.wangstares.starveil.updater

/** 与桌面端 src/lib/announcements.ts 对齐的 CHANGELOG 解析，用于更新公告与历史记录。 */
data class ReleaseSection(val heading: String, val items: List<String>)

data class ReleaseNote(val version: String, val title: String, val sections: List<ReleaseSection>)

private val VERSION_RE = Regex("^##\\s+v?(\\d+\\.\\d+\\.\\d+)(?:\\s*[·\\-—]\\s*(.*))?$")
private val SECTION_RE = Regex("^###\\s+(.+)$")
private val ITEM_RE = Regex("^[-*]\\s+(.+)$")

fun parseChangelog(markdown: String): List<ReleaseNote> {
    val releases = ArrayList<ReleaseNote>()
    var current: ReleaseNote? = null
    var sections = ArrayList<ReleaseSection>()
    var sectionHeading: String? = null
    var items = ArrayList<String>()
    fun flushSection() {
        val h = sectionHeading ?: return
        if (items.isNotEmpty()) sections.add(ReleaseSection(h, items.toList()))
        sectionHeading = null
        items = ArrayList()
    }
    for (raw in markdown.split(Regex("\\r?\\n"))) {
        val line = raw.trim()
        val vm = VERSION_RE.matchEntire(line)
        if (vm != null) {
            flushSection()
            current?.let { releases.add(it.copy(sections = sections.toList())) }
            sections = ArrayList()
            current = ReleaseNote(vm.groupValues[1], vm.groupValues[2].trim(), emptyList())
            continue
        }
        if (current == null) continue
        val sm = SECTION_RE.matchEntire(line)
        if (sm != null) {
            flushSection()
            sectionHeading = sm.groupValues[1].trim()
            continue
        }
        val im = ITEM_RE.matchEntire(line)
        if (im != null && sectionHeading != null) {
            items.add(im.groupValues[1].trim())
        }
    }
    flushSection()
    current?.let { releases.add(it.copy(sections = sections.toList())) }
    return releases.filter { it.sections.isNotEmpty() }
}

/** 把「**短标题：** 说明」拆成标题与正文；没有加粗标题时整条作为正文。 */
fun splitReleaseItem(item: String): Pair<String, String> {
    val m = Regex("^\\*\\*(.+?)\\*\\*\\s*(.*)$").matchEntire(item.trim()) ?: return "" to item.trim()
    return m.groupValues[1].trim() to m.groupValues[2].trim()
}

fun findRelease(version: String, releases: List<ReleaseNote>): ReleaseNote? =
    releases.firstOrNull { it.version == version }
