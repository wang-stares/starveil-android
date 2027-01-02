package cn.wangstares.starveil.ui

import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.Srt
import cn.wangstares.starveil.core.assetAt
import cn.wangstares.starveil.core.buildTimelineLayout
import cn.wangstares.starveil.core.clipSpeed
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.core.visibleRect
import cn.wangstares.starveil.core.zoomAt
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * 星幕 Android 剪辑台（v0.4 · 剪映式布局）：
 * 顶栏 → 深色预览舞台 → 播放 / 时间码 / 全屏 → 居中播放头时间线（胶片轨 + 字幕轨 + 运镜轨）
 * → 底部「剪辑 / 运镜 / 字幕 / 画布」工具栏，点开后在底部弹出可滚动面板。
 */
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
    var tool by remember { mutableStateOf<String?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var fullPreview by remember { mutableStateOf(false) }
    var focusMode by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val prefs = remember { ctx.getSharedPreferences("starveil.timeline", 0) }
    var showWaveform by remember { mutableStateOf(prefs.getBoolean("waveform", true)) }
    var snapEnabled by remember { mutableStateOf(prefs.getBoolean("snap", true)) }
    var pendingAppendUris by remember { mutableStateOf<List<Uri>?>(null) }
    var appending by remember { mutableStateOf(false) }

    val postToast: (String) -> Unit = { toast = it }

    fun leave() {
        state.playing = false
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { store.save(state.project) } }
            onBack()
        }
    }

    BackHandler {
        when {
            fullPreview -> fullPreview = false
            tool != null -> {
                tool = null
                focusMode = false
            }
            else -> leave()
        }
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

    // 追加视频：与桌面端一样先看封面与信息，确认后接到当前工程时间线末尾
    val appendPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pendingAppendUris = uris
    }
    val appendState = remember(projectId) { OriginalAudioPlayer() }
    DisposableEffect(projectId) { onDispose { appendState.release() } }

    val screenW = LocalConfiguration.current.screenWidthDp
    val initialPps = remember(projectId) {
        ((screenW - 20f) * 0.94f / state.duration.coerceAtLeast(1.0).toFloat()).coerceIn(18f, 140f)
    }
    var pps by remember(projectId) { mutableStateOf(initialPps) }

    val project = state.project

    // 配乐试听：预览画面目前不播放原声，但会把配乐按播放头同步播放出来，方便选曲与调音量
    var musicPlayer by remember(projectId) { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(projectId, project.music?.file) {
        runCatching { musicPlayer?.release() }
        musicPlayer = null
        val track = project.music
        if (track != null) {
            val f = File(ctx.filesDir, "projects/$projectId/${track.file}")
            if (f.isFile) {
                runCatching {
                    MediaPlayer().apply {
                        setDataSource(f.absolutePath)
                        isLooping = true
                        prepare()
                    }
                }.getOrNull()?.let { musicPlayer = it }
            }
        }
        onDispose {
            runCatching { musicPlayer?.release() }
            musicPlayer = null
        }
    }
    LaunchedEffect(project.music?.volume, musicPlayer) {
        val mp = musicPlayer ?: return@LaunchedEffect
        val v = ((project.music?.volume ?: 80.0) / 100.0).toFloat().coerceIn(0f, 1f)
        runCatching { mp.setVolume(v, v) }
    }
    LaunchedEffect(state.playing, project.music?.file, musicPlayer) {
        val mp = musicPlayer ?: return@LaunchedEffect
        if (!state.playing) {
            runCatching { mp.pause() }
            return@LaunchedEffect
        }
        val dur = runCatching { mp.duration }.getOrDefault(0)
        if (dur > 0) {
            runCatching { mp.seekTo(((state.t * 1000.0) % dur).toInt()) }
            runCatching { mp.start() }
        }
        while (state.playing) {
            delay(500)
            val p = musicPlayer ?: continue
            if (runCatching { p.isPlaying }.getOrDefault(false)) {
                val d = runCatching { p.duration }.getOrDefault(0)
                if (d > 0) {
                    val want = ((state.t * 1000.0) % d).toInt()
                    val cur = runCatching { p.currentPosition }.getOrDefault(0)
                    val diff = abs(cur - want)
                    if (diff > 700 && diff < d - 700) runCatching { p.seekTo(want) }
                }
            } else if (state.playing) {
                runCatching { p.start() }
            }
        }
    }

    val aspect = ratioAspect(project.scene.ratio)
    val projectDir = remember(project.id) { File(ctx.filesDir, "projects/${project.id}") }
    val hit = timelineToSource(project.segments, state.t)
    val sample = zoomAt(hit?.sourceT ?: -100.0, project.clicks, project.zoom, hit?.assetIndex ?: 0)
    val activeSeg = hit?.let { h -> project.segments.getOrNull(h.index) }
    val activeAsset = activeSeg?.let { assetAt(project, it.assetIndex) }
    val activeSpeed = activeSeg?.let { clipSpeed(it) } ?: 1.0
    val activeHasAudio = activeAsset?.hasAudio == true

    // 原声试听：跟随播放头同步当前片段素材的声音与音量（导出规则仍由 AudioMixPipeline 处理）
    LaunchedEffect(state.playing, hit?.segmentId, activeAsset?.file, project.audioMute, project.originalVolume, activeSpeed) {
        val asset = activeAsset
        if (!state.playing || asset == null || !activeHasAudio || project.audioMute) {
            appendState.bind(null, 0.0, false, 1.0, 0f)
            return@LaunchedEffect
        }
        val file = File(projectDir, asset.file)
        if (!file.isFile) {
            appendState.bind(null, 0.0, false, 1.0, 0f)
            return@LaunchedEffect
        }
        val path = file.absolutePath
        val vol = (project.originalVolume / 100.0).coerceIn(0.0, 1.0).toFloat()
        appendState.bind(path, hit?.sourceT ?: 0.0, true, activeSpeed, vol)
        while (state.playing) {
            delay(450)
            val curHit = timelineToSource(state.project.segments, state.t)
            if (curHit != null && curHit.segmentId == hit?.segmentId) {
                val p = state.project
                val seg = p.segments.getOrNull(curHit.index)
                val a = seg?.let { assetAt(p, it.assetIndex) }
                val v = (p.originalVolume / 100.0).coerceIn(0.0, 1.0).toFloat()
                appendState.syncDrift(curHit.sourceT, v, seg?.let { clipSpeed(it) } ?: 1.0)
            }
        }
    }

    StarVeilBackground {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sheetH = (maxHeight.value * 0.37f).coerceIn(236f, 316f).dp
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                /* ---------------- 顶栏 ---------------- */
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconCircleButton(onClick = { leave() }, size = 36.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
                        Glyph(GlyphKind.Back, tint = StarColors.TextPrimary, size = 18.dp)
                    }
                    Column(
                        Modifier.weight(1f).padding(horizontal = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { showRename = true }.padding(vertical = 2.dp)
                    ) {
                        Text(project.name, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(5.dp).clip(CircleShape).background(if (state.saved) StarColors.Mint else StarColors.Amber))
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.saved) "已自动保存 · 点名称重命名" else "保存中…", color = StarColors.TextMuted, fontSize = 10.sp)
                        }
                    }
                    IconCircleButton(
                        onClick = { state.undo() }, size = 34.dp,
                        background = StarColors.Panel, borderColor = StarColors.Line,
                        modifier = Modifier.alpha(if (state.canUndo) 1f else 0.35f),
                    ) { Glyph(GlyphKind.Undo, tint = StarColors.TextPrimary, size = 16.dp) }
                    Spacer(Modifier.width(6.dp))
                    IconCircleButton(
                        onClick = { state.redo() }, size = 34.dp,
                        background = StarColors.Panel, borderColor = StarColors.Line,
                        modifier = Modifier.alpha(if (state.canRedo) 1f else 0.35f),
                    ) { Glyph(GlyphKind.Redo, tint = StarColors.TextPrimary, size = 16.dp) }
                    Spacer(Modifier.width(8.dp))
                    GradientButton(
                        text = "导出",
                        onClick = { state.playing = false; showExport = true },
                        height = 36.dp,
                        modifier = Modifier.width(72.dp),
                    )
                }

                /* ---------------- 预览舞台 ---------------- */
                BoxWithConstraints(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    val stageW = maxWidth.value
                    val stageH = maxHeight.value
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Color(0xFF0D0F16)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val innerW = (stageW - 18f).coerceAtLeast(80f)
                        val innerH = (stageH - 18f).coerceAtLeast(60f)
                        val pw = min(innerW, innerH * aspect)
                        val ph = pw / aspect
                        Box(Modifier.size(pw.dp, ph.dp)) {
                            PreviewFrame(project, state.t, Modifier.fillMaxSize())
                            if (focusMode) {
                                Box(
                                    Modifier.fillMaxSize().pointerInput(focusMode) {
                                        detectTapGestures { off ->
                                            val nx = (off.x / size.width).toDouble().coerceIn(0.0, 1.0)
                                            val ny = (off.y / size.height).toDouble().coerceIn(0.0, 1.0)
                                            val h = timelineToSource(state.project.segments, state.t) ?: return@detectTapGestures
                                            val s = zoomAt(h.sourceT, state.project.clicks, state.project.zoom, state.t, state.duration, h.assetIndex)
                                            val vis = visibleRect(s)
                                            val sx = (vis.x + nx * vis.w).coerceIn(0.02, 0.98)
                                            val sy = (vis.y + ny * vis.h).coerceIn(0.02, 0.98)
                                            if (state.addZoomPointAtPlayhead(sx, sy)) {
                                                postToast("已落一个聚焦点，可继续点选")
                                            } else {
                                                postToast("当前没有可用画面")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                        // 舞台角标
                        Pill(
                            text = if (!project.zoom.enabled) "运镜已关" else String.format(Locale.US, "镜头 %.2f×", sample.z),
                            color = if (project.zoom.enabled && sample.z > 1.002) StarColors.AccentText else StarColors.TextSecondary,
                            background = Color(0xE6FFFFFF),
                            dot = project.zoom.enabled && sample.z > 1.002,
                            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                        )
                        Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (focusMode) {
                                Pill(text = "点选聚焦中", color = StarColors.AccentText, background = Color(0xF2FFFFFF), dot = true)
                            }
                            Pill(text = project.scene.ratio, color = StarColors.TextSecondary, background = Color(0xCCFFFFFF))
                        }
                    }
                }

                /* ---------------- 播放 / 时间码 / 全屏 ---------------- */
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconCircleButton(
                        onClick = { state.togglePlay() },
                        size = 42.dp,
                        background = StarColors.Violet500,
                        borderColor = StarColors.Violet500,
                    ) { Glyph(if (state.playing) GlyphKind.Pause else GlyphKind.Play, tint = Color.White, size = 18.dp) }
                    Spacer(Modifier.width(10.dp))
                    Text(timeShort(state.t), color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(" / ${timeShort(state.duration)}", color = StarColors.TextMuted, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    if (focusMode) {
                        SmallChip("结束点选") { focusMode = false }
                        Spacer(Modifier.width(8.dp))
                    }
                    IconCircleButton(
                        onClick = { fullPreview = true },
                        size = 36.dp,
                        background = StarColors.Panel,
                        borderColor = StarColors.Line,
                    ) { Glyph(GlyphKind.Fullscreen, tint = StarColors.TextPrimary, size = 17.dp) }
                }

                /* ---------------- 时间线工具条 ---------------- */
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TimelineToggleChip(if (showWaveform) "波形 · 开" else "波形", showWaveform) {
                        showWaveform = !showWaveform
                        prefs.edit().putBoolean("waveform", showWaveform).apply()
                    }
                    TimelineToggleChip(if (snapEnabled) "吸附 · 开" else "吸附", snapEnabled) {
                        snapEnabled = !snapEnabled
                        prefs.edit().putBoolean("snap", snapEnabled).apply()
                        postToast(if (snapEnabled) "拖动时会吸附到播放头与边界" else "已关闭时间线吸附")
                    }
                    TimelineToggleChip("复制", false) {
                        val msg = state.duplicateSelection()
                        postToast(msg ?: "先选中片段、字幕或标题")
                    }
                    Spacer(Modifier.weight(1f))
                    TimelineToggleChip(if (appending) "导入中…" else "＋ 素材", false) {
                        if (!appending) appendPicker.launch(arrayOf("video/*"))
                    }
                }

                /* ---------------- 剪映式时间线 ---------------- */
                EditorTimeline(
                    state = state,
                    projectDir = projectDir,
                    showWaveform = showWaveform,
                    snapEnabled = snapEnabled,
                    pps = pps,
                    onPpsChange = { pps = it },
                    onEditCaption = {
                        tool = "字幕"
                        focusMode = false
                    },
                    onEditTitle = {
                        tool = "标题"
                        focusMode = false
                    },
                    modifier = Modifier.padding(horizontal = 10.dp),
                )

                /* ---------------- 底部工具栏 / 工具面板 ---------------- */
                if (tool == null) {
                    EditorToolBar(onPick = { tool = it })
                } else {
                    EditorToolSheet(
                        tool = tool!!,
                        height = sheetH,
                        state = state,
                        focusMode = focusMode,
                        toast = postToast,
                        onToggleFocus = {
                            if (!focusMode && state.project.zoom.mode == "push") {
                                postToast("当前是「缓慢推进」模式，不按点击聚焦；切成经典或连续再点选")
                            } else {
                                focusMode = !focusMode
                                if (focusMode) postToast("在预览画面上点一下，落一个聚焦点")
                            }
                        },
                        onClose = {
                            tool = null
                            focusMode = false
                        },
                        onImportSrt = { srtImporter.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) },
                        onExportSrt = { srtExporter.launch("星幕字幕.srt") },
                    )
                }
            }

            if (toast != null) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(
                        bottom = (if (tool == null) 86f else sheetH.value + 8f).dp,
                        start = 24.dp, end = 24.dp,
                    )
                ) { ToastPill(toast!!) }
            }

            /* ---------------- 全屏预览 ---------------- */
            if (fullPreview) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF05060A))
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { state.togglePlay() },
                                onDoubleTap = { fullPreview = false },
                            )
                        },
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val fw = maxWidth.value * 0.96f
                        val fh = maxHeight.value * 0.82f
                        val pw = min(fw, fh * aspect)
                        val ph = pw / aspect
                        Box(Modifier.align(Alignment.Center).size(pw.dp, ph.dp)) {
                            PreviewFrame(project, state.t, Modifier.fillMaxSize())
                        }
                        Text(
                            "轻点画面 播放 / 暂停 · 双击或右上角退出全屏",
                            color = Color(0x99FFFFFF),
                            fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
                        )
                    }
                    IconCircleButton(
                        onClick = { fullPreview = false },
                        size = 38.dp,
                        background = Color(0x33FFFFFF),
                        borderColor = Color(0x33FFFFFF),
                        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(14.dp),
                    ) { Glyph(GlyphKind.ExitFullscreen, tint = Color.White, size = 18.dp) }
                }
            }
        }
    }

    if (showExport) {
        ExportDialog(project = project, onDismiss = { showExport = false })
    }

    pendingAppendUris?.let { uris ->
        ImportPreviewDialog(
            uris = uris,
            title = "追加素材到时间线",
            confirmLabel = "追加到时间线",
            onDismiss = { if (!appending) pendingAppendUris = null },
            onConfirm = { chosen ->
                if (chosen.isEmpty()) return@ImportPreviewDialog
                appending = true
                pendingAppendUris = null
                scope.launch {
                    val added = withContext(Dispatchers.IO) {
                        val list = ArrayList<cn.wangstares.starveil.model.Asset>()
                        var failed = 0
                        for (u in chosen) {
                            runCatching { store.appendAssetFromUri(projectId, u) }
                                .onSuccess { list.add(it) }
                                .onFailure { failed++ }
                        }
                        list to failed
                    }
                    appending = false
                    if (added.first.isNotEmpty()) {
                        state.appendAssets(added.first)
                        postToast("已追加 ${added.first.size} 段素材" + if (added.second > 0) "，${added.second} 个文件失败" else "")
                    } else {
                        postToast("追加失败：所选文件无法读取")
                    }
                }
            },
        )
    }

    if (showRename) {
        var draft by remember { mutableStateOf(state.project.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = StarColors.Elevated,
            title = { Text("重命名工程", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFF2F4F8)).border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)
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

/* ============================== 底部工具栏 ============================== */

@Composable
private fun EditorToolBar(onPick: (String) -> Unit) {
    val tools = listOf(
        "剪辑" to GlyphKind.Scissors,
        "音乐" to GlyphKind.Music,
        "运镜" to GlyphKind.Sparkle,
        "调色" to GlyphKind.Palette,
        "字幕" to GlyphKind.Caption,
        "标题" to GlyphKind.Type,
        "画布" to GlyphKind.Frame,
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tools.forEach { (name, glyph) ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { onPick(name) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(StarColors.Panel).border(1.dp, StarColors.Line, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) { Glyph(glyph, tint = StarColors.TextPrimary, size = 20.dp) }
                Spacer(Modifier.height(4.dp))
                Text(name, color = StarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/* ============================== 工具面板容器 ============================== */

@Composable
private fun EditorToolSheet(
    tool: String,
    height: Dp,
    state: EditorState,
    focusMode: Boolean,
    toast: (String) -> Unit,
    onToggleFocus: () -> Unit,
    onClose: () -> Unit,
    onImportSrt: () -> Unit,
    onExportSrt: () -> Unit,
) {
    val info = when (tool) {
        "剪辑" -> Triple(GlyphKind.Scissors, "剪辑", "片段 · 标记 · 聚焦点")
        "音乐" -> Triple(GlyphKind.Music, "音乐", "配乐 · 本地扫描 · 素材库")
        "运镜" -> Triple(GlyphKind.Sparkle, "运镜", "自动推近 · 节奏 · 手动聚焦")
        "调色" -> Triple(GlyphKind.Palette, "调色", "滤镜预设 · 亮度 · 对比度 · 饱和度 · 色相")
        "字幕" -> Triple(GlyphKind.Caption, "字幕", "双语字幕 · SRT · 样式")
        "标题" -> Triple(GlyphKind.Type, "标题", "独立文字图层 · 预设 · 位置 · 入出场动画")
        else -> Triple(GlyphKind.Frame, "画布", "比例 · 场景预设 · 背景 · 留白")
    }
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Column(
        Modifier.fillMaxWidth().height(height).clip(shape).background(StarColors.Panel).border(1.dp, StarColors.Line, shape)
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 7.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE2E5EC)))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 5.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(StarColors.AccentSoft), contentAlignment = Alignment.Center) {
                Glyph(info.first, tint = StarColors.Violet300, size = 17.dp)
            }
            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                Text(info.second, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                Text(info.third, color = StarColors.TextMuted, fontSize = 10.5.sp)
            }
            IconCircleButton(onClick = onClose, size = 32.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
                Glyph(GlyphKind.ChevronDown, tint = StarColors.TextSecondary, size = 16.dp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(StarColors.Line))
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            when (tool) {
                "剪辑" -> EditSheetContent(state, toast)
                "音乐" -> MusicSheetContent(state, toast)
                "运镜" -> MotionSheetContent(state, focusMode, onToggleFocus, toast)
                "调色" -> ColorSheetContent(state, toast)
                "字幕" -> CaptionSheetContent(state, onImportSrt, onExportSrt, toast)
                "标题" -> TitleSheetContent(state, toast)
                else -> SceneSheetContent(state, toast)
            }
        }
    }
}
/** 时间线工具条小胶囊：开启态用主色实心，关闭态用浅底描边。 */
@Composable
fun TimelineToggleChip(text: String, active: Boolean, onClick: () -> Unit) {
    val bg = if (active) StarColors.Violet500 else StarColors.Panel
    val fg = if (active) Color.White else StarColors.TextSecondary
    Text(
        text = text,
        color = fg,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    )
}
