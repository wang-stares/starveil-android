package cn.wangstares.starveil.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.core.TimelineHit
import cn.wangstares.starveil.core.TransitionState
import cn.wangstares.starveil.core.activeFrameSpans
import cn.wangstares.starveil.core.assetAt
import cn.wangstares.starveil.core.assetHasAudio
import cn.wangstares.starveil.core.buildFrameLayout
import cn.wangstares.starveil.core.canvasSize
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.FPS_MAX
import cn.wangstares.starveil.core.FPS_MIN
import cn.wangstares.starveil.core.capFpsToHardware
import cn.wangstares.starveil.core.clampFps
import cn.wangstares.starveil.core.frameHit
import cn.wangstares.starveil.core.needsOriginalAudioMix
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.model.ExportOptions
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.render.ClipInput
import cn.wangstares.starveil.render.FrameRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class ExportCancelled : Exception("已取消导出")

/** 请求 HEVC 但设备没有可用编码器时回退 H.264；单独拆出便于单测。 */
internal fun targetVideoCodec(requested: String, hevcSupported: Boolean): String =
    if (requested == "hevc" && hevcSupported) "hevc" else "h264"

internal fun videoCodecMime(codec: String): String =
    if (codec == "hevc") MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC

/**
 * 查询当前设备编码器在指定分辨率下能支持的最高帧率，并把请求帧率收拢到该上限。
 * 高刷手机屏幕可能 120/165/185/240Hz，但 H.264/HEVC 硬编在 1080P/4K 下各有自己的上限；
 * 不查询就直接把 240 写进 MediaFormat 会导致 configure 直接失败，这里改为取硬件真实可用的最高值。
 */
internal fun resolveEncoderFps(mime: String, w: Int, h: Int, requested: Int): Int {
    val req = clampFps(requested)
    return try {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val caps = list.codecInfos.asSequence()
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
            .mapNotNull { runCatching { it.getCapabilitiesForType(mime).videoCapabilities }.getOrNull() }
            .firstOrNull { runCatching { it.isSizeSupported(w, h) }.getOrDefault(false) }
            ?: return req
        val hardwareMax = runCatching {
            val range = caps.getSupportedFrameRatesFor(w, h)
            range.upper.coerceAtMost(FPS_MAX.toDouble()).toInt()
        }.getOrNull() ?: return req
        var fps = capFpsToHardware(req, hardwareMax)
        while (fps > FPS_MIN && !runCatching { caps.areSizeAndRateSupported(w, h, fps.toDouble()) }.getOrDefault(false)) {
            fps--
        }
        fps
    } catch (_: Exception) {
        req
    }
}

/**
 * Android 端导出管线：
 *   MediaMetadataRetriever 取帧 → FrameRenderer 合成 → MediaCodec(H.264 / HEVC，不支持 HEVC 自动回退) 编码
 *   → MediaMuxer 封装；音轨从原素材按时间线片段重映射时间戳直接复制（AAC 不重编码）。
 */
object Exporter {

    data class Progress(val percent: Int, val stage: String)

    data class ExportResult(
        val uri: Uri,
        val displayName: String,
        val savedToGallery: Boolean,
        val usedCodec: String = "h264",
        val codecFallback: Boolean = false,
        val fpsUsed: Int = 0,
        val fpsLimited: Boolean = false,
    )

