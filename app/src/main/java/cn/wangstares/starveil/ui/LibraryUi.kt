package cn.wangstares.starveil.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.LibrarySort
import cn.wangstares.starveil.core.ScanCandidate
import cn.wangstares.starveil.core.sortLibraryItems
import cn.wangstares.starveil.model.LibraryItem
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private fun fmtBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024) return "$bytes B"
    if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    return String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}

private fun fmtDate(ms: Long): String {
    if (ms <= 0L) return "未知时间"
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    return sdf.format(java.util.Date(ms))
}

private fun itemMeta(item: LibraryItem): String {
    val dur = if (item.duration > 0.0) timeShort(item.duration) else if (item.kind == "audio") "时长未知" else "时长未知"
    val size = fmtBytes(item.size)
    return if (item.kind == "audio") {
        "$dur · $size · 文件 ${fmtDate(item.modifiedAt)} · 入库 ${fmtDate(item.addedAt)}"
    } else {
        "${item.width}×${item.height} · ${item.fps.roundToInt()} fps · $dur · $size · 文件 ${fmtDate(item.modifiedAt)} · 入库 ${fmtDate(item.addedAt)}"
    }
}

/**
 * 素材库浏览器（二级面板内使用，可出现在首页「素材库」与剪辑台「音乐」面板里）：
 * 支持一键扫描本地音乐 / 视频、手动导入、六种排序（导入时间 / 文件时间 / 文件大小 各自正倒序）、移除与复用。
 */
