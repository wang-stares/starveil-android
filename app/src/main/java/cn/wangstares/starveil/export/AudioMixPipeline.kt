package cn.wangstares.starveil.export

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import cn.wangstares.starveil.core.MIX_BYTES_PER_FRAME
import cn.wangstares.starveil.core.MIX_CHANNELS
import cn.wangstares.starveil.core.MIX_SAMPLE_RATE
import cn.wangstares.starveil.core.buildTimelineLayout
import cn.wangstares.starveil.core.effectiveTransitionDuration
import cn.wangstares.starveil.core.mixFrameCount
import cn.wangstares.starveil.core.mixSample
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.timelineDuration
import cn.wangstares.starveil.model.Project
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Android 配乐混音管线：
 *   原声（按时间线片段重排）与配乐（自动循环）解码为 44.1kHz 立体声 PCM
 *   → [mixSample] 逐帧叠加并限幅 → MediaCodec AAC-LC 编码 → 封装为临时 M4A。
 * 导出 MP4 时再把这条混好的 AAC 音轨复用到最终视频里。
 */
object AudioMixPipeline {

    private data class StandardPcm(val file: File, val frames: Long)
    private data class NativeInfo(val file: File, val sampleRate: Int, val channels: Int, val totalFrames: Long)

    /**
     * 把工程原声（可选配乐）按时间线混成临时 M4A。
     * 支持片段变速保音高（WSOLA）、转场重叠交叉淡化、原声音量 0–200%、配乐循环与淡入淡出。
     * @param assetsDir 工程目录（里面按 asset.file 放各段视频素材，可有多段）
     * @param musicFile 工程目录里的配乐文件；没有配乐时传 null
     */
    fun buildMixedM4a(
        context: Context,
        project: Project,
        assetsDir: File,
        musicFile: File?,
        outM4a: File,
        isCancelled: () -> Boolean,
        onStage: (String) -> Unit = {},
    ) {
        val totalFrames = mixFrameCount(timelineDuration(project))
        if (totalFrames <= 0L) throw IllegalStateException("时间线为空，无法导出音频")
        val workDir = File(context.cacheDir, "starveil_mix_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val origByAsset = HashMap<Int, StandardPcm>()
            if (!project.audioMute) {
                val assets = projectAssets(project)
                val withAudio = assets.withIndex().filter { it.value.hasAudio }
                for ((i, iv) in withAudio.withIndex()) {
                    val assetIndex = iv.index
                    val asset = iv.value
                    val src = File(assetsDir, asset.file)
                    if (!src.isFile) continue
                    onStage(if (withAudio.size > 1) "解码原声 ${i + 1}/${withAudio.size}" else "解码原声")
                    val pcm = decodeToStandardPcm(src, workDir, "orig$assetIndex", isCancelled) ?: continue
                    if (pcm.frames > 0L) origByAsset[assetIndex] = pcm
                }
            }
            var musicPcm: StandardPcm? = null
            if (musicFile != null) {
                if (!musicFile.isFile) throw IllegalStateException("找不到工程配乐文件，请重新选择配乐")
                onStage("解码配乐")
                musicPcm = decodeToStandardPcm(musicFile, workDir, "music", isCancelled)
                    ?: throw IllegalStateException("配乐文件没有可用的音轨")
                if (musicPcm.frames <= 0L) throw IllegalStateException("配乐文件时长无效，请换一首音乐")
            }
            if (origByAsset.isEmpty() && musicPcm == null) {
                throw IllegalStateException("工程没有可用的音轨（原声静音或无音轨，且没有配乐）")
            }

            val mixedPcm = File(workDir, "mixed.pcm")
            onStage("混合音轨")
            buildMixPcm(project, origByAsset, musicPcm, totalFrames, workDir, mixedPcm, isCancelled)

            onStage("编码 AAC 音轨")
            encodePcmToM4a(mixedPcm, totalFrames, outM4a, isCancelled)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /* ------------------------------ 解码为统一 PCM ------------------------------ */

    private fun decodeToStandardPcm(input: File, workDir: File, tag: String, isCancelled: () -> Boolean): StandardPcm? {
        val native = File(workDir, "$tag.native.pcm")
        val info = decodeNative(input, native, isCancelled) ?: return null
        if (info.totalFrames <= 0L) return StandardPcm(File(workDir, "$tag.std.pcm"), 0L)
        val standard = File(workDir, "$tag.std.pcm")
        val frames = convertToStandard(info, standard, isCancelled)
        native.delete()
        return StandardPcm(standard, frames)
    }

    /** 用 MediaExtractor + MediaCodec 把第一条音轨解成 16-bit 小端原生 PCM。 */
    private fun decodeNative(input: File, outFile: File, isCancelled: () -> Boolean): NativeInfo? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(input.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val srcCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var outRate = srcRate
            var outCh = srcCh
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var idle = 0
            val out = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
            val bb = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)
            fun flushOut() {
                if (bb.position() > 0) {
                    out.write(bb.array(), 0, bb.position())
                    bb.clear()
                }
            }
            fun writeShort(v: Short) {
                if (bb.remaining() < 2) flushOut()
                bb.putShort(v)
            }
            try {
                while (!outputEos) {
                    if (isCancelled()) throw ExportCancelled()
                    if (!inputEos) {
                        val inIdx = decoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                                idle = 0
                            }
                        }
                    }
                    val outIdx = decoder.dequeueOutputBuffer(info, 10_000)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = decoder.outputFormat
                        outRate = formatInt(of, MediaFormat.KEY_SAMPLE_RATE, srcRate)
                        outCh = formatInt(of, MediaFormat.KEY_CHANNEL_COUNT, srcCh)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            encoding = formatInt(of, MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        }
                        idle = 0
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (inputEos && ++idle > 500) throw IllegalStateException("解码音轨超时")
                    } else if (outIdx >= 0) {
                        idle = 0
                        if (info.size > 0) {
                            val ob = decoder.getOutputBuffer(outIdx)
                            if (ob != null) {
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                val slice = ob.slice().order(ByteOrder.LITTLE_ENDIAN)
                                if (encoding == AudioFormat.ENCODING_PCM_FLOAT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                    val fb = slice.asFloatBuffer()
                                    while (fb.hasRemaining()) {
                                        writeShort((fb.get().coerceIn(-1f, 1f) * 32767f).roundToInt().toShort())
                                    }
                                } else {
                                    val sb = slice.asShortBuffer()
                                    while (sb.hasRemaining()) writeShort(sb.get())
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                    }
                }
            } finally {
                flushOut()
                out.close()
            }
            val bytes = outFile.length()
            val frameBytes = 2 * outCh.coerceAtLeast(1)
            val frames = bytes / frameBytes
            return NativeInfo(outFile, outRate.coerceAtLeast(1), outCh.coerceAtLeast(1), frames)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 把原生 PCM 线性重采样成 44.1kHz 双声道 16-bit PCM，返回输出帧数。 */
    private fun convertToStandard(info: NativeInfo, outFile: File, isCancelled: () -> Boolean): Long {
        val srcRate = info.sampleRate
        val ch = info.channels
        val totalFrames = info.totalFrames
        if (srcRate <= 0 || totalFrames <= 0L) return 0L
        val frameBytes = 2 * ch
        val outFrames = (totalFrames.toDouble() * MIX_SAMPLE_RATE / srcRate).roundToLong().coerceAtLeast(0L)
        if (outFrames <= 0L) return 0L
        val input = BufferedInputStream(FileInputStream(info.file), 1 shl 16)
        val output = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
        val raw = ByteArray(frameBytes)
        val a = ShortArray(2)
        val b = ShortArray(2)
        fun readExact(): Int {
            var off = 0
            while (off < frameBytes) {
                val n = input.read(raw, off, frameBytes - off)
                if (n < 0) break
                off += n
            }
            return off
        }
        fun readFrame(dst: ShortArray): Boolean {
            if (readExact() < frameBytes) return false
            dst[0] = ((raw[0].toInt() and 0xFF) or (raw[1].toInt() shl 8)).toShort()
            dst[1] = if (ch == 1) dst[0] else ((raw[2].toInt() and 0xFF) or (raw[3].toInt() shl 8)).toShort()
            return true
        }
        val outBB = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
        fun flushOut() {
            if (outBB.position() > 0) {
                output.write(outBB.array(), 0, outBB.position())
                outBB.clear()
            }
        }
        try {
            if (!readFrame(a)) return 0L
            if (!readFrame(b)) { b[0] = a[0]; b[1] = a[1] }
            var loadedA = 0L
            val step = srcRate.toDouble() / MIX_SAMPLE_RATE.toDouble()
            var pos = 0.0
            for (n in 0L until outFrames) {
                if ((n and 0x1FFF) == 0L && isCancelled()) throw ExportCancelled()
                val idx0 = floor(pos).toLong().coerceAtMost(totalFrames - 1)
                while (loadedA < idx0) {
                    a[0] = b[0]; a[1] = b[1]
                    loadedA++
                    if (loadedA >= totalFrames - 1) {
                        b[0] = a[0]; b[1] = a[1]
                    } else if (!readFrame(b)) {
                        b[0] = a[0]; b[1] = a[1]
                    }
                }
                val frac = (pos - idx0).coerceIn(0.0, 1.0)
                val l = a[0] * (1.0 - frac) + b[0] * frac
                val r = a[1] * (1.0 - frac) + b[1] * frac
                if (outBB.remaining() < 4) flushOut()
                outBB.putShort(l.roundToInt().coerceIn(-32768, 32767).toShort())
                outBB.putShort(r.roundToInt().coerceIn(-32768, 32767).toShort())
                pos += step
            }
            flushOut()
        } finally {
            output.close()
            input.close()
        }
        return outFrames
    }

    /* ------------------------------ 混合与编码 ------------------------------ */

    private class PcmSequential(val file: File, val totalFrames: Long) : AutoCloseable {
        private var input = BufferedInputStream(FileInputStream(file), 1 shl 16)
        private val raw = ByteArray(4)
        var pos: Long = 0L
            private set

        fun seek(frame: Long) {
            if (frame == pos) return
            runCatching { input.close() }
            input = BufferedInputStream(FileInputStream(file), 1 shl 16)
            var remaining = frame * 4L
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped <= 0) break
                remaining -= skipped
            }
            pos = frame
        }

        fun rewind() = seek(0L)

        fun nextFrame(out: ShortArray): Boolean {
            if (pos >= totalFrames) return false
            var off = 0
            while (off < 4) {
                val n = input.read(raw, off, 4 - off)
                if (n < 0) return false
                off += n
            }
            out[0] = ((raw[0].toInt() and 0xFF) or (raw[1].toInt() shl 8)).toShort()
            out[1] = ((raw[2].toInt() and 0xFF) or (raw[3].toInt() shl 8)).toShort()
            pos++
            return true
        }

        override fun close() {
            runCatching { input.close() }
        }
    }