    suspend fun export(
        context: Context,
        store: ProjectStore,
        project: Project,
        options: ExportOptions,
        onProgress: (Progress) -> Unit,
        isCancelled: () -> Boolean,
    ): ExportResult = withContext(Dispatchers.Default) {
        val assets = projectAssets(project)
        val projectDir = store.dirOf(project.id)
        for (a in assets) {
            require(File(projectDir, a.file).isFile) { "找不到工程素材文件（${a.name.ifBlank { a.file }}），可能已被移动或删除" }
        }
        require(assets.isNotEmpty()) { "工程没有可用素材" }
        val stamp = System.currentTimeMillis()
        val safeName = project.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "星幕成片" }
        if (options.format == "m4a") {
            exportAudioOnly(context, store, project, projectDir, safeName, stamp, onProgress, isCancelled)
        } else {
            exportVideo(context, store, project, projectDir, options, safeName, stamp, onProgress, isCancelled)
        }
    }

    /** 配乐，或多素材，或原声带变速 / 转场淡化 / 音量改动时，统一走混音管线生成一条完整 AAC 音轨。 */
    private fun needsMixedAudio(project: Project): Boolean {
        if (project.audioMute || !assetHasAudio(project)) return false
        return projectAssets(project).size > 1 || needsOriginalAudioMix(project)
    }

    /* ------------------------------ 仅音频 ------------------------------ */

    private fun exportAudioOnly(
        context: Context,
        store: ProjectStore,
        project: Project,
        projectDir: File,
        name: String,
        stamp: Long,
        onProgress: (Progress) -> Unit,
        isCancelled: () -> Boolean,
    ): ExportResult {
        val source = File(projectDir, project.asset.file)
        if (timelineDuration(project) <= 0.05) throw IllegalStateException("时间线为空，无法导出音频")
        if (project.music != null || needsMixedAudio(project)) {
            val musicFile = if (project.music != null) {
                store.musicFile(project) ?: throw IllegalStateException("找不到工程配乐文件，请重新选择配乐")
            } else null
            val mixed = File(context.cacheDir, "starveil_audio_$stamp.m4a")
            try {
                onProgress(Progress(5, "准备音轨"))
                AudioMixPipeline.buildMixedM4a(
                    context = context,
                    project = project,
                    assetsDir = projectDir,
                    musicFile = musicFile,
                    outM4a = mixed,
                    isCancelled = isCancelled,
                ) { stage -> onProgress(Progress(20, stage)) }
                onProgress(Progress(90, "保存到本地"))
                val displayName = "${name}_${stamp}.m4a"
                val uri = publish(context, mixed, displayName, "audio/mp4", true)
                onProgress(Progress(100, "完成"))
                return ExportResult(uri, displayName, Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            } catch (e: Exception) {
                mixed.delete()
                throw e
            }
        }
        if (project.audioMute) throw IllegalStateException("工程已静音原声，且没有配乐，请先关闭「静音原声」或添加音乐再导出音频")
        if (!project.asset.hasAudio || projectAssets(project).size > 1) throw IllegalStateException("源视频没有音轨且没有配乐，无法只导出音频")
        onProgress(Progress(5, "准备音轨"))
        val temp = File(context.cacheDir, "starveil_audio_$stamp.m4a")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val aIdx = findTrack(extractor, "audio/") ?: throw IllegalStateException("源视频没有可用的音轨")
            extractor.selectTrack(aIdx)
            val format = extractor.getTrackFormat(aIdx)
            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val track = muxer.addTrack(format)
            muxer.start()
            onProgress(Progress(30, "复制音轨"))
            writeAudio(extractor, track, muxer, project, isCancelled)
            muxer.stop()
            muxer.release(); muxer = null
            onProgress(Progress(90, "保存到本地"))
            val displayName = "${name}_${stamp}.m4a"
            val uri = publish(context, temp, displayName, "audio/mp4", true)
            onProgress(Progress(100, "完成"))
            return ExportResult(uri, displayName, Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        } catch (e: Exception) {
            runCatching { muxer?.release() }
            temp.delete()
            throw e
        } finally {
            extractor.release()
        }
    }

    /* ------------------------------ 视频 ------------------------------ */

    private fun exportVideo(
        context: Context,
        store: ProjectStore,
        project: Project,
        projectDir: File,
        options: ExportOptions,
        name: String,
        stamp: Long,
        onProgress: (Progress) -> Unit,
        isCancelled: () -> Boolean,
    ): ExportResult {
        val source = File(projectDir, project.asset.file)
        val assets = projectAssets(project)
        val total = timelineDuration(project)
        if (total <= 0.05) throw IllegalStateException("时间线为空，请先在时间线上保留至少一段画面")
        val requestedFps = clampFps(options.fps)
        val (W, H) = canvasSize(project.scene.ratio, options.height)
        val scene = project.scene
        onProgress(Progress(1, "准备画布与背景"))
        val renderer = FrameRenderer(project, W, H, File(context.filesDir, "projects/${project.id}"))
        val outBitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)
        val pixels = IntArray(W * H)

        val hevcSupported = supportsEncoder(MediaFormat.MIMETYPE_VIDEO_HEVC, W, H)
        var usedCodec = targetVideoCodec(options.codec, hevcSupported)
        var mime = videoCodecMime(usedCodec)
        val codec = try {
            MediaCodec.createEncoderByType(mime)
        } catch (e: Exception) {
            if (usedCodec == "hevc") {
                usedCodec = "h264"
                mime = videoCodecMime(usedCodec)
                MediaCodec.createEncoderByType(mime)
            } else {
                throw e
            }
        }
        val outFps = resolveEncoderFps(mime, W, H, requestedFps)
        val frameSpans = buildFrameLayout(project.segments, outFps.toDouble())
        val totalFrames: Long = frameSpans.lastOrNull()?.endF ?: 0L
        if (totalFrames <= 0) throw IllegalStateException("时间线为空，请先在时间线上保留至少一段画面")
        val temp = File(context.cacheDir, "starveil_export_$stamp.mp4")
        val bitrate = bitrateFor(W, H, outFps, options.quality, usedCodec)
        val videoFormat = MediaFormat.createVideoFormat(mime, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, outFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        }
        codec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        var muxer: MediaMuxer? = null
        var videoTrack = -1
        var audioTrack = -1
        var muxerStarted = false
        var extractor: MediaExtractor? = null
        var mixedAudioFile: File? = null
        var mixedAudioCopy = false
        val retrievers = HashMap<String, MediaMetadataRetriever>()
        val bufferInfo = MediaCodec.BufferInfo()
        var yuv: ByteArray? = null

        fun drain(endOfStream: Boolean) {
            var idleWaits = 0
            while (true) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 50_000 else 0)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!endOfStream) return
                    // 部分编码器在写入 EOS 后需要数轮排空，最多等 3 秒再判定超时
                    if (++idleWaits > 60) throw IllegalStateException("编码器输出超时")
                    continue
                }
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val m = muxer!!
                    videoTrack = m.addTrack(codec.outputFormat)
                    if (!muxerStarted) {
                        m.start()
                        muxerStarted = true
                    }
                    continue
                }
                if (outIdx >= 0) {
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) bufferInfo.size = 0
                    if (bufferInfo.size > 0 && muxerStarted) {
                        val buf = codec.getOutputBuffer(outIdx)!!
                        buf.position(bufferInfo.offset)
                        buf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer!!.writeSampleData(videoTrack, buf, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }

        try {
            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            // 音轨先登记（格式固定），最后再写入采样
            if (project.music != null || needsMixedAudio(project)) {
                // 有配乐，或原声带变速 / 转场淡化 / 音量改动，或多素材：走混音管线生成一条 AAC 临时 M4A 再复用进成片
                val musicFile = if (project.music != null) {
                    store.musicFile(project) ?: throw IllegalStateException("找不到工程配乐文件，请重新选择配乐")
                } else null
                val mixed = File(context.cacheDir, "starveil_mix_$stamp.m4a")
                mixedAudioFile = mixed
                onProgress(Progress(1, if (musicFile != null) "混合配乐" else "处理原声"))
                AudioMixPipeline.buildMixedM4a(
                    context = context,
                    project = project,
                    assetsDir = projectDir,
                    musicFile = musicFile,
                    outM4a = mixed,
                    isCancelled = isCancelled,
                ) { stage -> onProgress(Progress(1, stage)) }
                val ex = MediaExtractor()
                ex.setDataSource(mixed.absolutePath)
                val aIdx = findTrack(ex, "audio/")
                if (aIdx != null) {
                    ex.selectTrack(aIdx)
                    audioTrack = muxer.addTrack(ex.getTrackFormat(aIdx))
                    extractor = ex
                    mixedAudioCopy = true
                } else {
                    ex.release()
                    throw IllegalStateException("混音结果没有生成可用音轨")
                }
            } else {
                val hasAudio = assetHasAudio(project) && !project.audioMute
                if (hasAudio) {
                    val ex = MediaExtractor()
                    ex.setDataSource(source.absolutePath)
                    val aIdx = findTrack(ex, "audio/")
                    if (aIdx != null) {
                        ex.selectTrack(aIdx)
                        audioTrack = muxer.addTrack(ex.getTrackFormat(aIdx))
                        extractor = ex
                    } else {
                        ex.release()
                    }
                }
            }

            fun retrieverFor(assetFile: String): MediaMetadataRetriever? {
                retrievers[assetFile]?.let { return it }
                val f = File(projectDir, assetFile)
                if (!f.isFile) return null
                val r = runCatching { MediaMetadataRetriever().apply { setDataSource(f.absolutePath) } }.getOrNull() ?: return null
                retrievers[assetFile] = r
                return r
            }

            var frameIndex = 0L
            var lastPercent = -1
            fun fetchFrameAt(hit: TimelineHit): Bitmap? {
                val asset = assetAt(project, hit.assetIndex)
                val r = retrieverFor(asset.file) ?: return null
                val timeUs = (hit.sourceT.coerceAtLeast(0.0) * 1_000_000.0).toLong()
                return retrieverFrame(r, timeUs)
            }
            for (fi in 0L until totalFrames) {
                if (isCancelled()) throw ExportCancelled()
                val active = activeFrameSpans(frameSpans, fi)
                if (active.isEmpty()) continue
                val fps = outFps.toDouble()
                val timelineT = fi / fps
                val hits: List<TimelineHit> = active.map { si ->
                    frameHit(project.segments, frameSpans[si], fi, fps)
                }
                val bitmaps = ArrayList<Bitmap?>(hits.size)
                for (hit in hits) bitmaps.add(fetchFrameAt(hit))
                val clips = hits.mapIndexed { i, h -> ClipInput(h, bitmaps[i]) }
                val transition: TransitionState? = if (hits.size == 2) {
                    val nextSpan = frameSpans[active[1]]
                    if (nextSpan.tdF > 0 && fi >= nextSpan.startF && fi < nextSpan.startF + nextSpan.tdF) {
                        TransitionState(
                            prev = hits[0],
                            next = hits[1],
                            type = nextSpan.transitionType,
                            progress = (fi - nextSpan.startF).toDouble() / nextSpan.tdF.toDouble(),
                            duration = nextSpan.tdF / fps,
                        )
                    } else null
                } else null
                canvas.save()
                renderer.render(canvas, timelineT, clips, transition)
                canvas.restore()
                for (b in bitmaps) b?.recycle()
                outBitmap.getPixels(pixels, 0, W, 0, 0, W, H)

                // 送入编码器
                var queued = false
                while (!queued) {
                    if (isCancelled()) throw ExportCancelled()
                    val inIdx = codec.dequeueInputBuffer(20_000)
                    if (inIdx >= 0) {
                        val image = codec.getInputImage(inIdx)
                            ?: throw IllegalStateException("当前设备的编码器不支持逐帧写入（getInputImage 为空）")
                        yuv = fillYuv(image, pixels, W, H, yuv)
                        val ptsUs = fi * 1_000_000L / outFps
                        codec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                        queued = true
                    } else {
                        drain(false)
                    }
                }
                drain(false)
                frameIndex = fi + 1
                val percent = 2 + ((frameIndex.toDouble() / totalFrames) * 93.0).toInt()
                if (percent != lastPercent) {
                    lastPercent = percent
                    onProgress(Progress(percent.coerceIn(0, 96), "合成画面 $frameIndex / $totalFrames"))
                }
            }

            // 结束编码流
            var eosQueued = false
            while (!eosQueued) {
                val inIdx = codec.dequeueInputBuffer(20_000)
                if (inIdx >= 0) {
                    codec.queueInputBuffer(inIdx, 0, 0, totalFrames * 1_000_000L / outFps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                } else {
                    drain(false)
                }
            }
            drain(true)
            if (!muxerStarted) throw IllegalStateException("编码器没有输出可用画面")
            onProgress(Progress(96, "写入音轨"))

            // 写入音轨采样
            extractor?.let { ex ->
                if (audioTrack >= 0) {
                    if (mixedAudioCopy) {
                        copyAllSamples(ex, audioTrack, muxer!!, isCancelled)
                    } else {
                        // 注意：MediaExtractor 只有在音轨处于选中状态时 readSampleData 才能读到采样，
                        // 这里不能再 unselectTrack，否则成片会丢失整条音轨。
                        writeAudio(ex, audioTrack, muxer!!, project, isCancelled)
                    }
                }
            }

            muxer.stop()
            muxer.release(); muxer = null
            onProgress(Progress(98, "保存到相册"))
            val displayName = "${name}_${stamp}.mp4"
            val uri = publish(context, temp, displayName, "video/mp4", false)
            onProgress(Progress(100, "完成"))
            return ExportResult(
                uri = uri,
                displayName = displayName,
                savedToGallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                usedCodec = usedCodec,
                codecFallback = options.codec == "hevc" && usedCodec != "hevc",
                fpsUsed = outFps,
                fpsLimited = outFps < requestedFps,
            )
        } catch (e: Exception) {
            runCatching { muxer?.release() }
            temp.delete()
            throw e
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor?.release() }
            runCatching { mixedAudioFile?.delete() }
            retrievers.values.forEach { runCatching { it.release() } }
            retrievers.clear()
            outBitmap.recycle()
        }
    }

    /* ------------------------------ 音轨复制 ------------------------------ */

    private fun writeAudio(
        extractor: MediaExtractor,
        audioTrack: Int,
        muxer: MediaMuxer,
        project: Project,
        isCancelled: () -> Boolean,
    ) {
        val buffer = ByteBuffer.allocateDirect(max(512 * 1024, 1))
        val info = MediaCodec.BufferInfo()
        var outAccumUs = 0L
        val segs = project.segments.filter { it.end - it.start > 0.02 }
        if (segs.isEmpty()) return
        for (seg in segs) {
            if (isCancelled()) throw ExportCancelled()
            val startUs = (seg.start * 1_000_000.0).toLong()
            val endUs = (seg.end * 1_000_000.0).toLong()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var wroteAny = false
            while (true) {
                if (isCancelled()) throw ExportCancelled()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val pts = extractor.sampleTime
                if (pts >= endUs) break
                if (pts >= startUs) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = outAccumUs + (pts - startUs)
                    info.flags = 0
                    muxer.writeSampleData(audioTrack, buffer, info)
                    wroteAny = true
                }
                extractor.advance()
            }
            if (!wroteAny) {
                // 片段太短或起点在文件末尾：保持时间线推进
            }
            outAccumUs += max(0L, endUs - startUs)
        }
    }

    /** 把已经混好并排好时间戳的 AAC 音轨原样复制进最终 MP4。 */
    private fun copyAllSamples(
        extractor: MediaExtractor,
        audioTrack: Int,
        muxer: MediaMuxer,
        isCancelled: () -> Boolean,
    ) {
        val buffer = ByteBuffer.allocateDirect(512 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            if (isCancelled()) throw ExportCancelled()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = 0
            muxer.writeSampleData(audioTrack, buffer, info)
            extractor.advance()
        }
    }

    /* ------------------------------ 工具 ------------------------------ */

    private fun retrieverFrame(r: MediaMetadataRetriever, timeUs: Long): Bitmap? =
        runCatching { r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()
            ?: runCatching { r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return null
    }

    private fun supportsEncoder(mime: String, w: Int, h: Int): Boolean = runCatching {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        list.codecInfos.any { info ->
            if (!info.isEncoder) return@any false
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) return@any false
            info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) ?: false
        }
    }.getOrDefault(false)

    private fun bitrateFor(w: Int, h: Int, fps: Int, quality: Int, codec: String = "h264"): Int {
        // quality 沿用桌面端 CRF 语义：数值越小越精细
        val factor = when {
            quality <= 16 -> 2.2
            quality <= 18 -> 1.7
            quality <= 20 -> 1.35
            quality <= 23 -> 1.0
            else -> 0.7
        }
        val base = w.toLong() * h.toLong() * fps * 0.16
        val codecScale = if (codec == "hevc") 0.62 else 1.0
        return (base * factor * codecScale).toLong().coerceIn(1_200_000L, 80_000_000L).toInt()
    }

    /** RGBA → YUV420 (BT.601 limited) 并写入编码器的输入 Image。 */
    private fun fillYuv(image: Image, pixels: IntArray, w: Int, h: Int, scratch: ByteArray?): ByteArray {
        val ySize = w * h
        val uvW = (w + 1) / 2
        val uvH = (h + 1) / 2
        val uvSize = uvW * uvH
        val buf = if (scratch != null && scratch.size >= ySize + uvSize * 2) scratch else ByteArray(ySize + uvSize * 2)
        var yIdx = 0
        var uIdx = ySize
        var vIdx = ySize + uvSize
        for (row in 0 until uvH) {
            val y0 = row * 2
            val y1 = minOf(y0 + 1, h - 1)
            for (col in 0 until uvW) {
                val x0 = col * 2
                val x1 = minOf(x0 + 1, w - 1)
                val p00 = pixels[y0 * w + x0]
                val p01 = pixels[y0 * w + x1]
                val p10 = pixels[y1 * w + x0]
                val p11 = pixels[y1 * w + x1]
                buf[yIdx++] = luma(p00)
                if (x1 != x0) buf[yIdx++] = luma(p01)
                if (y1 != y0) {
                    buf[yIdx++] = luma(p10)
                    if (x1 != x0) buf[yIdx++] = luma(p11)
                }
                val r = (((p00 shr 16) and 0xFF) + ((p01 shr 16) and 0xFF) + ((p10 shr 16) and 0xFF) + ((p11 shr 16) and 0xFF)) / 4
                val g = (((p00 shr 8) and 0xFF) + ((p01 shr 8) and 0xFF) + ((p10 shr 8) and 0xFF) + ((p11 shr 8) and 0xFF)) / 4
                val b = ((p00 and 0xFF) + (p01 and 0xFF) + (p10 and 0xFF) + (p11 and 0xFF)) / 4
                buf[uIdx++] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                buf[vIdx++] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
            }
        }
        val planes = image.planes
        val yPlane = planes[0]
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val yW = minOf(w, image.width)
        val yH = minOf(h, image.height)
        for (row in 0 until yH) {
            var off = row * yRowStride
            val base = row * w
            for (col in 0 until yW) {
                yBuf.put(off, buf[base + col])
                off += yPixStride
            }
        }
        val cw = minOf(uvW, (image.width + 1) / 2)
        val ch = minOf(uvH, (image.height + 1) / 2)
        if (planes.size >= 3) {
            // I420 / YV12 等平面布局：U、V 各占一个平面
            val uPlane = planes[1]
            val vPlane = planes[2]
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer
            for (row in 0 until ch) {
                var uOff = row * uPlane.rowStride
                var vOff = row * vPlane.rowStride
                val uBase = ySize + row * uvW
                val vBase = ySize + uvSize + row * uvW
                for (col in 0 until cw) {
                    uBuf.put(uOff, buf[uBase + col])
                    vBuf.put(vOff, buf[vBase + col])
                    uOff += uPlane.pixelStride
                    vOff += vPlane.pixelStride
                }
            }
        } else {
            // NV12 / NV21 等半平面布局：只有 2 个平面，UV 交错存放。
            // 很多机型的 COLOR_FormatYUV420Flexible 输入 Image 就是这种两平面格式，
            // 直接取 planes[2] 会抛 ArrayIndexOutOfBoundsException 导致导出失败。
            val uvPlane = planes[1]
            val uvBuf = uvPlane.buffer
            val ps = uvPlane.pixelStride
            val uvRowStride = uvPlane.rowStride
            if (ps >= 2) {
                for (row in 0 until ch) {
                    var off = row * uvRowStride
                    val uBase = ySize + row * uvW
                    val vBase = ySize + uvSize + row * uvW
                    for (col in 0 until cw) {
                        uvBuf.put(off, buf[uBase + col])
                        uvBuf.put(off + 1, buf[vBase + col])
                        off += ps
                    }
                }
            } else {
                // 罕见的单字节步长两平面格式：只能写 U，V 保持 0 会导致偏绿，做降级保护避免崩溃
                for (row in 0 until ch) {
                    var off = row * uvRowStride
                    val uBase = ySize + row * uvW
                    for (col in 0 until cw) {
                        uvBuf.put(off, buf[uBase + col])
                        off += ps
                    }
                }
            }
        }
        return buf
    }

    private fun luma(p: Int): Byte {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
        return y.coerceIn(0, 255).toByte()
    }

    /** 把临时文件发布到系统相册（Android 10+ 用 MediaStore；更低版本存到应用专属目录）。 */
    private fun publish(context: Context, temp: File, displayName: String, mime: String, isAudio: Boolean): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val relPath = if (isAudio) "${Environment.DIRECTORY_MUSIC}/StarVeil" else "${Environment.DIRECTORY_MOVIES}/StarVeil"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: throw IllegalStateException("无法创建媒体库条目")
            try {
                resolver.openOutputStream(uri)?.use { out -> temp.inputStream().use { it.copyTo(out, 1 shl 20) } }
                    ?: throw IllegalStateException("无法写入媒体库")
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } finally {
                temp.delete()
            }
            return uri
        }
        val dir = File(context.getExternalFilesDir(if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES), "StarVeil").apply { mkdirs() }
        val dst = File(dir, displayName)
        temp.copyTo(dst, overwrite = true)
        temp.delete()
        return Uri.fromFile(dst)
    }
}