package cn.wangstares.starveil.ui

import android.net.Uri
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.BuildConfig
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.ProjectSort
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.core.appendAssetToProject
import cn.wangstares.starveil.core.assetHasAudio
import cn.wangstares.starveil.core.filterAndSortProjects
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.updater.UpdateManager
import cn.wangstares.starveil.updater.UpdatePhase
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.BrandWordmark
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.ThinDivider
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 星幕 Android 首页（v0.13）：
 * 与桌面端 v0.12.4 同一套家族式设计——「我的项目」标题 + 录制 / 导入双入口卡 +
 * 全部项目横向卡片；设置、素材库、使用指南与版本更新统一收进「设置」底部面板。
 * 一级页面保持一屏不纵向滚动，只有二级面板内部可滚动。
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
    var importProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var settingsTab by remember { mutableStateOf("general") }
    var showAllProjects by remember { mutableStateOf(false) }
    var libraryKind by remember { mutableStateOf("video") }
    var libraryBusy by remember { mutableStateOf(false) }
    var pendingImportUris by remember { mutableStateOf<List<Uri>?>(null) }
    var duplicatingId by remember { mutableStateOf<String?>(null) }
    val homePrefs = remember { context.getSharedPreferences("starveil.home", 0) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ProjectSort.fromId(homePrefs.getString("sort", null))) }
    val visibleProjects = remember(projects, query, sort) { filterAndSortProjects(projects, query, sort) }

    fun duplicateProject(p: Project) {
        if (duplicatingId != null) return
        duplicatingId = p.id
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { store.duplicateProject(p.id) } }
            duplicatingId = null
            result.onSuccess { copy ->
                onRefresh()
                toast = "已复制为「${copy.name}」"
            }.onFailure { toast = "复制失败：${it.message ?: "请稍后再试"}" }
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2400)
            toast = null
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pendingImportUris = uris
    }

    fun launchImport() {
        if (!importing) importer.launch(arrayOf("video/*"))
    }

    fun startImport(chosen: List<Uri>) {
        if (chosen.isEmpty() || importing) return
        pendingImportUris = null
        importing = true
        importProgress = 0 to chosen.size
        scope.launch {
            var project: Project? = null
            var okAssets = 0
            var failed = 0
            var firstError: String? = null
            chosen.forEachIndexed { index, uri ->
                importProgress = index to chosen.size
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val cur = project
                        if (cur == null) {
                            val created = store.importFromUri(uri)
                            project = created
                            okAssets += 1
                        } else {
                            val asset = store.appendAssetFromUri(cur.id, uri)
                            val next = appendAssetToProject(cur, asset).first
                            val saved = store.save(next)
                            project = saved
                            okAssets += 1
                        }
                    }
                }
                result.onFailure {
                    failed++
                    if (firstError == null) firstError = it.message ?: "导入失败，请换一个视频再试"
                }
            }
            importing = false
            importProgress = null
            onRefresh()
            val imported = project
            when {
                imported != null && failed == 0 -> {
                    toast = if (okAssets > 1) "已导入 $okAssets 段素材到同一个工程" else "已导入「${imported.name}」"
                    onOpen(imported)
                }
                imported != null -> toast = "已导入 $okAssets 段素材，$failed 个文件失败：${firstError ?: "无法读取"}"
                firstError != null -> toast = firstError
            }
        }
    }

    val hasUpdate = updateState.info?.available == true || updateState.readyVersion != null

    StarVeilBackground {
        Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val shortScreen = maxHeight < 560.dp
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp),
                ) {
                    /* ---------------- 顶栏：品牌 + 设置 ---------------- */
                    Row(
                        Modifier.fillMaxWidth().height(if (shortScreen) 40.dp else 46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrandWordmark(Modifier.weight(1f), compact = shortScreen)
                        Box {
                            IconCircleButton(
                                onClick = {
                                    settingsTab = "general"
                                    showSettings = true
                                },
                                size = 40.dp,
                                background = if (hasUpdate) StarColors.AccentSoft else StarColors.Panel,
                                borderColor = if (hasUpdate) Color(0x332E6BFF) else StarColors.Line,
                            ) {
                                Glyph(
                                    GlyphKind.Settings,
                                    tint = if (hasUpdate) StarColors.Violet500 else StarColors.TextSecondary,
                                    size = 18.dp,
                                )
                            }
                            if (hasUpdate) {
                                Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(StarColors.Violet500))
                            }
                        }
                    }

                    /* ---------------- 标题区 ---------------- */
                    if (!shortScreen) {
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("STARVEIL · 创作台")
                        Spacer(Modifier.height(3.dp))
                    } else {
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        "我的项目",
                        fontFamily = MaterialTheme.typography.displaySmall.fontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (shortScreen) 23.sp else 30.sp,
                        lineHeight = if (shortScreen) 28.sp else 36.sp,
                        letterSpacing = (-0.5).sp,
                        color = StarColors.TextPrimary,
                    )
                    if (!shortScreen) {
                        Text(
                            "继续上次的剪辑，或从一段新的屏幕录制开始。",
                            color = StarColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }

                    /* ---------------- 双入口卡：录制 / 导入 ---------------- */
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HomeActionCard(
                            primary = true,
                            icon = GlyphKind.Record,
                            title = "录制屏幕或窗口",
                            desc = "点击自动生成推近运镜，支持麦克风、系统声音与最高 240 fps。",
                            action = "开始录制",
                            onClick = onRecord,
                            compact = shortScreen,
                            height = if (shortScreen) 88.dp else 136.dp,
                            modifier = Modifier.weight(1f),
                        )
                        HomeActionCard(
                            primary = false,
                            icon = GlyphKind.Folder,
                            title = "导入已有视频",
                            desc = "支持一次多选多个视频，先预览封面与信息，再按顺序拼成同一个工程。",
                            action = importProgress?.let { (done, total) ->
                                "正在导入 ${minOf(total, done + 1)}/$total…"
                            } ?: "选择视频",
                            onClick = { launchImport() },
                            enabled = !importing,
                            compact = shortScreen,
                            height = if (shortScreen) 88.dp else 136.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (!shortScreen) Spacer(Modifier.height(14.dp)) else Spacer(Modifier.height(8.dp))

                    /* ---------------- 项目区：一屏内横向滑动 ---------------- */
                    if (projects.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("全部项目", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    if (query.isNotBlank()) "找到 ${visibleProjects.size} / ${projects.size} 个 · 左右滑动查看"
                                    else "共 ${projects.size} 个项目 · 左右滑动查看",
                                    color = StarColors.TextMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            SmallChip("全部 ${projects.size}") { showAllProjects = true }
                        }
                        ProjectSearchSortRow(
                            query = query,
                            onQueryChange = { query = it },
                            sort = sort,
                            onSortChange = {
                                sort = it
                                homePrefs.edit().putString("sort", it.id).apply()
                            },
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }

                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        if (projects.isEmpty()) {
                            EmptyHomeState(
                                compact = shortScreen,
                                modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                            )
                        } else if (visibleProjects.isEmpty()) {
                            Column(
                                Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text("没有找到包含「${query.trim()}」的项目", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(Modifier.height(6.dp))
                                Text("换个关键词，或清除搜索查看全部 ${projects.size} 个项目", color = StarColors.TextMuted, fontSize = 11.5.sp)
                                Spacer(Modifier.height(10.dp))
                                SmallChip("清除搜索") { query = "" }
                            }
                        } else {
                            val areaH = maxHeight.value
                            val compact = areaH < 150f
                            val thumbH = (areaH - 106f).coerceIn(50f, 136f).dp
                            LazyRow(
                                Modifier.fillMaxWidth().fillMaxHeight(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
                            ) {
                                items(visibleProjects, key = { it.id }) { p ->
                                    if (compact) {
                                        CompactProjectChip(
                                            project = p,
                                            onClick = { onOpen(p) },
                                            onDelete = { deleting = p },
                                            onRename = { renaming = p },
                                            onDuplicate = { duplicateProject(p) },
                                            copying = duplicatingId == p.id,
                                        )
                                    } else {
                                        ProjectPosterCard(
                                            project = p,
                                            thumbHeight = thumbH,
                                            onClick = { onOpen(p) },
                                            onDelete = { deleting = p },
                                            onRename = { renaming = p },
                                            onDuplicate = { duplicateProject(p) },
                                            copying = duplicatingId == p.id,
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
                            "数据仅保存在本机 · 无联网遥测",
                            color = StarColors.TextMuted,
                            fontSize = 10.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    settingsTab = "about"
                                    showSettings = true
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text(
                                "v${BuildConfig.VERSION_NAME} · 关于与更新",
                                color = StarColors.AccentText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            /* ---------------- 设置（二级面板） ---------------- */
            if (showSettings) {
                SettingsSheet(
                    updates = updates,
                    initialTab = settingsTab,
                    libraryKind = libraryKind,
                    onLibraryKindChange = { libraryKind = it },
                    libraryBusy = libraryBusy,
                    onUseLibraryVideo = { item ->
                        if (!libraryBusy) {
                            libraryBusy = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { store.createFromLibrary(item, app.library.fileOf(item)) }
                                }
                                libraryBusy = false
                                result.onSuccess { created ->
                                    showSettings = false
                                    onRefresh()
                                    onOpen(created)
                                }.onFailure { toast = it.message ?: "新建工程失败" }
                            }
                        }
                    },
                    toast = { toast = it },
                    onDismiss = { showSettings = false },
                )
            }

            /* ---------------- 全部项目（二级面板，可滚动） ---------------- */
            if (showAllProjects) {
                StarBottomSheet(
                    title = "全部项目",
                    subtitle = if (query.isNotBlank()) "找到 ${visibleProjects.size} / ${projects.size} 个 · 点卡片进入剪辑" else "共 ${projects.size} 个 · 点卡片进入剪辑",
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
                            Text("回到首页点「录制屏幕或窗口」或「导入已有视频」", color = StarColors.TextMuted, fontSize = 12.sp)
                        }
                    } else {
                        ProjectSearchSortRow(
                            query = query,
                            onQueryChange = { query = it },
                            sort = sort,
                            onSortChange = {
                                sort = it
                                homePrefs.edit().putString("sort", it.id).apply()
                            },
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        if (visibleProjects.isEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("没有找到包含「${query.trim()}」的项目", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(Modifier.height(8.dp))
                                SmallChip("清除搜索") { query = "" }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                visibleProjects.forEach { p ->
                                    ProjectRowCard(
                                        project = p,
                                        onClick = {
                                            showAllProjects = false
                                            onOpen(p)
                                        },
                                        onDelete = { deleting = p },
                                        onRename = { renaming = p },
                                        onDuplicate = { duplicateProject(p) },
                                        copying = duplicatingId == p.id,
                                    )
                                }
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
    pendingImportUris?.let { uris ->
        ImportPreviewDialog(
            uris = uris,
            title = "导入视频",
            confirmLabel = "导入所选",
            onDismiss = { if (!importing) pendingImportUris = null },
            onConfirm = { chosen -> startImport(chosen) },
        )
    }
}


@Composable
private fun ProjectSearchSortRow(
    query: String,
    onQueryChange: (String) -> Unit,
    sort: ProjectSort,
    onSortChange: (ProjectSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(10.dp)).background(StarColors.Panel)
                .border(1.dp, StarColors.Line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(GlyphKind.Folder, tint = StarColors.TextMuted, size = 12.dp)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("搜索项目名称…", color = StarColors.TextMuted, fontSize = 11.5.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { if (it.length <= 40) onQueryChange(it) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = StarColors.TextPrimary, fontSize = 11.5.sp),
                    cursorBrush = SolidColor(StarColors.Violet400),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    "清除",
                    color = StarColors.Violet300,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onQueryChange("") }.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
        Box {
            Row(
                Modifier.height(32.dp).clip(RoundedCornerShape(10.dp)).background(StarColors.Panel)
                    .border(1.dp, StarColors.Line, RoundedCornerShape(10.dp)).clickable { menu = true }
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sort.label, color = StarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(3.dp))
                Glyph(GlyphKind.ChevronDown, tint = StarColors.TextMuted, size = 12.dp)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ProjectSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                option.label,
                                color = if (option == sort) StarColors.Violet500 else StarColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = { menu = false; onSortChange(option) },
                    )
                }
            }
        }
    }
}

/* ============================== 首页入口与空态 ============================== */

@Composable
private fun HomeActionCard(
    primary: Boolean,
    icon: GlyphKind,
    title: String,
    desc: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    height: Dp = 136.dp,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(22.dp)
    val bg = if (primary) {
        Brush.linearGradient(listOf(Color(0xFFF5F8FF), Color(0xFFFFFFFF)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFFFFFFF)))
    }
    Column(
        modifier
            .height(height)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (primary) Color(0x302E6BFF) else StarColors.Line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(if (compact) 32.dp else 40.dp)
                    .clip(RoundedCornerShape(if (compact) 10.dp else 13.dp))
                    .background(if (primary) StarColors.Violet500 else StarColors.AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(icon, tint = if (primary) Color.White else StarColors.Violet500, size = if (compact) 15.dp else 19.dp)
            }
            if (compact) {
                Spacer(Modifier.width(8.dp))
                Text(
                    title,
                    color = if (enabled) StarColors.TextPrimary else StarColors.TextMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!compact) {
            Spacer(Modifier.height(10.dp))
            Text(title, color = if (enabled) StarColors.TextPrimary else StarColors.TextMuted, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                desc,
                color = StarColors.TextMuted,
                fontSize = 10.5.sp,
                lineHeight = 15.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                action,
                color = if (primary) StarColors.Violet500 else StarColors.AccentText,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(3.dp))
            Glyph(GlyphKind.ChevronRight, tint = if (primary) StarColors.Violet500 else StarColors.AccentText, size = 12.dp)
        }
    }
}

@Composable
private fun EmptyHomeState(compact: Boolean, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (!compact) {
                Box(
                    Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)).background(StarColors.AccentSoft),
                    contentAlignment = Alignment.Center,
                ) { BrandMark(Modifier.size(46.dp)) }
                Spacer(Modifier.height(12.dp))
            }
            Text("还没有项目", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = if (compact) 14.sp else 17.sp)
            Text(
                "先录一段屏幕，或者导入已有视频开始剪辑。",
                color = StarColors.TextMuted,
                fontSize = if (compact) 10.5.sp else 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (!compact) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EmptyStep("01", "录制或导入")
                    Box(Modifier.padding(horizontal = 7.dp).width(16.dp).height(1.dp).background(StarColors.LineStrong))
                    EmptyStep("02", "运镜与精剪")
                    Box(Modifier.padding(horizontal = 7.dp).width(16.dp).height(1.dp).background(StarColors.LineStrong))
                    EmptyStep("03", "导出成片")
                }
            }
        }
    }
}

@Composable
private fun EmptyStep(num: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(StarColors.AccentSoft).padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(num, color = StarColors.Violet500, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(4.dp))
        Text(label, color = StarColors.TextMuted, fontSize = 10.sp)
    }
}

/* ============================== 项目卡片 ============================== */

/** 首页横向海报卡：宽 232dp，缩略图高度按可用高度自适应，保证一屏内不出现纵向裁切。 */
@Composable
private fun ProjectPosterCard(
    project: Project,
    thumbHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit = {},
    copying: Boolean = false,
) {
    val count = project.clicks.count { it.enabled }
    val assets = projectAssets(project)
    val total = timelineDuration(project)
    val ctx = LocalContext.current
    val coverPath = remember(project.id, project.asset.file) { ctx.filesDir.resolve("projects/${project.id}/${project.asset.file}").absolutePath }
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
            if (assets.size > 1) {
                Text(
                    "${assets.size} 段素材",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xAA2E6BFF)).padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            Text(
                formatDuration(total),
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            project.name, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            if (assets.size > 1) "${assets.size} 段素材 · ${project.asset.width}×${project.asset.height}"
            else "${project.asset.width}×${project.asset.height} · ${project.asset.fps.toInt()} fps · " +
                if (count > 0) "$count 次点击运镜" else "手动运镜",
            color = StarColors.TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(7.dp))
        ThinDivider()
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("继续剪辑 →", color = StarColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            CardTextAction(if (copying) "复制中…" else "复制", onDuplicate)
            Spacer(Modifier.width(1.dp))
            CardTextAction("重命名", onRename)
            Spacer(Modifier.width(1.dp))
            CardTextAction("删除", onDelete, danger = true)
        }
    }
}

@Composable
private fun CardTextAction(text: String, onClick: () -> Unit, danger: Boolean = false) {
    Box(
        Modifier.clip(RoundedCornerShape(7.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        Text(text, color = if (danger) StarColors.TextMuted else StarColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

/** 极矮可用高度（如手机横屏）下的单行紧凑卡，不显示缩略图。 */
@Composable
private fun CompactProjectChip(
    project: Project,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit = {},
    copying: Boolean = false,
) {
    val count = project.clicks.count { it.enabled }
    val total = timelineDuration(project)
    val assets = projectAssets(project)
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
                "${formatDuration(total)} · ${if (assets.size > 1) "${assets.size} 段素材" else if (count > 0) "$count 次点击" else "手动运镜"}",
                color = StarColors.TextMuted, fontSize = 10.5.sp, maxLines = 1,
            )
        }
        CardMiniAction(GlyphKind.Copy, onDuplicate)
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
private fun ProjectRowCard(
    project: Project,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit = {},
    onDuplicate: () -> Unit = {},
    copying: Boolean = false,
) {
    val count = project.clicks.count { it.enabled }
    val assets = projectAssets(project)
    val total = timelineDuration(project)
    val ctx = LocalContext.current
    val coverPath = remember(project.id, project.asset.file) { ctx.filesDir.resolve("projects/${project.id}/${project.asset.file}").absolutePath }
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
                formatDuration(total),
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
                Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !copying, onClick = onDuplicate).padding(5.dp)) {
                    Glyph(GlyphKind.Copy, tint = StarColors.TextMuted, size = 13.dp)
                }
                Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRename).padding(5.dp)) {
                    Glyph(GlyphKind.Pencil, tint = StarColors.TextMuted, size = 13.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (assets.size > 1) "${assets.size} 段素材 · ${project.asset.width}×${project.asset.height} · 共 ${formatDuration(total)}"
                else "${project.asset.width}×${project.asset.height} · ${project.asset.fps.toInt()} fps",
                color = StarColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (assetHasAudio(project)) {
                    MiniTag("原声")
                    Spacer(Modifier.width(6.dp))
                }
                if (assets.size > 1) {
                    MiniTag("${assets.size} 段")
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