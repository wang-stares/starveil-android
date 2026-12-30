package cn.wangstares.starveil.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cn.wangstares.starveil.core.timelineToSource
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.render.FrameRenderer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 预览合成引擎：与导出共用 [FrameRenderer] 的几何规则，按需从源视频抽帧并合成到小尺寸位图。
 * 实时预览采用「抽帧 + 节流」策略（约 12–15 fps），导出时才逐帧精确合成。
 */
class PreviewEngine(private val videoPath: String, private val bgDir: File? = null) : AutoCloseable {
    // 素材缺失或损坏时不崩溃：拿不到 retriever 就只画背景与字幕
    private val retriever: MediaMetadataRetriever? = runCatching {
        MediaMetadataRetriever().apply { setDataSource(videoPath) }
    }.getOrNull()
    private var renderer: FrameRenderer? = null
    private var cachedProject: Project? = null
    private var cachedW = 0
    private var cachedH = 0
    private var out: Bitmap? = null
    private var lastVideoFrame: Bitmap? = null
    private var lastFrameSrcT: Double = Double.NaN
    private var closed = false

    @Synchronized
    fun render(project: Project, timelineT: Double, width: Int, height: Int): Bitmap? {
        if (closed) return null
        if (renderer == null || cachedProject != project || cachedW != width || cachedH != height) {
            renderer = FrameRenderer(project, width, height, bgDir)
            cachedProject = project
            if (cachedW != width || cachedH != height || out == null) {
                out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                // 只有输出尺寸变化时才丢弃已取的源帧；改场景/改字幕时播放头没动，不必重新向系统要帧
                lastVideoFrame = null
                lastFrameSrcT = Double.NaN
            }
            cachedW = width
            cachedH = height
        }
        val bmp = out ?: return null
        val canvas = Canvas(bmp)
        val hit = timelineToSource(project.segments, timelineT)
        if (hit == null) {
            renderer!!.render(canvas, -100.0, timelineT, null)
        } else {
            val frame = frameAt(hit.sourceT)
            renderer!!.render(canvas, hit.sourceT, timelineT, frame)
        }
        return bmp
    }

    private fun frameAt(srcT: Double): Bitmap? {
        val r = retriever ?: return lastVideoFrame
        // 同一源时间（误差 1ms 内）直接复用上一帧：暂停调滑杆、拖字幕时省掉一次耗时 seek
        if (lastVideoFrame != null && !lastFrameSrcT.isNaN() && kotlin.math.abs(srcT - lastFrameSrcT) < 0.001) {
            return lastVideoFrame
        }
        val us = (srcT.coerceAtLeast(0.0) * 1_000_000).toLong()
        val frame = runCatching { r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()
            ?: runCatching { r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
        if (frame != null) {
            lastVideoFrame = frame
            lastFrameSrcT = srcT
        }
        return frame ?: lastVideoFrame
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { retriever?.release() }
        runCatching { out?.recycle() }
        out = null
        lastVideoFrame = null
        lastFrameSrcT = Double.NaN
    }
}

/**
 * 合成预览画面：调用方负责把 Box 尺寸约束为目标画幅比例（16:9 / 9:16 / 1:1 …）。
 */
@Composable
fun PreviewFrame(project: Project, t: Double, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val videoPath = remember(project.id) { ctx.filesDir.resolve("projects/${project.id}/${project.asset.file}").absolutePath }
    val bgDir = remember(project.id) { ctx.filesDir.resolve("projects/${project.id}") }
    val engine = remember(project.id) { PreviewEngine(videoPath, bgDir) }
    DisposableEffect(engine) { onDispose { engine.close() } }

    val tNow by rememberUpdatedState(t)
    val projectNow by rememberUpdatedState(project)
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var bitmap by remember(project.id) { mutableStateOf<ImageBitmap?>(null) }
    var tick by remember(project.id) { mutableStateOf(0) }

    LaunchedEffect(engine, boxSize) {
        if (boxSize.width <= 0 || boxSize.height <= 0) return@LaunchedEffect
        val maxW = 520
        val outW = if (boxSize.width > maxW) maxW else boxSize.width.coerceAtLeast(160)
        val outH = (outW.toLong() * boxSize.height / boxSize.width).toInt().coerceIn(90, 1200)
        var lastT = Double.NaN
        var lastP: Project? = null
        while (isActive) {
            val curT = tNow
            val curP = projectNow
            if (curT != lastT || curP != lastP) {
                val bmp = withContext(Dispatchers.Default) { engine.render(curP, curT, outW, outH) }
                if (bmp != null) {
                    bitmap = bmp.asImageBitmap()
                    tick++
                    lastT = curT
                    lastP = curP
                }
            }
            delay(72)
        }
    }

    // tick 仅用于触发重组读取最新像素
    @Suppress("UNUSED_VARIABLE") val renderTick = tick
    Box(modifier.clip(RoundedCornerShape(2.dp)).background(Color.Black).onSizeChanged { boxSize = it }) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "星幕预览画面",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}