    private data class SpanPcm(
        val index: Int,
        val startFrame: Long,
        val endFrame: Long,
        val frames: Long,
        val file: File,
    )

    private fun segmentEnvelope(
        frame: Long,
        outFrames: Long,
        fadeInFrames: Long,
        fadeOutFrames: Long,
        gain: Double,
    ): Double {
        var e = gain
        if (fadeInFrames > 0L && frame < fadeInFrames) e *= frame.toDouble() / fadeInFrames.toDouble()
        if (fadeOutFrames > 0L && frame >= outFrames - fadeOutFrames) {
            val remain = (outFrames - 1L - frame).coerceAtLeast(0L)
            e *= (remain.toDouble() / fadeOutFrames.toDouble()).coerceIn(0.0, 1.0)
        }
        return e.coerceAtLeast(0.0)
    }

    /** 为每个片段生成经过变速（可选 WSOLA）、原声音量与转场淡入淡出的 PCM 片段文件。 */
    private fun buildOriginalSpans(
        project: Project,
        origByAsset: Map<Int, StandardPcm>,
        workDir: File,
        isCancelled: () -> Boolean,
    ): List<SpanPcm> {
        val layout = buildTimelineLayout(project.segments)
        val gain = (project.originalVolume.coerceIn(0.0, 200.0)) / 100.0
        val result = ArrayList<SpanPcm>(layout.spans.size)
        val readers = HashMap<Int, PcmSequential>()
        fun readerFor(idx: Int): PcmSequential? {
            val pcm = origByAsset[idx] ?: return null
            return readers.getOrPut(idx) { PcmSequential(pcm.file, pcm.frames) }
        }
        val pair = ShortArray(2)
        try {
            for ((i, sp) in layout.spans.withIndex()) {
                if (isCancelled()) throw ExportCancelled()
                val seg = project.segments[sp.index]
                val reader = readerFor(seg.assetIndex) ?: continue
                val outFrames = (sp.duration * MIX_SAMPLE_RATE).roundToLong().coerceAtLeast(0L)
                if (outFrames <= 0L) continue
                val startFrame = (sp.start * MIX_SAMPLE_RATE).roundToLong().coerceAtLeast(0L)
                val fadeIn = if (sp.transitionDuration > 1e-6) {
                    min((sp.transitionDuration * MIX_SAMPLE_RATE).roundToLong(), outFrames / 2L)
                } else 0L
                val nextTd = if (i + 1 < project.segments.size) effectiveTransitionDuration(project.segments, i + 1) else 0.0
                val fadeOut = if (nextTd > 1e-6) {
                    min((nextTd * MIX_SAMPLE_RATE).roundToLong(), outFrames / 2L)
                } else 0L
                val srcStart = (seg.start.coerceAtLeast(0.0) * MIX_SAMPLE_RATE).roundToLong()
                val srcLen = ((seg.end - seg.start).coerceAtLeast(0.0) * MIX_SAMPLE_RATE).roundToLong()
                val file = File(workDir, "seg_${sp.index}.pcm")
                if (abs(sp.speed - 1.0) < 1e-6) {
                    writeDirectSegment(reader, pair, srcStart, outFrames, file, gain, fadeIn, fadeOut, isCancelled)
                } else {
                    val frames = srcLen.coerceAtMost(Int.MAX_VALUE.toLong() / 2L).toInt()
                    val input = ShortArray(frames * 2)
                    reader.seek(srcStart)
                    var loaded = 0
                    while (loaded < frames && reader.nextFrame(pair)) {
                        input[loaded * 2] = pair[0]
                        input[loaded * 2 + 1] = pair[1]
                        loaded++
                    }
                    writeStretchedSegment(input, loaded, outFrames, sp.speed, file, gain, fadeIn, fadeOut, isCancelled)
                }
                result.add(SpanPcm(sp.index, startFrame, startFrame + outFrames, outFrames, file))
            }
        } finally {
            readers.values.forEach { runCatching { it.close() } }
        }
        return result
    }

