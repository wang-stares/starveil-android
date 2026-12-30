package cn.wangstares.starveil.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.BuildConfig
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.updater.UpdateManager
import cn.wangstares.starveil.updater.UpdatePhase
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.BrandWordmark
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 星幕 Android 首页（v0.8）：
 * 一屏完成「看项目 → 开始录制 / 导入 → 进入最近项目」，页面本身不上下滚动。
 * 全部项目、功能说明、录制须知与更新入口都收进右上角「更多」等二级面板。
 */
@Composable
fun HomeScreen(
    store: ProjectStore,
    projects: List<Project>,
    onRefresh: () -> Unit,
    onOpen: (Project) -> Unit,
    onRecord: () -> Unit,
    updates: UpdateManager,
) {
    val context = LocalContext.current
    val app = context.applicationContext as StarVeilApplication
    val scope = rememberCoroutineScope()
    val updateState by updates.state.collectAsState()
    var toast by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    var showMore by remember { mutableStateOf(false) }
    var showAllProjects by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var libraryKind by remember { mutableStateOf("video") }
    var libraryBusy by remember { mutableStateOf(false) }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2400)
            toast = null
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { store.importFromUri(uri) }
                }
                importing = false
                result.onSuccess {
                    onRefresh()
                    toast = "已导入「${it.name}」"
                }.onFailure {
                    toast = it.message ?: "导入失败，请换一个视频再试"
                }
            }
        }
    }

    val hasUpdate = updateState.info?.available == true || updateState.readyVersion != null

    StarVeilBackground {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp),
            ) {
                /* ---------------- 顶栏 ---------------- */
                Row(
                    Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandWordmark(Modifier.weight(1f))
                    Box {
                        IconCircleButton(
                            onClick = { updates.openDialog() },
                            size = 38.dp,
                            background = if (hasUpdate) StarColors.AccentSoft else StarColors.Panel,
                            borderColor = if (hasUpdate) Color(0x332E6BFF) else StarColors.Line,
                        ) {
                            Glyph(
                                GlyphKind.Download,
                                tint = if (hasUpdate) StarColors.Violet300 else StarColors.TextSecondary,
                                size = 17.dp,
                            )
                        }
                        if (hasUpdate) {
                            Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(StarColors.Violet500))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).clickable { showLibrary = true }.padding(vertical = 4.dp),
                    ) {
                        Pill("素材库", color = StarColors.AccentText, background = StarColors.AccentSoft)
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).clickable { showMore = true }.padding(vertical = 4.dp),
                    ) {
                        Pill("更多", color = StarColors.AccentText, background = StarColors.AccentSoft)
                    }
                }

                /* ---------------- 一屏主卡：录制 / 导入 ---------------- */
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFFFFFFF), Color(0xFFF4F8FF), Color(0xFFE9F0FF)),
                                start = Offset(0f, 0f),
                                end = Offset(900f, 900f),
                            )
                        )
                        .border(1.dp, StarColors.Line, RoundedCornerShape(24.dp)),
                ) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("ANDROID MOTION STUDIO", Modifier.weight(1f))
                            if (hasUpdate) {
                                Box(Modifier.clip(RoundedCornerShape(50)).clickable { updates.openDialog() }) {
                                    Pill(
                                        text = updateState.readyVersion?.let { "v$it 待安装" }
                                            ?: updateState.info?.latestVersion?.let { "可更新 v$it" } ?: "有更新",
                                        color = StarColors.AccentText,
                                        background = StarColors.AccentSoft,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            buildAnnotatedString {
                                append("把屏幕，录成一块")
                                withStyle(SpanStyle(color = StarColors.Violet500)) { append("星幕") }
                                append("。")
                            },
                            fontFamily = MaterialTheme.typography.displaySmall.fontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 25.sp,
                            lineHeight = 31.sp,
                            letterSpacing = (-0.5).sp,
                            color = StarColors.TextPrimary,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点击自动运镜 · 剪映式时间线 · 双语字幕",
                            color = StarColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GradientButton(
                                text = if (importing) "正在导入…" else "开始录制",
                                onClick = onRecord,
                                enabled = !importing,
                                height = 48.dp,
                                modifier = Modifier.weight(1f),
                                leading = { Glyph(GlyphKind.Record, tint = Color.White, size = 15.dp) },
                            )
                            GhostButton(
                                text = "导入视频",
                                onClick = { importer.launch(arrayOf("video/*")) },
                                enabled = !importing,
                                height = 48.dp,
                                modifier = Modifier.weight(1f),
                                leading = { Glyph(GlyphKind.Folder, tint = StarColors.Violet300, size = 16.dp) },
                            )
                        }
                    }
                }

                /* ---------------- 最近项目标题 ---------------- */
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("最近项目", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            if (projects.isEmpty()) "录制或导入的视频会出现在这里"
                            else "左右滑动查看 · 共 ${projects.size} 个项目",
                            color = StarColors.TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (projects.isNotEmpty()) {
                        SmallChip("全部 ${projects.size}") { showAllProjects = true }
                    }
                }

                /* ---------------- 项目区：不上下滚动，横向滑动 ---------------- */
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    if (projects.isEmpty()) {
                        EmptyProjectCard(
                            onRecord = onRecord,
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                        )
                    } else {
                        val areaH = maxHeight.value
                        val compact = areaH < 132f
                        val thumbH = (areaH - 70f).coerceIn(64f, 142f).dp
                        LazyRow(
                            Modifier.fillMaxWidth().fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
                        ) {
                            items(projects, key = { it.id }) { p ->
                                if (compact) {
                                    CompactProjectChip(
                                        project = p,
                                        onClick = { onOpen(p) },
                                        onDelete = { deleting = p },
                                        onRename = { renaming = p },
                                    )
                                } else {
                                    ProjectPosterCard(
                                        project = p,
                                        thumbHeight = thumbH,
                                        onClick = { onOpen(p) },
                                        onDelete = { deleting = p },
                                        onRename = { renaming = p },
                                    )
                                }
                            }
                        }
                    }
                }

                /* ---------------- 底部一行：本机处理 + 版本 ---------------- */
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "全部在本机处理，不上传云端",
                        color = StarColors.TextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).clickable { showMore = true }.padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Text("v${BuildConfig.VERSION_NAME} · 功能与关于", color = StarColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            /* ---------------- 更多（二级面板） ---------------- */
            if (showMore) {
                StarBottomSheet(
                    title = "星幕 · 更多",
                    subtitle = "项目、功能与更新",
                    leading = GlyphKind.Orbit,
                    onDismiss = { showMore = false },
                    heightFraction = 0.84f,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassCard(
                            Modifier.fillMaxWidth().clickable {
                                showMore = false
                                showAllProjects = true
                            },
                            padding = PaddingValues(14.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.AccentSoft),
                                    contentAlignment = Alignment.Center,
                                ) { Glyph(GlyphKind.Folder, tint = StarColors.Violet300, size = 18.dp) }
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text("全部项目", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(
                                        if (projects.isEmpty()) "还没有项目" else "共 ${projects.size} 个项目 · 查看、重命名或删除",
                                        color = StarColors.TextMuted, fontSize = 11.5.sp,
                                    )
                                }
                                Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 17.dp)
                            }
                        }

                        SectionLabel("星幕能做什么")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FeatureCard(Modifier.weight(1f), GlyphKind.Sparkle, "点击 → 推近", "焦点跟随光标，慢进慢出、平滑回落")
                            FeatureCard(Modifier.weight(1f), GlyphKind.Frame, "场景画布", "8 种画幅 · 9 套预设 · 背景图片")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FeatureCard(Modifier.weight(1f), GlyphKind.Caption, "双语字幕", "主副两行，支持 SRT 导入导出")
                            FeatureCard(Modifier.weight(1f), GlyphKind.Scissors, "无损精剪", "分割、修剪、双指缩放，随时撤销")
                        }

                        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp), shape = RoundedCornerShape(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("版本与更新", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(
                                        "当前 v${BuildConfig.VERSION_NAME}" + when {
                                            updateState.readyVersion != null -> " · v${updateState.readyVersion} 已下载，可安装"
                                            updateState.info?.available == true -> " · 发现新版本 v${updateState.info?.latestVersion}"
                                            else -> " · 支持自动 / 手动检查与断点续传"
                                        },
                                        color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                SmallChip(
                                    if (updateState.readyVersion != null) "立即安装"
                                    else if (hasUpdate) "查看更新" else "检查更新"
                                ) {
                                    showMore = false
                                    if (updateState.phase == UpdatePhase.READY) {
                                        updates.install(context)
                                    } else {
                                        updates.openDialog()
                                    }
                                }
                            }
                        }

                        Text(
                            "全部画面与声音都在本机处理，不上传云端。\n灵感来自开源项目 DogSC（MIT）· 这是独立的 Android 实现，不是官方版本。",
                            color = StarColors.TextMuted,
                            fontSize = 11.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            /* ---------------- 素材库（二级面板，可滚动） ---------------- */
            if (showLibrary) {
                StarBottomSheet(
                    title = "素材库",
                    subtitle = "音乐和视频一次导入，所有工程都能复用",
                    leading = GlyphKind.Folder,
                    onDismiss = { showLibrary = false },
                    heightFraction = 0.86f,
                ) {
                    LibraryContent(
                        kind = libraryKind,
                        onKindChange = { libraryKind = it },
                        canUseMusic = false,
                        toast = { toast = it },
                        onOpenProject = { item ->
                            if (!libraryBusy) {
                                libraryBusy = true
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { store.createFromLibrary(item, app.library.fileOf(item)) }
                                    }
                                    libraryBusy = false
                                    result.onSuccess { created ->
                                        showLibrary = false
                                        onRefresh()
                                        onOpen(created)
                                    }.onFailure { toast = it.message ?: "新建工程失败" }
                                }
                            }
                        },
                    )
                    if (libraryBusy) {
                        Text("正在用素材库视频新建工程…", color = StarColors.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }

            /* ---------------- 全部项目（二级面板，可滚动） ---------------- */
            if (showAllProjects) {
                StarBottomSheet(
                    title = "全部项目",
                    subtitle = "共 ${projects.size} 个 · 点卡片进入剪辑",
                    leading = GlyphKind.Folder,
                    onDismiss = { showAllProjects = false },
                    heightFraction = 0.86f,
                ) {
                    if (projects.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("还没有作品", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("回到首页点「开始录制」或「导入视频」", color = StarColors.TextMuted, fontSize = 12.sp)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            projects.forEach { p ->
                                ProjectRowCard(
                                    project = p,
                                    onClick = {
                                        showAllProjects = false
                                        onOpen(p)
                                    },
                                    onDelete = { deleting = p },
                                    onRename = { renaming = p },
                                )
                            }
                        }
                    }
                }
            }

            if (toast != null) {
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 26.dp, start = 24.dp, end = 24.dp)) {
                    ToastPill(toast!!)
                }
            }
        }

        if (updateState.dialogOpen) {
            UpdateDialog(
                state = updateState,
                onDismiss = { updates.closeDialog() },
                onCheck = { updates.check(manual = true) },
                onDownload = { updates.startDownload() },
                onCancel = { updates.cancelDownload() },
                onInstall = { updates.install(context) },
                onAutoCheck = { updates.setAutoCheck(it) },
                onAutoDownload = { updates.setAutoDownload(it) },
            )
        }
    }

    renaming?.let { p ->
        TextInputDialog(
            title = "重命名工程",
            subtitle = "只改名字，不影响剪辑内容",
            initial = p.name,
            placeholder = "工程名称",
            confirmLabel = "保存",
            maxLength = 24,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                scope.launch {
                    val updated = withContext(Dispatchers.IO) { store.rename(p.id, name) }
                    if (updated != null) {
                        onRefresh()
                        toast = "已改名为「${updated.name}」"
                    } else {
                        toast = "名称不能为空，未修改"
                    }
                }
            },
        )
    }

    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = StarColors.Elevated,
            title = { Text("删除这个工程？", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text("「${p.name}」及其原始素材会从本机移除，无法恢复。", color = StarColors.TextSecondary, fontSize = 13.5.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        withContext(Dispatchers.IO) { store.delete(p.id) }
                        onRefresh()
                        toast = "已删除「${p.name}」"
                    }
                }) { Text("删除", color = StarColors.Rose, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("保留", color = StarColors.TextSecondary) }
            },
        )
    }
}

