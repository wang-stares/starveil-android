package cn.wangstares.starveil.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.Srt
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.core.zoomAt
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.min

@Composable
fun EditorScreen(projectId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = (ctx.applicationContext as StarVeilApplication).store
    val loaded = remember(projectId) { runCatching { store.load(projectId) }.getOrNull() }

    if (loaded == null) {
        StarVeilBackground {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                BrandMark(size = 56.dp)
                Spacer(Modifier.height(14.dp))
                Text("找不到这个工程", color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Text("可能已被删除，返回首页看看其他作品。", color = StarColors.TextMuted, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                GhostButton("返回首页", onClick = onBack, contentColor = StarColors.Violet300)
            }
        }
        return
    }

    val state = remember(projectId) { EditorState(store, loaded) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("剪辑") }
    var showExport by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    val postToast: (String) -> Unit = { toast = it }

    fun leave() {
        state.playing = false
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { store.save(state.project) } }
            onBack()
        }
    }

    BackHandler {
        if (showExport) showExport = false else leave()
    }

    // 自动保存（防抖 550ms）
    LaunchedEffect(state.project) {
        if (!state.saved) {
            val target = state.project
            delay(550)
            withContext(Dispatchers.IO) { runCatching { store.save(target) } }
            if (state.project == target) state.markSaved()
        }
    }

    // 播放：按帧推进成片时间
    LaunchedEffect(state.playing) {
        if (!state.playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (state.playing) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1_000_000_000.0
            last = now
            val next = state.t + dt
            if (next >= state.duration) {
                state.seekTo(state.duration)
                state.playing = false
            } else {
                state.seekTo(next)
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    // SRT 导入
    val srtImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        Srt.parse(text)
                    }
                }
                result.onSuccess { list ->
                    if (list.isEmpty()) {
                        postToast("没有识别到字幕条目，请确认是标准 SRT 文件")
                    } else {
                        state.replaceCaptions(list)
                        postToast("已导入 ${list.size} 条字幕")
                    }
                }.onFailure { postToast("读取失败：${it.message ?: "未知错误"}") }
            }
        }
    }

    // SRT 导出（SAF 创建文本文件）
    val srtExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch {
                val content = Srt.build(state.project.captions)
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out -> out.write(content.toByteArray(Charsets.UTF_8)) }
                            ?: error("无法写入所选位置")
                    }.isSuccess
                }
                postToast(if (ok) "已导出 SRT 字幕" else "导出失败，请换个位置再试")
            }
        }
    }

    val project = state.project
    val ratio = project.scene.ratio
    val aspect = ratioAspect(ratio)
    val hit = timelineToSource(project.segments, state.t)
    val sample = zoomAt(hit?.sourceT ?: -100.0, project.clicks, project.zoom)
    val segCount = project.segments.size

    StarVeilBackground {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // ---------------- 顶栏 ----------------
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconCircleButton(onClick = { leave() }, size = 36.dp) { Glyph(GlyphKind.Back, tint = StarColors.TextPrimary, size = 18.dp) }
                    Column(
                        Modifier.weight(1f).padding(horizontal = 10.dp).clip(RoundedCornerShape(8.dp)).clickable { showRename = true }.padding(vertical = 2.dp)
                    ) {
                        Text(project.name, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(5.dp).clip(CircleShape).background(if (state.saved) StarColors.Mint else StarColors.Amber))
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.saved) "已自动保存 · 点名称可重命名" else "保存中…", color = StarColors.TextMuted, fontSize = 10.sp)
                        }
                    }
                    IconCircleButton(
                        onClick = { state.undo() }, size = 34.dp,
                        background = Color(0x0FFFFFFF), borderColor = StarColors.Line,
                        modifier = Modifier.alpha(if (state.canUndo) 1f else 0.35f),
                    ) { Glyph(GlyphKind.Undo, tint = StarColors.TextPrimary, size = 16.dp) }
                    Spacer(Modifier.width(6.dp))
                    IconCircleButton(
                        onClick = { state.redo() }, size = 34.dp,
                        background = Color(0x0FFFFFFF), borderColor = StarColors.Line,
                        modifier = Modifier.alpha(if (state.canRedo) 1f else 0.35f),
                    ) { Glyph(GlyphKind.Redo, tint = StarColors.TextPrimary, size = 16.dp) }
                    Spacer(Modifier.width(8.dp))
                    GradientButton(
                        text = "导出",
                        onClick = { state.playing = false; showExport = true },
                        height = 38.dp,
                        modifier = Modifier.width(80.dp),
                    )
                }

                // ---------------- 预览 ----------------
                BoxWithConstraints(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    val maxW = maxWidth.value
                    val maxH = maxHeight.value
                    val pw = min(maxW, maxH * aspect)
                    val ph = pw / aspect
                    Box(Modifier.size(pw.dp, ph.dp).align(Alignment.Center)) {
                        PreviewFrame(project, state.t, Modifier.fillMaxSize())
                        // 镜头倍率徽标
                        Pill(
                            text = if (!project.zoom.enabled) "运镜已关" else String.format(Locale.US, "镜头 %.2f×", sample.z),
                            color = if (project.zoom.enabled && sample.z > 1.002) StarColors.Violet300 else StarColors.TextMuted,
                            background = Color(0xC2120E20),
                            dot = project.zoom.enabled && sample.z > 1.002,
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        )
                        if (state.project.captions.none { state.t in it.start..it.end } && project.zoom.enabled && sample.z <= 1.002) {
                            // 空状态提示：不遮挡画面，仅在角落轻提示
                            Pill(
                                text = "静帧 1.00×",
                                color = StarColors.TextMuted,
                                background = Color(0x99120E20),
                                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                            )
                        }
                    }
                }

                // ---------------- 走带与时间线 ----------------
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconCircleButton(
                            onClick = { state.togglePlay() },
                            size = 46.dp,
                            background = StarColors.Violet500,
                            borderColor = StarColors.Violet300,
                        ) { Glyph(if (state.playing) GlyphKind.Pause else GlyphKind.Play, tint = Color(0xFF140D2B), size = 20.dp) }
                        Spacer(Modifier.width(10.dp))
                        Text(timeShort(state.t), color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(" / ${timeShort(state.duration)}", color = StarColors.TextMuted, fontSize = 12.5.sp)
                        Spacer(Modifier.weight(1f))
                        GhostButton(
                            text = "＋ 字幕",
                            onClick = {
                                state.addCaptionAtPlayhead()
                                tab = "字幕"
                                postToast("已添加字幕，直接修改文字")
                            },
                            height = 36.dp,
                            contentColor = StarColors.Violet300,
                        )
                        Spacer(Modifier.width(6.dp))
                        IconCircleButton(
                            onClick = {
                                state.addMarker()
                                postToast("已在当前时刻打上标记")
                            },
                            size = 38.dp,
                            background = Color(0x14FFFFFF),
                            borderColor = StarColors.Line,
                        ) { Glyph(GlyphKind.Marker, tint = StarColors.Moon, size = 18.dp) }
                    }
                    Spacer(Modifier.height(2.dp))
                    TimelineScrubber(state)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf("剪辑" to "剪辑", "字幕" to "字幕", "画布" to "画布", "运镜" to "运镜"),
                        tab,
                        { tab = it },
                        Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // ---------------- 分页内容 ----------------
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    when (tab) {
                        "剪辑" -> EditTabContent(state, postToast)
                        "字幕" -> CaptionTabContent(
                            state = state,
                            onImportSrt = { srtImporter.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) },
                            onExportSrt = { srtExporter.launch("星幕字幕.srt") },
                            toast = postToast,
                        )
                        "画布" -> SceneTabContent(state)
                        else -> MotionTabContent(state)
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }

            if (toast != null) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 300.dp, start = 24.dp, end = 24.dp)) {
                    ToastPill(toast!!)
                }
            }
        }
    }

    if (showExport) {
        ExportDialog(project = project, onDismiss = { showExport = false })
    }

    if (showRename) {
        var draft by remember { mutableStateOf(state.project.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = StarColors.Elevated,
            title = { Text("重命名工程", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xCC0B0913)).border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 30) draft = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = StarColors.TextPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(StarColors.Violet400),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    state.rename(draft)
                    showRename = false
                }) { Text("保存", color = StarColors.Violet300, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text("取消", color = StarColors.TextSecondary) }
            },
        )
    }
}

/** 画布比例字符串 → 宽高比。 */
fun ratioAspect(ratio: String): Float = when (ratio) {
    "9:16" -> 9f / 16f
    "1:1" -> 1f
    "4:3" -> 4f / 3f
    "21:9" -> 21f / 9f
    else -> 16f / 9f
}

/** 剪辑台时间显示：mm:ss.s。 */
fun timeShort(t: Double): String {
    val safe = t.coerceAtLeast(0.0)
    val m = (safe / 60).toInt()
    val s = safe - m * 60
    return String.format(Locale.US, "%02d:%04.1f", m, s)
}

@Suppress("unused")
private fun Context.unused() = Unit