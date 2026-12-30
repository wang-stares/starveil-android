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
import cn.wangstares.starveil.core.mixFrameCount
import cn.wangstares.starveil.core.mixSample
import cn.wangstares.starveil.core.segmentMixFrameCounts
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
import kotlin.math.floor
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
     * 把工程原声与配乐混成临时 M4A。
     * @param sourceVideo 原视频文件（可能没有音轨）
     * @param musicFile 工程目录里的配乐文件
     */
    fun buildMixedM4a(
        context: Context,
        project: Project,
        sourceVideo: File,
        musicFile: File,
        outM4a: File,
        isCancelled: () -> Boolean,
        onStage: (String) -> Unit = {},
    ) {
        val totalFrames = mixFrameCount(timelineDuration(project))
        if (totalFrames <= 0L) throw IllegalStateException("时间线为空，无法导出音频")
        val workDir = File(context.cacheDir, "starveil_mix_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            var origPcm: StandardPcm? = null
            if (!project.audioMute && project.asset.hasAudio) {
                onStage("解码原声")
                origPcm = decodeToStandardPcm(sourceVideo, workDir, "orig", isCancelled)
            }
            if (!musicFile.isFile) throw IllegalStateException("找不到工程配乐文件，请重新选择配乐")
            onStage("解码配乐")
            val musicPcm = decodeToStandardPcm(musicFile, workDir, "music", isCancelled)
                ?: throw IllegalStateException("配乐文件没有可用的音轨")
            if (musicPcm.frames <= 0L) throw IllegalStateException("配乐文件时长无效，请换一首音乐")

            val mixedPcm = File(workDir, "mixed.pcm")
            onStage("混合音轨")
            buildMixPcm(project, origPcm, musicPcm, totalFrames, mixedPcm, isCancelled)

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

    private fun buildMixPcm(
        project: Project,
        orig: StandardPcm?,
        music: StandardPcm?,
        totalFrames: Long,
        outFile: File,
        isCancelled: () -> Boolean,
    ) {
        val useOrig = !project.audioMute && orig != null && orig.frames > 0L
        val useMusic = music != null && music.frames > 0L
        val musicVol = project.music?.volume ?: 80.0
        val origSrc = if (useOrig) PcmSequential(orig!!.file, orig.frames) else null
        val musicSrc = if (useMusic) PcmSequential(music!!.file, music.frames) else null
        val out = BufferedOutputStream(FileOutputStream(outFile), 1 shl 16)
        val ob = ByteBuffer.allocate(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
        val o = ShortArray(2)
        val m = ShortArray(2)
        fun flushOut() {
            if (ob.position() > 0) {
                out.write(ob.array(), 0, ob.position())
                ob.clear()
            }
        }
        fun putFrame(ol: Int, or_: Int, ml: Int, mr: Int) {
            if (ob.remaining() < 4) flushOut()
            ob.putShort(mixSample(ol, ml, musicVol))
            ob.putShort(mixSample(or_, mr, musicVol))
        }
        try {
            val counts = segmentMixFrameCounts(project.segments)
            var written = 0L
            for ((i, seg) in project.segments.withIndex()) {
                val frames = counts.getOrElse(i) { 0L }
                if (frames <= 0L) continue
                origSrc?.seek((seg.start * MIX_SAMPLE_RATE).roundToLong())
                var k = 0L
                while (k < frames && written < totalFrames) {
                    if ((written and 0x3FFF) == 0L && isCancelled()) throw ExportCancelled()
                    val hasO = origSrc?.nextFrame(o) ?: false
                    val hasM: Boolean
                    if (musicSrc != null) {
                        if (musicSrc.pos >= musicSrc.totalFrames) musicSrc.rewind()
                        var ok = musicSrc.nextFrame(m)
                        if (!ok) {
                            musicSrc.rewind()
                            ok = musicSrc.nextFrame(m)
                        }
                        hasM = ok
                    } else {
                        hasM = false
                    }
                    val ol = if (useOrig && hasO) o[0].toInt() else 0
                    val or_ = if (useOrig && hasO) o[1].toInt() else 0
                    val ml = if (useMusic && hasM) m[0].toInt() else 0
                    val mr = if (useMusic && hasM) m[1].toInt() else 0
                    putFrame(ol, or_, ml, mr)
                    k++
                    written++
                }
            }
            while (written < totalFrames) {
                putFrame(0, 0, 0, 0)
                written++
            }
            flushOut()
        } finally {
            out.close()
            origSrc?.close()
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