/* ============================== 项目卡片 ============================== */

@Composable
private fun EmptyProjectCard(onRecord: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.LineStrong, RoundedCornerShape(22.dp))
            .clickable(onClick = onRecord)
            .padding(vertical = 22.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(StarColors.AccentSoft),
            contentAlignment = Alignment.Center,
        ) { Glyph(GlyphKind.Plus, tint = StarColors.Violet300, size = 22.dp) }
        Spacer(Modifier.height(10.dp))
        Text("还没有作品", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text("点这里开始第一块星幕，或从右上角导入视频", color = StarColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** 首页横向海报卡：宽 232dp，缩略图高度按可用高度自适应，保证一屏内不出现纵向裁切。 */
@Composable
private fun ProjectPosterCard(
    project: Project,
    thumbHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val count = project.clicks.count { it.enabled }
    val ctx = LocalContext.current
    val coverPath = remember(project.id) { ctx.filesDir.resolve("projects/${project.id}/${project.asset.file}").absolutePath }
    val cover = rememberVideoCover(coverPath, 0.0)
    Column(
        Modifier
            .width(232.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(thumbHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(project.scene.bgFrom.toColorInt()), Color(project.scene.bgTo.toColorInt())),
                        start = Offset(0f, 0f), end = Offset(360f, 240f),
                    )
                )
                .border(1.dp, StarColors.Line, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                Image(bitmap = cover, contentDescription = "工程封面", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                BrandMark(Modifier.size(36.dp))
            }
            Text(
                project.scene.ratio,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Text(
                formatDuration(project.asset.duration),
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                project.name, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            CardMiniAction(GlyphKind.Pencil, onRename)
            CardMiniAction(GlyphKind.Trash, onDelete)
        }
        Spacer(Modifier.height(1.dp))
        Text(
            "${project.asset.width}×${project.asset.height} · ${project.asset.fps.toInt()} fps · " +
                if (count > 0) "$count 次点击运镜" else "手动运镜",
            color = StarColors.TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 极矮可用高度（如手机横屏）下的单行紧凑卡，不显示缩略图。 */
@Composable
private fun CompactProjectChip(
    project: Project,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val count = project.clicks.count { it.enabled }
    Row(
        Modifier
            .width(236.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                .background(Brush.linearGradient(listOf(Color(project.scene.bgFrom.toColorInt()), Color(project.scene.bgTo.toColorInt())))),
        )
        Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
            Text(project.name, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatDuration(project.asset.duration)} · ${if (count > 0) "$count 次点击" else "手动运镜"}",
                color = StarColors.TextMuted, fontSize = 10.5.sp, maxLines = 1,
            )
        }
        CardMiniAction(GlyphKind.Pencil, onRename)
        CardMiniAction(GlyphKind.Trash, onDelete)
    }
}

@Composable
private fun CardMiniAction(glyph: GlyphKind, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(5.dp),
    ) { Glyph(glyph, tint = StarColors.TextMuted, size = 13.dp) }
}

/** 全部项目面板里的完整横向列表卡。 */
@Composable
private fun ProjectRowCard(project: Project, onClick: () -> Unit, onDelete: () -> Unit, onRename: () -> Unit = {}) {
    val count = project.clicks.count { it.enabled }
    val ctx = LocalContext.current
    val coverPath = remember(project.id) { ctx.filesDir.resolve("projects/${project.id}/${project.asset.file}").absolutePath }
    val cover = rememberVideoCover(coverPath, 0.0)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(112.dp)
                .height(70.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(project.scene.bgFrom.toColorInt()), Color(project.scene.bgTo.toColorInt())),
                        start = Offset(0f, 0f), end = Offset(320f, 220f),
                    )
                )
                .border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                Image(bitmap = cover, contentDescription = "工程封面", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                BrandMark(Modifier.size(32.dp))
            }
            Text(
                project.scene.ratio,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Text(
                formatDuration(project.asset.duration),
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    project.name, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRename).padding(5.dp)) {
                    Glyph(GlyphKind.Pencil, tint = StarColors.TextMuted, size = 13.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("${project.asset.width}×${project.asset.height} · ${project.asset.fps.toInt()} fps", color = StarColors.TextSecondary, fontSize = 11.5.sp)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (project.asset.hasAudio) {
                    MiniTag("原声")
                    Spacer(Modifier.width(6.dp))
                }
                MiniTag(if (count > 0) "$count 次点击运镜" else "手动运镜")
            }
        }
        IconCircleButton(onClick = onDelete, size = 34.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
            Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 16.dp)
        }
        Spacer(Modifier.width(4.dp))
        Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 18.dp)
    }
}

@Composable
private fun MiniTag(text: String) {
    Text(
        text,
        color = StarColors.AccentText,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(StarColors.AccentSoft).padding(horizontal = 6.dp, vertical = 2.5.dp),
    )
}

@Composable
private fun FeatureCard(modifier: Modifier, glyph: GlyphKind, title: String, desc: String) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(StarColors.AccentSoft),
            contentAlignment = Alignment.Center,
        ) { Glyph(glyph, tint = StarColors.Violet300, size = 18.dp) }
        Spacer(Modifier.height(10.dp))
        Text(title, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
        Spacer(Modifier.height(4.dp))
        Text(desc, color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp)
    }
}

fun formatDuration(sec: Double): String {
    val total = sec.coerceAtLeast(0.0)
    val m = (total / 60).toInt()
    val s = (total % 60).toInt()
    return String.format(Locale.US, "%02d:%02d", m, s)
}

fun String.toColorInt(): Int {
    val s = trim().removePrefix("#")
    val full = if (s.length == 3) s.map { "$it$it" }.joinToString("") else s
    val n = full.take(6).toLongOrNull(16) ?: 0x22397DL
    return (0xFF000000L or n).toInt()
}