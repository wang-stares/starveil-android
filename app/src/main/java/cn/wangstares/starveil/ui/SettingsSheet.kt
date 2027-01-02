package cn.wangstares.starveil.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.BuildConfig
import cn.wangstares.starveil.model.LibraryItem
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.components.ThinDivider
import cn.wangstares.starveil.ui.theme.StarColors
import cn.wangstares.starveil.updater.UPDATE_REPO_URL
import cn.wangstares.starveil.updater.UpdateManager
import cn.wangstares.starveil.updater.UpdatePhase
import cn.wangstares.starveil.updater.formatSpeed
import cn.wangstares.starveil.updater.progressPercent

private enum class SettingsTab(val label: String) {
    General("通用"),
    Library("素材库"),
    About("关于与更新"),
}

private val GUIDE_STEPS = listOf(
    Triple("01", "录制或导入", "在「录制屏幕或窗口」里选帧率、麦克风与点击自动运镜；已有视频可在首页多选导入，按顺序拼成同一个工程，剪辑台里还能继续追加素材。"),
    Triple("02", "让镜头自己动", "点击会生成推近与回落，连续的点击合并为一次运镜，焦点平滑移动；可在「运镜」面板调整倍率、停留与缓动。"),
    Triple("03", "精剪片段", "在时间线上拖动播放头与两端白色手柄修剪，或分割、删除片段；剪辑面板里还能调变速、裁剪、旋转、动画与转场。"),
    Triple("04", "字幕、场景与音乐", "在「字幕」面板添加并校对台词，在「画布」面板调比例、背景与圆角；需要配乐时在「音乐」面板直接选曲或从素材库添加。"),
    Triple("05", "导出成片", "点右上角「导出」，选择 MP4 / M4A、分辨率、帧率与画质，成片保存到相册 Movies/StarVeil。"),
)

@Composable
fun SettingsSheet(
    updates: UpdateManager,
    initialTab: String = "general",
    libraryKind: String,
    onLibraryKindChange: (String) -> Unit,
    libraryBusy: Boolean,
    onUseLibraryVideo: (LibraryItem) -> Unit,
    toast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val state by updates.state.collectAsState()
    var tab by remember {
        mutableStateOf(
            when (initialTab) {
                "library" -> SettingsTab.Library
                "about" -> SettingsTab.About
                else -> SettingsTab.General
            }
        )
    }
    val hasUpdate = state.info?.available == true || state.readyVersion != null

    StarBottomSheet(
        title = "设置",
        subtitle = "录制与导出、素材库、使用指南与版本更新 · 改动即时保存在本机",
        leading = GlyphKind.Settings,
        onDismiss = onDismiss,
        heightFraction = 0.9f,
        header = {
            SettingsTabBar(current = tab, showUpdateDot = hasUpdate, onSelect = { tab = it })
        },
        footer = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "数据仅保存在本机 · 无联网遥测",
                    color = StarColors.TextMuted,
                    fontSize = 10.5.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "StarVeil Android v${BuildConfig.VERSION_NAME}",
                    color = StarColors.TextMuted,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
    ) {
        when (tab) {
            SettingsTab.General -> GeneralSettings(
                updates = updates,
                onOpenLibrary = { tab = SettingsTab.Library },
            )

            SettingsTab.Library -> {
                Text(
                    "音乐和视频一次导入，之后每个工程都能直接复用；移除条目不会删除原文件。",
                    color = StarColors.TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                LibraryContent(
                    kind = libraryKind,
                    onKindChange = onLibraryKindChange,
                    canUseMusic = false,
                    toast = toast,
                    onOpenProject = onUseLibraryVideo,
                )
                if (libraryBusy) {
                    Text(
                        "正在用素材库视频新建工程…",
                        color = StarColors.TextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            SettingsTab.About -> AboutSettings(
                updates = updates,
                context = context,
                onCloseForUpdate = onDismiss,
            )
        }
    }
}

@Composable
private fun SettingsTabBar(current: SettingsTab, showUpdateDot: Boolean, onSelect: (SettingsTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFE9ECF2))
            .padding(3.dp),
    ) {
        SettingsTab.entries.forEach { item ->
            val active = item == current
            Row(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .then(
                        if (active) {
                            Modifier
                                .shadow(2.dp, RoundedCornerShape(11.dp), clip = false)
                                .clip(RoundedCornerShape(11.dp))
                                .background(StarColors.Panel)
                        } else {
                            Modifier.clip(RoundedCornerShape(11.dp))
                        }
                    )
                    .clickable { onSelect(item) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.label,
                    color = if (active) StarColors.TextPrimary else StarColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item == SettingsTab.About && showUpdateDot) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(6.dp).clip(CircleShape).background(StarColors.Violet500))
                }
            }
        }
    }
}

