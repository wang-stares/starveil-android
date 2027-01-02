package cn.wangstares.starveil.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.core.assetHasAudio
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.core.canvasSize
import cn.wangstares.starveil.core.fpsFromAsset
import cn.wangstares.starveil.export.ExportCancelled
import cn.wangstares.starveil.export.Exporter
import cn.wangstares.starveil.model.ExportOptions
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.FpsPicker
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun ExportDialog(project: Project, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val store = (ctx.applicationContext as StarVeilApplication).store
    val scope = rememberCoroutineScope()
    val handler = remember { Handler(Looper.getMainLooper()) }

    val audioReady = (assetHasAudio(project) && !project.audioMute) || project.music != null
    var format by remember { mutableStateOf("mp4") }
    var codec by remember { mutableStateOf("h264") }
    var height by remember { mutableStateOf(1080) }
    var fps by remember { mutableStateOf(fpsFromAsset(project.asset.fps)) }
    var quality by remember { mutableStateOf(20) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(Exporter.Progress(0, "")) }
    var result by remember { mutableStateOf<Exporter.ExportResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancelFlag = remember { AtomicBoolean(false) }

    // 导出期间保持屏幕常亮，避免长视频导出到一半息屏被系统冻结
    val hostActivity = remember(ctx) { ctx.findActivity() }
    DisposableEffect(exporting) {
        val win = hostActivity?.window
        if (exporting) win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (exporting) win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    fun startExport() {
        if (exporting) return
        if (format == "m4a" && !audioReady) {
            error = "工程没有可用音轨，请先关闭「静音原声」或添加配乐再导出 M4A"
            return
        }
        cancelFlag.set(false)
        exporting = true
        error = null
        result = null
        progress = Exporter.Progress(0, "准备导出")
        scope.launch {
            try {
                val res = Exporter.export(
                    context = ctx.applicationContext,
                    store = store,
                    project = project,
                    options = ExportOptions(format = format, codec = codec, fps = fps, height = height, quality = quality),
                    onProgress = { p -> handler.post { if (exporting) progress = p } },
                    isCancelled = { cancelFlag.get() },
                )
                result = res
                exporting = false
            } catch (_: ExportCancelled) {
                exporting = false
                progress = Exporter.Progress(0, "")
            } catch (e: Exception) {
                exporting = false
                error = e.message ?: "导出失败，请重试"
            }
        }
    }

    fun share(res: Exporter.ExportResult) {
        val audio = res.displayName.endsWith(".m4a")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (audio) "audio/mp4" else "video/mp4"
            putExtra(Intent.EXTRA_STREAM, res.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { ctx.startActivity(Intent.createChooser(intent, "分享星幕成片")) }
    }

    Dialog(
        onDismissRequest = { if (!exporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(StarColors.Elevated)
                    .border(1.dp, StarColors.LineStrong, RoundedCornerShape(26.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Export, tint = StarColors.Violet300, size = 20.dp) }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("导出成片", color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(project.name, color = StarColors.TextMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    if (!exporting) {
                        IconCircleButton(onClick = onDismiss, size = 34.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
                            Glyph(GlyphKind.Close, tint = StarColors.TextSecondary, size = 16.dp)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))

                val res = result
                when {
                    res != null -> {
                        // ---------------- 导出完成 ----------------
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(64.dp).clip(RoundedCornerShape(50)).background(Color(0x1F0C7A48)),
                                contentAlignment = Alignment.Center,
                            ) { Glyph(GlyphKind.Check, tint = StarColors.Mint, size = 30.dp) }
                            Spacer(Modifier.height(14.dp))
                            Text("导出完成", color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(res.displayName, color = StarColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (res.savedToGallery) {
                                    "已保存到相册「${if (res.displayName.endsWith(".m4a")) "Music" else "Movies"}/StarVeil」"
                                } else {
                                    "已保存到应用专属目录 Movies/StarVeil"
                                },
                                color = StarColors.TextMuted, fontSize = 12.sp,
                            )
                            if (!res.displayName.endsWith(".m4a")) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "视频编码 ${if (res.usedCodec == "hevc") "H.265 (HEVC)" else "H.264"} · ${if (res.fpsUsed > 0) "${res.fpsUsed} fps" else "帧率保持"}",
                                    color = StarColors.Violet300, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                                )
                                if (res.fpsLimited) {
                                    Text(
                                        "此设备编码器最高支持 ${res.fpsUsed} fps，已按 ${res.fpsUsed} fps 导出。",
                                        color = StarColors.Amber, fontSize = 11.sp, lineHeight = 16.sp,
                                    )
                                }
                                if (res.codecFallback) {
                                    Text(
                                        "此设备没有可用的 HEVC 编码器，已自动改用 H.264 导出。",
                                        color = StarColors.Amber, fontSize = 11.sp, lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostButton("分享成片", onClick = { share(res) }, modifier = Modifier.weight(1f), height = 50.dp, contentColor = StarColors.Violet300)
                            GradientButton("完成", onClick = onDismiss, modifier = Modifier.weight(1f), height = 50.dp)
                        }
                    }
                    exporting -> {
                        // ---------------- 导出中 ----------------
                        Column(Modifier.fillMaxWidth()) {
                            Text(progress.stage.ifBlank { "正在合成画面" }, color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("逐帧合成中，导出期间请保持星幕在前台", color = StarColors.TextMuted, fontSize = 12.sp)
                            Spacer(Modifier.height(16.dp))
                            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(50)).background(StarColors.Hover)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth((progress.percent.coerceIn(0, 100) / 100f).coerceAtLeast(0.02f))
                                        .height(9.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Brush.horizontalGradient(listOf(StarColors.Violet300, StarColors.Violet500, StarColors.Aurora)))
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth()) {
                                Text("${progress.percent.coerceIn(0, 100)}%", color = StarColors.Violet300, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            }
                            Spacer(Modifier.height(18.dp))
                            GhostButton(
                                "取消导出",
                                onClick = {
                                    cancelFlag.set(true)
                                    progress = progress.copy(stage = "正在取消…")
                                },
                                modifier = Modifier.fillMaxWidth(),
                                height = 48.dp,
                                contentColor = StarColors.Rose,
                            )
                        }
                    }
                    else -> {
                        // ---------------- 选项 ----------------
                        SectionLabel("输出格式")
                        Spacer(Modifier.height(8.dp))
                        Segmented(listOf("mp4" to "MP4 视频", "m4a" to "M4A 音频"), format, { format = it }, Modifier.fillMaxWidth())

                        if (format == "mp4") {
                            Spacer(Modifier.height(16.dp))
                            SectionLabel("分辨率")
                            Spacer(Modifier.height(8.dp))
                            Segmented(listOf("720" to "720P", "1080" to "1080P", "2160" to "2160P"), height.toString(), { height = it.toInt() }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(16.dp))
                            FpsPicker(fps = fps, onChange = { fps = it }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(16.dp))
                            SectionLabel("视频编码")
                            Spacer(Modifier.height(8.dp))
                            Segmented(
                                listOf("h264" to "H.264 通用", "hevc" to "HEVC 更小"),
                                codec,
                                { codec = it },
                                Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "HEVC（H.265）体积更小；旧设备或没有 HEVC 编码器时会自动回退到 H.264。",
                                color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                            )
                            Spacer(Modifier.height(16.dp))
                            SectionLabel("画质")
                            Spacer(Modifier.height(8.dp))
                            Segmented(listOf("16" to "原画", "20" to "精致", "23" to "标准", "26" to "轻量"), quality.toString(), { quality = it.toInt() }, Modifier.fillMaxWidth())
                        }

                        Spacer(Modifier.height(16.dp))
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFF6F8FB)).border(1.dp, StarColors.Line, RoundedCornerShape(14.dp)).padding(13.dp)
                        ) {
                            if (format == "mp4") {
                                val (cw, ch) = canvasSize(project.scene.ratio, height)
                                val audio = when {
                                    project.music != null && (project.audioMute || !assetHasAudio(project)) -> " · AAC 配乐"
                                    project.music != null -> " · AAC 原声 + 配乐"
                                    project.audioMute && assetHasAudio(project) -> " · 原声已静音"
                                    assetHasAudio(project) -> " · AAC 原声"
                                    else -> " · 无音轨"
                                }
                                val codecName = if (codec == "hevc") " · HEVC" else " · H.264"
                                Text("输出画幅 $cw×$ch · $fps fps$codecName$audio", color = StarColors.Violet300, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    "画布比例 ${project.scene.ratio}、场景与字幕样式沿用当前工程。长视频或高分辨率导出耗时较久。",
                                    color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                                )
                            } else {
                                Text("仅导出声音轨（AAC）", color = StarColors.Violet300, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    when {
                                        !audioReady -> "当前工程没有可用音轨：原声已静音或素材本身无声，也没有配乐。请先关闭静音原声或添加音乐再试。"
                                        project.music != null -> "把原声（静音时不包含）与配乐自动循环、裁到成片时长后混合，导出 AAC 192 kbps 的 M4A 文件。"
                                        assetHasAudio(project) -> "保留原声与讲解，按剪辑片段裁切，可直接作为播客或配乐素材。"
                                        else -> "这个工程录制时没有开启麦克风，原视频也没有音轨，无法导出 M4A。"
                                    },
                                    color = if (audioReady) StarColors.TextMuted else StarColors.Amber,
                                    fontSize = 11.5.sp, lineHeight = 17.sp,
                                )
                            }
                        }

                        if (error != null) {
                            Spacer(Modifier.height(12.dp))
                            Text("⚠ $error", color = StarColors.Rose, fontSize = 12.5.sp, lineHeight = 18.sp)
                        }

                        Spacer(Modifier.height(18.dp))
                        val canExport = !(format == "m4a" && !audioReady)
                        GradientButton(
                            text = if (format == "m4a") "导出 M4A 音频" else "开始导出",
                            onClick = { startExport() },
                            enabled = canExport,
                            height = 54.dp,
                            modifier = Modifier.fillMaxWidth(),
                            leading = { Glyph(GlyphKind.Export, tint = Color.White, size = 18.dp) },
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "全部合成在本机完成，不上传云端。成片保存到相册 Movies/StarVeil（音频为 Music/StarVeil），可直接分享。",
                            color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
