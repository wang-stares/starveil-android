package cn.wangstares.starveil.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 时间线缩略图（胶片条）：按源视频时长均匀抽 [count] 帧，逐帧发布到快照列表，
 * 时间线先出占位方块、帧解出来后再点亮，和剪映的胶片轨道一样。
 */
@Composable
fun rememberFilmstrip(videoPath: String, duration: Double, count: Int = 48): SnapshotStateList<ImageBitmap?> {
    val frames = remember(videoPath, duration, count) {
        mutableStateListOf<ImageBitmap?>().apply { repeat(count) { add(null) } }
    }
    LaunchedEffect(videoPath, duration, count) {
        if (duration <= 0.05 || count <= 0) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoPath)
                for (i in 0 until count) {
                    val srcT = (i + 0.5) / count * duration
                    val bmp = decodeScaled(retriever, srcT, 96, 96 * 2) ?: continue
                    val img = bmp.asImageBitmap()
                    withContext(Dispatchers.Main) { frames[i] = img }
                }
            } catch (_: Throwable) {
                // 视频读不出来时保持占位图，时间线依然可操作
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    return frames
}

/** 单个视频封面帧（首页工程卡片用）。 */
@Composable
fun rememberVideoCover(videoPath: String, atSec: Double = 0.0): ImageBitmap? {
    var cover by remember(videoPath, atSec) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(videoPath, atSec) {
        cover = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoPath)
                decodeScaled(retriever, atSec, 360, 240)?.asImageBitmap()
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    return cover
}

private fun decodeScaled(r: MediaMetadataRetriever, sec: Double, reqW: Int, reqH: Int): Bitmap? {
    val us = (sec.coerceAtLeast(0.0) * 1_000_000).toLong()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        val scaled = runCatching {
            r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, reqW, reqH)
        }.getOrNull()
        if (scaled != null) return scaled
    }
    val full = runCatching {
        r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }.getOrNull() ?: return null
    val aspect = full.width.toFloat() / full.height.coerceAtLeast(1)
    val outW = if (aspect >= 1f) reqW else (reqH * aspect).toInt().coerceAtLeast(32)
    val outH = if (aspect >= 1f) (reqW / aspect).toInt().coerceAtLeast(32) else reqH
    if (outW >= full.width && outH >= full.height) return full
    return runCatching { Bitmap.createScaledBitmap(full, outW, outH, true) }.getOrNull() ?: full
}
/** 纯 IO 版胶片条抽帧：供多素材时间线在后台一次返回一个素材的全部缩略图。 */
fun loadFilmstripFrames(videoPath: String, duration: Double, count: Int): List<ImageBitmap?> {
    if (duration <= 0.05 || count <= 0) return emptyList()
    val out = ArrayList<ImageBitmap?>(count)
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(videoPath)
        for (i in 0 until count) {
            val srcT = (i + 0.5) / count * duration
            val bmp = decodeScaled(retriever, srcT, 96, 192)
            out.add(bmp?.asImageBitmap())
        }
    } catch (_: Throwable) {
        while (out.size < count) out.add(null)
    } finally {
        runCatching { retriever.release() }
    }
    return out
}
