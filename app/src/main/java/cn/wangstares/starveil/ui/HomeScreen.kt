package cn.wangstares.starveil.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.BuildConfig
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.updater.UpdateManager
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.BrandWordmark
import cn.wangstares.starveil.ui.components.GhostButton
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
    val scope = rememberCoroutineScope()
    val updateState by updates.state.collectAsState()
    var toast by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }
    var renaming by remember { mutableStateOf<Project?>(null) }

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

    StarVeilBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BrandWordmark(Modifier.weight(1f))
                val hasUpdate = updateState.info?.available == true || updateState.readyVersion != null
                Box {
                    IconCircleButton(
                        onClick = { updates.openDialog() },
                        size = 38.dp,
                        background = if (hasUpdate) StarColors.AccentSoft else StarColors.Panel,
                        borderColor = if (hasUpdate) Color(0x332E6BFF) else StarColors.Line,
                    ) {
                        Glyph(
                            GlyphKind.Download,
                            tint = if (hasUpdate) StarColors.Violet500 else StarColors.TextSecondary,
                            size = 17.dp,
                        )
                    }
                    if (hasUpdate) {
                        Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(StarColors.Violet500))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.clip(RoundedCornerShape(50)).clickable { updates.openDialog() }) {
                    Pill("v${BuildConfig.VERSION_NAME} · ANDROID", color = StarColors.AccentText, background = StarColors.AccentSoft)
                }
            }

            if (shouldShowUpdateBanner(updateState)) {
                Spacer(Modifier.height(12.dp))
                UpdateBanner(updateState) { updates.openDialog() }
            }

            Spacer(Modifier.height(22.dp))

            // ---------------- Hero ----------------
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFFFFFFFF), Color(0xFFF4F8FF), Color(0xFFE9F0FF)),
                            start = Offset(0f, 0f),
                            end = Offset(900f, 1100f),
                        )
                    )
                    .border(1.dp, StarColors.Line, RoundedCornerShape(26.dp))
            ) {
                Column(Modifier.padding(22.dp)) {
                    SectionLabel("ANDROID RECORDING & MOTION STUDIO")
                    Spacer(Modifier.height(12.dp))
                    Text(
                        buildAnnotatedString {
                            append("把屏幕，\n录成一块")
                            withStyle(SpanStyle(color = StarColors.Violet500)) { append("星幕") }
                            append("。")
                        },
                        fontFamily = MaterialTheme.typography.displaySmall.fontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 34.sp,
                        lineHeight = 42.sp,
                        letterSpacing = (-0.8).sp,
                        color = StarColors.TextPrimary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "录制时记住每一次点击，回放时自动推近、平移、回落；剪映式时间线拖一拖就能修剪，再配上场景画布与双语字幕，手机录屏也能有发布级的节奏。",
                        color = StarColors.TextSecondary,
                        fontSize = 13.5.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GradientButton(
                            text = if (importing) "正在导入…" else "开始录制",
                            onClick = onRecord,
                            enabled = !importing,
                            height = 50.dp,
                            modifier = Modifier.weight(1f),
                            leading = { Glyph(GlyphKind.Record, tint = Color.White, size = 16.dp) },
                        )
                        GhostButton(
                            text = "导入视频",
                            onClick = { importer.launch(arrayOf("video/*")) },
                            enabled = !importing,
                            height = 50.dp,
                            modifier = Modifier.weight(1f),
                            leading = { Glyph(GlyphKind.Folder, tint = StarColors.Violet300, size = 17.dp) },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FeaturePill("点击自动运镜")
                        FeaturePill("场景画布")
                        FeaturePill("双语字幕")
                        FeaturePill("剪映式时间线")
                    }
                }
            }

            // ---------------- 继续创作 ----------------
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("继续创作", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (projects.isEmpty()) "录制或导入的视频会出现在这里" else "最近的录制和导入都收在这里，共 ${projects.size} 个项目",
                        color = StarColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            if (projects.isEmpty()) {
                EmptyProjectCard(onRecord)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    projects.forEach { p ->
                        ProjectCard(project = p, onClick = { onOpen(p) }, onDelete = { deleting = p }, onRename = { renaming = p })
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            // ---------------- 星幕的拿手好戏 ----------------
            Text("星幕的拿手好戏", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureCard(Modifier.weight(1f), GlyphKind.Sparkle, "点击 → 推近", "焦点跟随光标，慢进慢出、平滑回落")
                FeatureCard(Modifier.weight(1f), GlyphKind.Frame, "场景画布", "圆角、阴影、光晕与 5 种画幅")
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureCard(Modifier.weight(1f), GlyphKind.Caption, "双语字幕", "主副两行，支持 SRT 导入导出")
                FeatureCard(Modifier.weight(1f), GlyphKind.Scissors, "无损精剪", "拖手柄修剪、手指搓动、双指缩放，随时撤销")
            }

            Spacer(Modifier.height(26.dp))
            Text(
                "全部画面与声音都在本机处理，不上传云端。\n灵感来自开源项目 DogSC（MIT）· 这是独立的 Android 实现，不是官方版本。",
                color = StarColors.TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(28.dp))
        }

        if (toast != null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 26.dp)) {
                ToastPill(toast!!)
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

@Composable
private fun FeaturePill(text: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(StarColors.Panel).border(1.dp, StarColors.Line, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(StarColors.Violet400))
        Spacer(Modifier.width(6.dp))
        Text(text, color = StarColors.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun EmptyProjectCard(onRecord: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.LineStrong, RoundedCornerShape(20.dp))
            .clickable(onClick = onRecord)
            .padding(vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(StarColors.AccentSoft),
            contentAlignment = Alignment.Center,
        ) { Glyph(GlyphKind.Plus, tint = StarColors.Violet300, size = 22.dp) }
        Spacer(Modifier.height(12.dp))
        Text("还没有作品", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text("点这里开始第一块星幕", color = StarColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ProjectCard(project: Project, onClick: () -> Unit, onDelete: () -> Unit, onRename: () -> Unit = {}) {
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
        // 缩略图：品牌渐变 + 画幅角标 + 时长
        Box(
            Modifier
                .width(118.dp)
                .height(74.dp)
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
                Image(
                    bitmap = cover,
                    contentDescription = "工程封面",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                BrandMark(Modifier.size(34.dp))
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
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRename).padding(5.dp),
                ) {
                    Glyph(GlyphKind.Pencil, tint = StarColors.TextMuted, size = 13.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${project.asset.width}×${project.asset.height} · ${project.asset.fps.toInt()} fps",
                color = StarColors.TextSecondary,
                fontSize = 11.5.sp,
            )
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