    private fun writeDirectSegment(
        reader: PcmSequential,
        pair: ShortArray,
        srcStartFrame: Long,
        outFrames: Long,
        outFile: File,
        gain: Double,
        fadeIn: Long,
        fadeOut: Long,
        isCancelled: () -> Boolean,
    ) {
        reader.seek(srcStartFrame)
        val out = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
        val bb = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
        fun flush() {
            if (bb.position() > 0) {
                out.write(bb.array(), 0, bb.position())
                bb.clear()
            }
        }
        try {
            for (k in 0L until outFrames) {
                if ((k and 0x3FFF) == 0L && isCancelled()) throw ExportCancelled()
                val ok = reader.nextFrame(pair)
                val env = segmentEnvelope(k, outFrames, fadeIn, fadeOut, gain)
                val l = if (ok) (pair[0] * env).roundToInt().coerceIn(-32768, 32767) else 0
                val r = if (ok) (pair[1] * env).roundToInt().coerceIn(-32768, 32767) else 0
                if (bb.remaining() < 4) flush()
                bb.putShort(l.toShort())
                bb.putShort(r.toShort())
            }
            flush()
        } finally {
            out.close()
        }
    }

    /**
     * 流式 WSOLA 变速：保持音高（不改变频谱），输出帧数约为输入帧数 / speed。
     * 输入为 44.1kHz 双声道 16-bit 交错 PCM；输出应用原声增益与转场淡入淡出。
     */
    private fun writeStretchedSegment(
        input: ShortArray,
        srcFrames: Int,
        outFrames: Long,
        speed: Double,
        outFile: File,
        gain: Double,
        fadeIn: Long,
        fadeOut: Long,
        isCancelled: () -> Boolean,
    ) {
        val out = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
        val bb = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
        fun flush() {
            if (bb.position() > 0) {
                out.write(bb.array(), 0, bb.position())
                bb.clear()
            }
        }
        if (srcFrames <= 0 || outFrames <= 0L) {
            // 源片段没有采样：写静音保持时间线长度
            for (k in 0L until outFrames) {
                if (bb.remaining() < 4) flush()
                bb.putShort(0); bb.putShort(0)
            }
            flush(); out.close()
            return
        }
        val n = 1024
        val hs = 512
        val search = 256
        val hann = FloatArray(n) { 0.5f * (1f - cos(2.0 * PI * it / n).toFloat()) }
        val tailL = FloatArray(hs)
        val tailR = FloatArray(hs)
        val bufL = FloatArray(n)
        val bufR = FloatArray(n)
        val maxStart = max(0, srcFrames - n)
        val spd = if (speed.isFinite()) speed.coerceIn(0.25, 4.0) else 1.0
        val hopIn = (hs * spd).roundToInt()
        var prevCand = 0
        var written = 0L
        var block = 0L
        try {
            while (written < outFrames) {
                if ((block and 0xFF) == 0L && isCancelled()) throw ExportCancelled()
                val ideal = if (block == 0L) 0 else (block * hs * spd).roundToInt()
                var cand = ideal.coerceIn(0, maxStart)
                if (block > 0L && srcFrames >= n) {
                    val naturalStart = prevCand + hopIn
                    if (naturalStart in 0..maxStart) {
                        var bestScore = Double.NEGATIVE_INFINITY
                        var bestCand = cand
                        val lo = max(0, ideal - search)
                        val hi = min(maxStart, ideal + search)
                        var c = lo
                        while (c <= hi) {
                            var score = 0.0
                            var k = 0
                            while (k < hs) {
                                val ai = (c + k) * 2
                                val bi = (naturalStart + k) * 2
                                score += input[ai].toDouble() * input[bi].toDouble() +
                                    input[ai + 1].toDouble() * input[bi + 1].toDouble()
                                k += 2
                            }
                            // 轻微偏向理想位置，避免安静段随机跳动
                            score -= abs(c - ideal) * 0.01
                            if (score > bestScore) {
                                bestScore = score
                                bestCand = c
                            }
                            c += 2
                        }
                        cand = bestCand
                    }
                }
                prevCand = cand
                for (k in 0 until hs) {
                    bufL[k] = tailL[k]
                    bufR[k] = tailR[k]
                    bufL[hs + k] = 0f
                    bufR[hs + k] = 0f
                }
                for (k in 0 until n) {
                    val idx = cand + k
                    if (idx in 0 until srcFrames) {
                        val w = hann[k]
                        bufL[k] += input[idx * 2] * w
                        bufR[k] += input[idx * 2 + 1] * w
                    }
                }
                val count = min(hs.toLong(), outFrames - written).toInt()
                for (k in 0 until count) {
                    val frame = written + k
                    val env = segmentEnvelope(frame, outFrames, fadeIn, fadeOut, gain)
                    val l = (bufL[k] * env).roundToInt().coerceIn(-32768, 32767)
                    val r = (bufR[k] * env).roundToInt().coerceIn(-32768, 32767)
                    if (bb.remaining() < 4) flush()
                    bb.putShort(l.toShort())
                    bb.putShort(r.toShort())
                }
                for (k in 0 until hs) {
                    tailL[k] = bufL[hs + k]
                    tailR[k] = bufR[hs + k]
                }
                written += count
                block++
            }
            flush()
        } finally {
            out.close()
        }
    }