@Composable
fun LibraryContent(
    kind: String,
    onKindChange: ((String) -> Unit)? = null,
    canUseMusic: Boolean,
    toast: (String) -> Unit,
    onUseMusic: (LibraryItem) -> Unit = {},
    onOpenProject: (LibraryItem) -> Unit = {},
) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as StarVeilApplication
    val library = app.library
    val scope = rememberCoroutineScope()

    var reload by remember { mutableStateOf(0) }
    var items by remember { mutableStateOf<List<LibraryItem>>(emptyList()) }
    var scan by remember { mutableStateOf<List<ScanCandidate>?>(null) }
    var sort by remember { mutableStateOf(LibrarySort.ADDED_DESC) }
    var sortOpen by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var previewId by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPreview() {
        runCatching { player?.release() }
        player = null
        previewId = null
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { player?.release() } }
    }

    LaunchedEffect(kind, reload) {
        items = withContext(Dispatchers.IO) { library.list(kind) }
    }
    LaunchedEffect(kind) {
        scan = null
        stopPreview()
    }

    fun togglePreview(item: LibraryItem) {
        if (previewId == item.id) {
            stopPreview()
            return
        }
        stopPreview()
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(library.fileOf(item).absolutePath)
            mp.prepare()
            mp.start()
            mp.setOnCompletionListener { previewId = null }
            player = mp
            previewId = item.id
        }.onFailure { toast("这段音乐无法试听，文件可能已损坏") }
    }

    fun doScan() {
        if (scanning) return
        scanning = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { library.scan(kind) } }
            scanning = false
            result.onSuccess { list ->
                scan = list
                val fresh = list.count { !it.inLibrary }
                toast(
                    if (list.isEmpty()) "系统媒体库里没找到本地${if (kind == "audio") "音乐" else "视频"}，可以点「导入本地${if (kind == "audio") "音乐" else "视频"}」手动选择"
                    else "扫描到 ${list.size} 个文件，其中 $fresh 个还没入库"
                )
            }.onFailure { toast(it.message ?: "扫描失败") }
        }
    }

    val scanPermission = if (Build.VERSION.SDK_INT >= 33) {
        if (kind == "audio") Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_MEDIA_VIDEO
    } else Manifest.permission.READ_EXTERNAL_STORAGE
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) doScan() else toast("没有读取本地媒体库的权限，可以点「导入本地${if (kind == "audio") "音乐" else "视频"}」手动选择")
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch {
                var added = 0
                var firstError: String? = null
                withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        runCatching { library.addFromUri(kind, uri) }
                            .onSuccess { added++ }
                            .onFailure { if (firstError == null) firstError = it.message ?: "导入失败" }
                    }
                }
                busy = false
                reload++
                if (added > 0) toast("已加入素材库 $added 个${if (kind == "audio") "音乐" else "视频"}") else firstError?.let { toast(it) }
            }
        }
    }

    fun refreshScanFlags(lib: List<LibraryItem>) {
        val paths = lib.map { it.sourcePath }.toSet()
        scan = scan?.map { if (it.path in paths) it.copy(inLibrary = true) else it }
    }

    fun addCandidates(cands: List<ScanCandidate>) {
        if (cands.isEmpty() || busy) return
        busy = true
        scope.launch {
            var added = 0
            var firstError: String? = null
            val latest = withContext(Dispatchers.IO) {
                cands.forEach { c ->
                    runCatching { library.addFromUri(kind, Uri.parse(c.path), c.path, c.name, c.size, c.modifiedAt) }
                        .onSuccess { added++ }
                        .onFailure { if (firstError == null) firstError = it.message ?: "加入失败" }
                }
                library.list(kind)
            }
            items = latest
            refreshScanFlags(latest)
            busy = false
            if (added > 0) toast("已加入素材库 $added 个${if (kind == "audio") "音乐" else "视频"}") else firstError?.let { toast(it) }
        }
    }

    fun removeItem(item: LibraryItem) {
        if (busy) return
        busy = true
        scope.launch {
            if (previewId == item.id) stopPreview()
            val latest = withContext(Dispatchers.IO) {
                library.remove(item.id)
                library.list(kind)
            }
            items = latest
            val paths = latest.map { it.sourcePath }.toSet()
            scan = scan?.map { if (it.path in paths) it.copy(inLibrary = true) else if (it.path == item.sourcePath) it.copy(inLibrary = false) else it }
            busy = false
            toast("已把「${item.name}」移出素材库（原文件未删除）")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onKindChange != null) {
            Segmented(
                listOf("video" to "视频素材", "audio" to "音乐素材"),
                kind,
                onKindChange,
                Modifier.fillMaxWidth(),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            GradientButton(
                text = if (scanning) "扫描中…" else "一键扫描本地${if (kind == "audio") "音乐" else "视频"}",
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(ctx, scanPermission) == PackageManager.PERMISSION_GRANTED
                    if (granted) doScan() else permLauncher.launch(scanPermission)
                },
                enabled = !scanning && !busy,
                height = 42.dp,
                modifier = Modifier.weight(1f),
                leading = { Glyph(GlyphKind.Refresh, tint = Color.White, size = 15.dp) },
            )
            GhostButton(
                text = if (busy) "处理中…" else "导入本地${if (kind == "audio") "音乐" else "视频"}",
                onClick = {
                    if (kind == "audio") importLauncher.launch(arrayOf("audio/*"))
                    else importLauncher.launch(arrayOf("video/*"))
                },
                enabled = !busy,
                height = 42.dp,
                modifier = Modifier.weight(1f),
                contentColor = StarColors.Violet300,
                leading = { Glyph(GlyphKind.Folder, tint = StarColors.Violet300, size = 15.dp) },
            )
        }
        Text(
            if (kind == "audio") "扫描会检查系统音乐库；也可以手动选任意本地音频（mp3 / wav / flac / m4a / aac / ogg）。"
            else "扫描会检查系统视频库；也可以手动选任意本地视频（mp4 / mov / mkv / webm）。",
            color = StarColors.TextMuted, fontSize = 10.5.sp, lineHeight = 15.sp,
        )

        scan?.let { list ->
            val pending = list.count { !it.inLibrary }
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp), color = Color(0xFFF7FAFF)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("扫描结果", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("找到 ${list.size} 个 · $pending 个未入库", color = StarColors.TextSecondary, fontSize = 10.5.sp)
                    }
                    SmallChip("全部加入", Modifier) { addCandidates(list.filter { !it.inLibrary }) }
                    Spacer(Modifier.width(6.dp))
                    SmallChip("收起", Modifier) { scan = null }
                }
                if (list.isEmpty()) {
                    Text(
                        "常用目录里没找到本地${if (kind == "audio") "音乐" else "视频"}，试试「导入本地${if (kind == "audio") "音乐" else "视频"}」手动选择。",
                        color = StarColors.TextSecondary, fontSize = 11.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.take(60).forEach { c ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(StarColors.Panel).border(1.dp, StarColors.Line, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.name, color = StarColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${fmtBytes(c.size)} · ${fmtDate(c.modifiedAt)}", color = StarColors.TextMuted, fontSize = 10.sp)
                                }
                                Spacer(Modifier.width(6.dp))
                                if (c.inLibrary) {
                                    Text("已在库", color = StarColors.Mint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                                } else {
                                    SmallChip("加入", Modifier) { addCandidates(listOf(c)) }
                                }
                            }
                        }
                        if (list.size > 60) {
                            Text("仅显示前 60 个，共 ${list.size} 个；「全部加入」会加入全部未入库文件。", color = StarColors.TextMuted, fontSize = 10.5.sp)
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Glyph(GlyphKind.Folder, tint = StarColors.TextSecondary, size = 14.dp)
                Spacer(Modifier.width(5.dp))
                Text("素材库", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
                Text("${items.size}", color = StarColors.TextMuted, fontSize = 11.sp)
            }
            Box {
                Text(
                    "排序：${sort.label}",
                    color = StarColors.AccentText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(StarColors.AccentSoft).clickable { sortOpen = true }.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 1,
                )
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    LibrarySort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label, color = if (s == sort) StarColors.Violet300 else StarColors.TextPrimary, fontSize = 13.sp, fontWeight = if (s == sort) FontWeight.Bold else FontWeight.Normal) },
                            onClick = { sort = s; sortOpen = false },
                        )
                    }
                }
            }
        }

        val sorted = remember(items, sort) { sortLibraryItems(items, sort) }
        if (sorted.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp), shape = RoundedCornerShape(16.dp)) {
                Text("素材库还是空的", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(4.dp))
                Text(
                    "点上面的「一键扫描本地${if (kind == "audio") "音乐" else "视频"}」或「导入本地${if (kind == "audio") "音乐" else "视频"}」，加入后所有工程都能直接复用。",
                    color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sorted.take(120).forEach { item ->
                    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(StarColors.AccentSoft),
                                contentAlignment = Alignment.Center,
                            ) { Glyph(if (item.kind == "audio") GlyphKind.Music else GlyphKind.Video, tint = StarColors.Violet300, size = 18.dp) }
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(item.name, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text(itemMeta(item), color = StarColors.TextMuted, fontSize = 10.sp, lineHeight = 14.sp)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (item.kind == "audio") {
                                        SmallChip(if (previewId == item.id) "停止" else "试听", Modifier) { togglePreview(item) }
                                        if (canUseMusic) {
                                            SmallChip("设为配乐", Modifier) { onUseMusic(item) }
                                        } else {
                                            Text("到剪辑台可设为配乐", color = StarColors.TextMuted, fontSize = 10.sp)
                                        }
                                    } else {
                                        SmallChip("用视频新建工程", Modifier) { onOpenProject(item) }
                                    }
                                    Text(
                                        "移除",
                                        color = StarColors.Rose,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy) { removeItem(item) }.padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (sorted.size > 120) {
                    Text("仅显示前 120 个，共 ${sorted.size} 个素材。", color = StarColors.TextMuted, fontSize = 10.5.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }
}
