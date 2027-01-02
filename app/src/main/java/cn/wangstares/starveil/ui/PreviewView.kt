package cn.wangstares.starveil.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.os.Build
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
import cn.wangstares.starveil.core.assetAt
import cn.wangstares.starveil.core.timelineHits
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.render.ClipInput
import cn.wangstares.starveil.render.FrameRenderer
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 预览合成引擎：与导出共用 [FrameRenderer] 的几何规则，按需从各段素材抽帧并合成到小尺寸位图。
 * 与桌面 v0.18.4 / v0.21.3 同步：同一源时间不重复抽帧、只重建变化中的工程对象、
 * 多素材各用各的 retriever，并优先用 getScaledFrameAtTime 抽取预览尺寸的小帧。
 */
class PreviewEngine(private val projectDir: File, private val bgDir: File? = null) : AutoCloseable {
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    private val missing = HashSet<String>()
    private var renderer: FrameRenderer? = null
    private var cachedProject: Project? = null
    private var cachedW = 0
    private var cachedH = 0
    private var out: Bitmap? = null

    private data class Slot(val file: String = "", val srcT: Double = Double.NaN, val frame: Bitmap? = null)
    private var slot0 = Slot()
    private var slot1 = Slot()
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
                slot0 = Slot()
                slot1 = Slot()
            }
            cachedW = width
            cachedH = height
        }
        val bmp = out ?: return null
        val canvas = Canvas(bmp)
        val res = timelineHits(project.segments, timelineT)
        val tr = res.transition
        if (tr != null) {
            val prevAsset = assetAt(project, tr.prev.assetIndex)
            val nextAsset = assetAt(project, tr.next.assetIndex)
            val prevFrame = frameAt(prevAsset, tr.prev.sourceT, 0)
            val nextFrame = frameAt(nextAsset, tr.next.sourceT, 1)
            renderer!!.render(
                canvas, timelineT,
                listOf(ClipInput(tr.prev, prevFrame), ClipInput(tr.next, nextFrame)),
                tr
            )
        } else {
            val hit = res.hits.lastOrNull()
            if (hit == null) {
                renderer!!.render(canvas, timelineT, emptyList(), null)
            } else {
                val asset = assetAt(project, hit.assetIndex)
                val frame = frameAt(asset, hit.sourceT, 0)
                renderer!!.render(canvas, timelineT, listOf(ClipInput(hit, frame)), null)
            }
        }
        return bmp
    }

    private fun retrieverFor(asset: Asset): MediaMetadataRetriever? {
        if (missing.contains(asset.file)) return null
        retrievers[asset.file]?.let { return it }
        val file = File(projectDir, asset.file)
        if (!file.isFile) {
            missing.add(asset.file)
            return null
        }
        val r = runCatching { MediaMetadataRetriever().apply { setDataSource(file.absolutePath) } }.getOrNull()
        if (r == null) missing.add(asset.file) else retrievers[asset.file] = r
        return r
    }

    private fun frameAt(asset: Asset, srcT: Double, slot: Int): Bitmap? {
        val prev = if (slot == 0) slot0 else slot1
        // 同一素材、同一源时间（误差 1ms 内）直接复用：暂停调滑杆、拖字幕时省掉耗时 seek
        if (prev.file == asset.file && !prev.srcT.isNaN() && kotlin.math.abs(srcT - prev.srcT) < 0.001) return prev.frame
        val r = retrieverFor(asset) ?: return prev.frame
        val us = (srcT.coerceAtLeast(0.0) * 1_000_000).toLong()
        val sw = asset.width.coerceAtLeast(16)
        val sh = asset.height.coerceAtLeast(16)
        val k = min(1.0, 480.0 / max(sw, sh))
        val reqW = (sw * k).roundToInt().coerceAtLeast(2)
        val reqH = (sh * k).roundToInt().coerceAtLeast(2)
        val frame = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, reqW, reqH)
            } else {
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        }.getOrNull() ?: runCatching { r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
        if (frame != null) {
            val next = Slot(asset.file, srcT, frame)
            if (slot == 0) slot0 = next else slot1 = next
            return frame
        }
        return prev.frame
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        runCatching { out?.recycle() }
        out = null
        slot0 = Slot()
        slot1 = Slot()
    }
}

/**
 * 合成预览画面：调用方负责把 Box 尺寸约束为目标画幅比例（16:9 / 9:16 / 1:1 …）。
 */
@Composable
fun PreviewFrame(project: Project, t: Double, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val projectDir = remember(project.id) { ctx.filesDir.resolve("projects/${project.id}") }
    val engine = remember(project.id) { PreviewEngine(projectDir, projectDir) }
    DisposableEffect(engine) { onDispose { engine.close() } }

    val tNow by rememberUpdatedState(t)
    val projectNow by rememberUpdatedState(project)
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var bitmap by remember(project.id) { mutableStateOf<ImageBitmap?>(null) }
    var tick by remember(project.id) { mutableStateOf(0) }

    LaunchedEffect(engine, boxSize) {
        if (boxSize.width <= 0 || boxSize.height <= 0) return@LaunchedEffect
        val maxW = 480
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
            delay(33)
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