    private fun buildMixPcm(
        project: Project,
        origByAsset: Map<Int, StandardPcm>,
        music: StandardPcm?,
        totalFrames: Long,
        workDir: File,
        outFile: File,
        isCancelled: () -> Boolean,
    ) {
        val useOrig = !project.audioMute && origByAsset.values.any { it.frames > 0L }
        val useMusic = music != null && music.frames > 0L
        val musicVol = project.music?.volume ?: 80.0
        val musicFadeIn = ((project.music?.fadeIn ?: 0.0).coerceAtLeast(0.0) * MIX_SAMPLE_RATE).roundToLong()
        val musicFadeOut = ((project.music?.fadeOut ?: 0.0).coerceAtLeast(0.0) * MIX_SAMPLE_RATE).roundToLong()
        val spans = if (useOrig) buildOriginalSpans(project, origByAsset, workDir, isCancelled) else emptyList()
        val musicSrc = if (useMusic) PcmSequential(music!!.file, music.frames) else null
        val active = ArrayList<Pair<SpanPcm, PcmSequential>>()
        var nextSpan = 0
        val out = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
        val ob = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
        val o = ShortArray(2)
        val o2 = ShortArray(2)
        val m = ShortArray(2)
        fun flushOut() {
            if (ob.position() > 0) {
                out.write(ob.array(), 0, ob.position())
                ob.clear()
            }
        }
        try {
            for (frame in 0L until totalFrames) {
                if ((frame and 0x3FFF) == 0L && isCancelled()) throw ExportCancelled()
                while (nextSpan < spans.size && spans[nextSpan].startFrame <= frame) {
                    val sp = spans[nextSpan]
                    active.add(sp to PcmSequential(sp.file, sp.frames))
                    nextSpan++
                }
                // 结束已经读完的片段
                val it = active.iterator()
                while (it.hasNext()) {
                    val (sp, seq) = it.next()
                    if (frame >= sp.endFrame) {
                        seq.close()
                        it.remove()
                    }
                }
                var ol = 0
                var or_ = 0
                for ((i, pair) in active.withIndex()) {
                    val seq = pair.second
                    val ok = seq.nextFrame(if (i == 0) o else o2)
                    if (ok) {
                        val frameData = if (i == 0) o else o2
                        ol += frameData[0].toInt()
                        or_ += frameData[1].toInt()
                    }
                }
                var ml = 0
                var mr = 0
                if (musicSrc != null) {
                    if (musicSrc.pos >= musicSrc.totalFrames) musicSrc.rewind()
                    var ok = musicSrc.nextFrame(m)
                    if (!ok) {
                        musicSrc.rewind()
                        ok = musicSrc.nextFrame(m)
                    }
                    if (ok) {
                        var env = 1.0
                        if (musicFadeIn > 0L && frame < musicFadeIn) env *= frame.toDouble() / musicFadeIn.toDouble()
                        if (musicFadeOut > 0L && frame >= totalFrames - musicFadeOut) {
                            val remain = (totalFrames - 1L - frame).coerceAtLeast(0L)
                            env *= (remain.toDouble() / musicFadeOut.toDouble()).coerceIn(0.0, 1.0)
                        }
                        ml = m[0].toInt()
                        mr = m[1].toInt()
                        if (env > 0.0 && env < 1.0) {
                            ml = (ml * env).roundToInt()
                            mr = (mr * env).roundToInt()
                        }
                    }
                }
                if (ob.remaining() < 4) flushOut()
                ob.putShort(mixSample(ol, ml, musicVol))
                ob.putShort(mixSample(or_, mr, musicVol))
            }
            flushOut()
        } finally {
            out.close()
            for ((_, seq) in active) seq.close()
            musicSrc?.close()
        }
    }

