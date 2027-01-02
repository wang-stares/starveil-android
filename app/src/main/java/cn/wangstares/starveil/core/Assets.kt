package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Segment
import kotlin.math.max

/** 与桌面端 src/lib/assets.ts 对齐的多素材辅助：旧工程没有 assets 时退回单素材 asset。 */
fun projectAssets(project: Project): List<Asset> =
    if (project.assets.isNotEmpty()) project.assets else listOf(project.asset)

fun clampAssetIndex(raw: Int, assets: List<Asset>): Int =
    raw.coerceIn(0, max(0, assets.size - 1))

fun segmentAssetIndex(seg: Segment?, assets: List<Asset>): Int =
    clampAssetIndex(seg?.assetIndex ?: 0, assets)

fun clickAssetIndex(raw: Int, assets: List<Asset>): Int =
    clampAssetIndex(raw, assets)

fun segmentAsset(project: Project, seg: Segment?): Asset {
    val assets = projectAssets(project)
    return assets.getOrElse(segmentAssetIndex(seg, assets)) { project.asset }
}

/** 指定素材在工程里的时长；越界时回退第一段。 */
fun assetDuration(project: Project, assetIndex: Int): Double {
    val assets = projectAssets(project)
    return assets.getOrElse(clampAssetIndex(assetIndex, assets)) { project.asset }.duration
}

fun assetAt(project: Project, assetIndex: Int): Asset {
    val assets = projectAssets(project)
    return assets.getOrElse(clampAssetIndex(assetIndex, assets)) { project.asset }
}

/** 工程里任意一段素材是否带音轨。 */
fun assetHasAudio(project: Project): Boolean = projectAssets(project).any { it.hasAudio }

/** 把旧工程与缺省字段归一化：保证 assets 非空、asset 指向第一段、各个 assetIndex 不越界。 */
fun normalizeProject(project: Project): Project {
    val rawAssets = if (project.assets.isNotEmpty()) project.assets else listOf(project.asset)
    val assets = rawAssets.map { asset ->
        if (asset.name.isBlank()) asset.copy(name = asset.file.substringBeforeLast('.').ifBlank { asset.file }) else asset
    }
    val first = assets.first()
    val segments = project.segments.map { it.copy(assetIndex = clampAssetIndex(it.assetIndex, assets)) }
    val clicks = project.clicks.map { it.copy(assetIndex = clampAssetIndex(it.assetIndex, assets)) }
    if (assets == project.assets && first == project.asset && segments == project.segments && clicks == project.clicks) return project
    return project.copy(asset = first, assets = assets, segments = segments, clicks = clicks)
}

/** 追加一条素材并生成对应的完整片段，接到时间线末尾。 */
fun appendAssetToProject(project: Project, asset: Asset): Pair<Project, Segment> {
    val assets = projectAssets(project) + asset
    val assetIndex = assets.size - 1
    val segment = Segment(
        id = Ids.new("seg"),
        start = 0.0,
        end = max(0.05, asset.duration),
        assetIndex = assetIndex,
    )
    val named = if (asset.name.isBlank()) asset.copy(name = asset.file.substringBeforeLast('.').ifBlank { asset.file }) else asset
    val nextAssets = projectAssets(project) + named
    return project.copy(
        assets = nextAssets,
        asset = nextAssets.first(),
        segments = project.segments + segment,
    ) to segment
}

/** 复制工程时的默认名称：去首尾空白并保留前 22 个字，避免超过工程名称 24 字上限。 */
fun copyProjectName(name: String?): String {
    val base = (name ?: "").trim().take(22)
    return if (base.isNotEmpty()) "$base 副本" else "未命名工程 副本"
}
