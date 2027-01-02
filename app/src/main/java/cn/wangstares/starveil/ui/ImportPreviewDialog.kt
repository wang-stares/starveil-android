package cn.wangstares.starveil.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.ImportVideoInfo
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private data class ImportPreviewItem(
    val info: ImportVideoInfo,
    val thumb: ImageBitmap?,
    var selected: Boolean,
)

/**
 * 导入前预览对话框（与桌面端 ImportPreviewDialog 对齐）：
 * 先展示每个视频的封面、尺寸、时长、帧率与音轨，支持勾选与播放预览，确认后才开始复制导入。
 */
@Composable
fun ImportPreviewDialog(
    uris: List<Uri>,
    title: String = "导入视频",
    confirmLabel: String = "导入所选",
    onDismiss: () -> Unit,
    onConfirm: (List<Uri>) -> Unit,
) {
    val ctx = LocalContext.current
    val store = (ctx.applicationContext as StarVeilApplication).store
    val items = remember(uris) { mutableStateListOf<ImportPreviewItem>() }
    var loading by remember { mutableStateOf(true) }
    var activeIdx by remember { mutableIntStateOf(0) }
    var previewError by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    val videoView = remember { VideoView(ctx) }

    LaunchedEffect(uris) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            uris.map { uri ->
                val info = store.inspectImportUri(uri)
                val thumb = if (info.error == null) loadImportThumb(ctx, uri) else null
                ImportPreviewItem(info, thumb?.asImageBitmap(), info.error == null)
            }
        }
        items.clear()
        items.addAll(loaded)
        activeIdx = items.indexOfFirst { it.info.error == null }.coerceAtLeast(0)
        loading = false
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { videoView.stopPlayback() }
        }
    }

    val active = items.getOrNull(activeIdx)
    LaunchedEffect(active?.info?.uri, active?.info?.error) {
        previewError = false
        playing = false
        runCatching { videoView.stopPlayback() }
        val info = active?.info
        if (info != null && info.error == null) {
            runCatching {
                videoView.setVideoURI(info.uri)
                videoView.setOnPreparedListener { mp ->
                    mp.isLooping = true
                    runCatching { videoView.seekTo(1) }
                }
                videoView.setOnErrorListener { _, _, _ ->
                    previewError = true
                    true
                }
            }.onFailure { previewError = true }
        }
    }

    val selectedCount = items.count { it.selected && it.info.error == null }

    Dialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 14.dp)
                .fillMaxWidth()
                .heightIn(max = 660.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(StarColors.Elevated)
                .border(1.dp, StarColors.Line, RoundedCornerShape(22.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        if (loading) "正在读取视频信息…" else "共 ${items.size} 个视频 · 先看封面与信息，确认后再导入",
                        color = StarColors.TextMuted, fontSize = 11.sp,
                    )
                }
                if (!loading && items.count { it.info.error == null } > 1) {
                    val allSelected = items.filter { it.info.error == null }.all { it.selected }
                    Text(
                        if (allSelected) "取消全选" else "全选",
                        color = StarColors.Violet300,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                items.forEachIndexed { i, item ->
                                    if (item.info.error == null) items[i] = item.copy(selected = !allSelected)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // 预览舞台
            val a = active
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0D0F16)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loading -> Text("读取中…", color = Color(0x99FFFFFF), fontSize = 12.sp)
                    a == null || a.info.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Glyph(GlyphKind.Video, tint = Color(0x99FFFFFF), size = 30.dp)
                        Spacer(Modifier.height(6.dp))
                        Text("这个文件无法预览", color = Color(0x99FFFFFF), fontSize = 12.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(a?.info?.error ?: "无法读取", color = Color(0xCCFF9B93), fontSize = 10.sp)
                    }
                    previewError -> {
                        val thumb = a.thumb
                        if (thumb != null) Image(thumb, "视频封面", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                        else Text("预览播放失败，导入后仍可尝试使用", color = Color(0x99FFFFFF), fontSize = 11.sp)
                    }
                    else -> {
                        AndroidView(factory = { videoView }, modifier = Modifier.fillMaxWidth(), update = { })
                        Box(
                            Modifier.align(Alignment.BottomStart).padding(8.dp).size(32.dp).clip(CircleShape)
                                .background(Color(0xB3000000)).clickable {
                                    playing = !playing
                                    runCatching {
                                        if (playing) videoView.start() else videoView.pause()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Glyph(if (playing) GlyphKind.Pause else GlyphKind.Play, tint = Color.White, size = 14.dp)
                        }
                        if (a.thumb != null && !playing) {
                            // 暂停时用轻量封面做占位更稳定，播放时 VideoView 会在上层显示
                        }
                    }
                }
                if (a != null && a.info.error == null && !loading) {
                    Text(
                        String.format(Locale.US, "%.2f fps · %s", a.info.fps, timeShort(a.info.duration)),
                        color = Color(0xCCFFFFFF),
                        fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                            .clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (active != null) {
                Text(
                    active.info.name,
                    color = StarColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (active.info.error != null) active.info.error
                    else "${active.info.width}×${active.info.height} · ${timeShort(active.info.duration)} · ${if (active.info.hasAudio) "有音轨" else "无音轨"}",
                    color = if (active.info.error != null) StarColors.Rose else StarColors.TextMuted,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                )
                Spacer(Modifier.height(6.dp))
            }

            // 列表
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 190.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.forEachIndexed { idx, item ->
                    val bad = item.info.error != null
                    val activeRow = idx == activeIdx
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activeRow) StarColors.AccentSoft else Color(0xFFF6F7FA))
                            .border(1.dp, if (activeRow) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(12.dp))
                            .clickable { activeIdx = idx }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (item.selected && !bad) StarColors.Violet500 else Color.Transparent)
                                .border(1.5.dp, if (bad) StarColors.Line else StarColors.Violet500, RoundedCornerShape(6.dp))
                                .clickable(enabled = !bad) { items[idx] = item.copy(selected = !item.selected) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.selected && !bad) Glyph(GlyphKind.Check, tint = Color.White, size = 13.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(52.dp, 34.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1A1D27)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val th = item.thumb
                            if (th != null) Image(th, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth())
                            else Glyph(GlyphKind.Video, tint = Color(0x99FFFFFF), size = 16.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.info.name,
                                color = if (bad) StarColors.TextMuted else StarColors.TextPrimary,
                                fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (bad) item.info.error ?: "无法读取"
                                else "${item.info.width}×${item.info.height} · ${timeShort(item.info.duration)} · ${if (item.info.hasAudio) "有音轨" else "无音轨"}",
                                color = if (bad) StarColors.Rose else StarColors.TextMuted,
                                fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("只处理本机文件，不上传网络", color = StarColors.TextMuted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Text(
                    "取消",
                    color = StarColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(6.dp))
                val enabled = selectedCount > 0 && !loading
                Text(
                    if (loading) "读取中…" else "$confirmLabel（$selectedCount）",
                    color = if (enabled) Color.White else Color(0x99FFFFFF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (enabled) StarColors.Violet500 else Color(0xFFB8C2D9))
                        .clickable(enabled = enabled) {
                            onConfirm(items.filter { it.selected && it.info.error == null }.map { it.info.uri })
                        }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** 从系统 Uri 读一张低分辨率封面；失败返回 null，绝不阻塞导入。 */
private fun loadImportThumb(ctx: android.content.Context, uri: Uri): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, uri)
        runCatching { r.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
            ?: runCatching { r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
    } catch (_: Exception) {
        null
    } finally {
        runCatching { r.release() }
    }
}