    /** 将混好的 PCM 编码为 AAC-LC 192kbps 并封装到 M4A。 */
    private fun encodePcmToM4a(pcmFile: File, totalFrames: Long, outM4a: File, isCancelled: () -> Boolean) {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        val input = BufferedInputStream(FileInputStream(pcmFile), 1 shl 16)
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, MIX_SAMPLE_RATE, MIX_CHANNELS).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val m = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            var track = -1
            var started = false
            var framesQueued = 0L
            var framesSent = 0L
            var inputEos = false
            var outputEos = false
            var idle = 0
            val info = MediaCodec.BufferInfo()
            val chunk = ByteArray(1 shl 14)

            fun readPcmInto(maxBytes: Int): Int {
                val limit = maxBytes - (maxBytes % 4)
                var off = 0
                while (off < limit) {
                    val n = input.read(chunk, off, limit - off)
                    if (n < 0) break
                    off += n
                }
                return off - (off % 4)
            }

            while (!outputEos) {
                if (isCancelled()) throw ExportCancelled()
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val ib = codec.getInputBuffer(inIdx)!!
                        val cap = minOf(ib.capacity(), chunk.size)
                        val bytes = readPcmInto(cap)
                        if (bytes <= 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, framesQueued * 1_000_000L / MIX_SAMPLE_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            ib.clear()
                            ib.put(chunk, 0, bytes)
                            codec.queueInputBuffer(inIdx, 0, bytes, framesQueued * 1_000_000L / MIX_SAMPLE_RATE, 0)
                            framesQueued += bytes / MIX_BYTES_PER_FRAME
                            framesSent += bytes / MIX_BYTES_PER_FRAME
                            idle = 0
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = m.addTrack(codec.outputFormat)
                    m.start()
                    started = true
                    idle = 0
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (inputEos && ++idle > 500) throw IllegalStateException("编码音轨超时")
                } else if (outIdx >= 0) {
                    idle = 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && started) {
                        val ob = codec.getOutputBuffer(outIdx)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        m.writeSampleData(track, ob, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                }
            }
            if (!started) throw IllegalStateException("音频编码器没有输出可用音轨")
            muxer.stop()
            muxer.release()
            muxer = null
        } catch (e: Exception) {
            runCatching { muxer?.release() }
            outM4a.delete()
            throw e
        } finally {
            runCatching { input.close() }
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    /** MediaFormat.getInteger(key, default) 需要 API 29，低版本回退到 getInteger(key) 或默认值。 */
    private fun formatInt(format: MediaFormat, key: String, fallback: Int): Int =
        try {
            format.getInteger(key)
        } catch (_: Exception) {
            fallback
        }
}