@Composable
private fun GeneralSettings(updates: UpdateManager, onOpenLibrary: () -> Unit) {
    val state by updates.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            GroupTitle("录制与导出")
            SettingsCard {
                SettingsRow(
                    title = "录制设置",
                    subtitle = "帧率、麦克风、点击自动运镜与工程名称都在开始录制前设置，支持 15–240 fps 无级调节。",
                    trailing = { SettingsTag("最高 240 fps") },
                )
                ThinDivider(Modifier.padding(horizontal = 14.dp))
                SettingsRow(
                    title = "工程与素材保存位置",
                    subtitle = "每个工程单独存放在应用私有目录的 projects 下，包含原片与 project.json；素材库独立保存在同一数据目录中。",
                )
                ThinDivider(Modifier.padding(horizontal = 14.dp))
                SettingsRow(
                    title = "素材库",
                    subtitle = "音乐和视频一次导入，所有工程都能复用",
                    trailing = { Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 17.dp) },
                    onClick = onOpenLibrary,
                )
            }
        }

        Column {
            GroupTitle("更新")
            SettingsCard {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    SwitchRow(
                        title = "启动时自动检查更新",
                        subtitle = if (state.autoCheck) "启动星幕时自动识别新版本，不打断当前工作。" else "启动时自动检查已关闭，可随时到「关于与更新」手动检查。",
                        checked = state.autoCheck,
                        onChange = { updates.setAutoCheck(it) },
                    )
                    ThinDivider()
                    SwitchRow(
                        title = "发现新版本后自动下载",
                        subtitle = "后台 8 路并行分块下载安装包，支持断点续传、自动换线与 CDN 镜像兜底。",
                        checked = state.autoDownload,
                        onChange = { updates.setAutoDownload(it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSettings(updates: UpdateManager, context: Context, onCloseForUpdate: () -> Unit) {
    val state by updates.state.collectAsState()
    val info = state.info
    val available = info?.available == true
    val latest = info?.latestVersion ?: state.readyVersion ?: ""
    val phase = state.phase
    val percent = progressPercent(state.downloaded, state.total.takeIf { it > 0 } ?: (info?.asset?.size ?: 0L))
    var historyOpen by remember { mutableStateOf(false) }
    val releases = remember(context) { loadReleaseNotes(context) }

    // 进入「关于与更新」页时绕过 30 分钟节流重新检查一次；正在下载或已有可用版本时不打扰。
    LaunchedEffect(Unit) { updates.checkOnAboutEnter() }

    var updateTitle = "当前版本 v${BuildConfig.VERSION_NAME}"
    var updateSub = if (state.autoCheck) "星幕会在启动时按设置自动检查更新，也可以随时手动检查。" else "启动时自动检查已关闭，可以随时手动检查更新。"
    var updateAction = "检查更新"
    var actionEnabled = true
    when {
        phase == UpdatePhase.CHECKING -> {
            updateTitle = "正在检查更新…"
            updateSub = "正在从 GitHub Releases 获取最新版本。"
            updateAction = "检查中…"
            actionEnabled = false
        }
        state.readyVersion != null -> {
            updateTitle = "新版本 v${latest} 已就绪"
            updateSub = "安装包已下载并校验完成，点击即可安装。"
            updateAction = "立即安装"
        }
        phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.VERIFYING -> {
            updateTitle = "正在更新到 v$latest"
            updateSub = if (phase == UpdatePhase.VERIFYING) {
                "正在校验安装包…"
            } else {
                "正在下载 · ${formatSpeed(state.speedBps)} · $percent%"
            }
            updateAction = "查看进度"
        }
        phase == UpdatePhase.ERROR -> {
            updateTitle = if (available) "新版本 v$latest 下载未完成" else "检查更新失败"
            updateSub = "点击查看详情并重试，或稍后再检查。"
            updateAction = "查看详情"
        }
        available -> {
            updateTitle = "发现新版本 v$latest"
            updateSub = state.error?.takeIf { it.isNotBlank() } ?: "点击查看更新内容和安装包。"
            updateAction = "查看更新"
        }
        phase == UpdatePhase.UP_TO_DATE -> {
            updateSub = if (state.autoCheck) "当前已是最新版本，星幕会在启动时按设置自动检查更新。" else "当前已是最新版本，启动时自动检查已关闭，可随时手动检查。"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SettingsCard {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(StarColors.AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) { BrandMark(Modifier.size(38.dp)) }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("StarVeil 星幕", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "Android v${BuildConfig.VERSION_NAME} · 开发阶段 0.x · MIT-0",
                            color = StarColors.TextMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Text(
                    "星幕是一款 Android 端的自动运镜录屏与剪辑工作室：录下屏幕操作，点击自动生成推近与运镜，在时间线上精剪、加字幕与场景，再导出成片。",
                    color = StarColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        Column {
            GroupTitle("版本更新")
            SettingsCard {
                SettingsRow(
                    title = updateTitle,
                    subtitle = updateSub,
                    trailing = {
                        SettingsActionButton(text = updateAction, enabled = actionEnabled) {
                            when {
                                phase == UpdatePhase.READY -> updates.install(context)
                                phase == UpdatePhase.CHECKING -> Unit
                                else -> {
                                    onCloseForUpdate()
                                    updates.openDialog()
                                }
                            }
                        }
                    },
                )
            }
        }

        Column {
            GroupTitle("更新公告")
            SettingsCard {
                SettingsRow(
                    title = "查看更新公告",
                    subtitle = "查看本版及历史版本的改动内容",
                    trailing = { Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 17.dp) },
                    onClick = { historyOpen = true },
                )
            }
        }

        Column {
            GroupTitle("使用指南")
            SettingsCard {
                GUIDE_STEPS.forEachIndexed { index, (num, title, desc) ->
                    if (index > 0) ThinDivider(Modifier.padding(horizontal = 14.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(StarColors.AccentSoft)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            Text(num, color = StarColors.Violet500, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(title, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(desc, color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }

        Column {
            GroupTitle("链接与致谢")
            SettingsCard {
                SettingsLinkRow("星幕 GitHub 仓库") { openUrl(context, UPDATE_REPO_URL) }
                ThinDivider(Modifier.padding(horizontal = 14.dp))
                SettingsLinkRow("作者 wang-stares") { openUrl(context, "https://github.com/wang-stares") }
            }
        }

        Text(
            "全部画面与声音都在本机处理，不上传云端。",
            color = StarColors.TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
    if (historyOpen) {
        ReleaseHistoryDialog(
            releases = releases,
            currentVersion = BuildConfig.VERSION_NAME,
            onDismiss = { historyOpen = false },
        )
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        color = StarColors.TextPrimary,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(18.dp)),
        content = content,
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = StarColors.TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
private fun SettingsTag(text: String) {
    Text(
        text,
        color = StarColors.AccentText,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(StarColors.AccentSoft).padding(horizontal = 8.dp, vertical = 4.dp),
        maxLines = 1,
    )
}

@Composable
private fun SettingsActionButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) StarColors.Violet500 else Color(0xFFB9CDFF))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SettingsLinkRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = StarColors.AccentText, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 16.dp)
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
