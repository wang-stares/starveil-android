package cn.wangstares.starveil.core

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import cn.wangstares.starveil.model.Asset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 原声波形提取：MediaExtractor + MediaCodec 解码成 PCM，按素材时长分成固定桶计算平均振幅。
 * 与桌面端 asset_waveform 的缓存格式一致（waveforms/asset-<index>.json）。
 */
object WaveformExtractor {
    const val DEFAULT_BINS = 360

    fun loadCached(projectDir: File, assetIndex: Int): List<Float>? {
        val f = File(projectDir, "waveforms/asset-$assetIndex.json")
        if (!f.isFile) return null
        return runCatching {
            val root = Json.parseToJsonElement(f.readText()).jsonObject
            root["peaks"]?.jsonArray?.mapNotNull { it.jsonPrimitive.floatOrNull }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun saveCache(projectDir: File, assetIndex: Int, peaks: List<Float>) {
        runCatching {
            val dir = File(projectDir, "waveforms").apply { mkdirs() }
            File(dir, "asset-$assetIndex.json").writeText(peaksJson(peaks))
        }
    }

    fun extract(file: File, assetDuration: Double, bins: Int = DEFAULT_BINS, isCancelled: () -> Boolean = { false }): List<Float> {
        if (!file.isFile || assetDuration <= 0.05) return emptyList()
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    track = i; format = f; break
                }
            }
            if (track < 0 || format == null) return emptyList()
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
            val srcCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var outRate = srcRate
            var outCh = srcCh
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val sum = DoubleArray(bins)
            val count = LongArray(bins)
            var totalFrames = (assetDuration * srcRate).toLong().coerceAtLeast(1L)
            var framePos = 0L
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var idle = 0
            fun addSample(mono: Int) {
                val bin = ((framePos * bins) / totalFrames).toInt().coerceIn(0, bins - 1)
                sum[bin] += abs(mono.toDouble()) / 32768.0
                count[bin]++
                framePos++
            }
            while (!outputEos) {
                if (isCancelled()) break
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
                            extractor.advance(); idle = 0
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = decoder.outputFormat
                    outRate = try { of.getInteger(MediaFormat.KEY_SAMPLE_RATE) } catch (_: Exception) { srcRate }
                    outCh = try { of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) } catch (_: Exception) { srcCh }.coerceAtLeast(1)
                    encoding = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        try { of.getInteger(MediaFormat.KEY_PCM_ENCODING) } catch (_: Exception) { AudioFormat.ENCODING_PCM_16BIT }
                    } else AudioFormat.ENCODING_PCM_16BIT
                    totalFrames = (assetDuration * outRate).toLong().coerceAtLeast(1L)
                    framePos = 0L
                    sum.fill(0.0); count.fill(0L)
                    idle = 0
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (inputEos && ++idle > 500) break
                } else if (outIdx >= 0) {
                    idle = 0
                    if (info.size > 0) {
                        val ob = decoder.getOutputBuffer(outIdx)
                        if (ob != null) {
                            ob.position(info.offset); ob.limit(info.offset + info.size)
                            val slice = ob.slice().order(ByteOrder.LITTLE_ENDIAN)
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                                val fb = slice.asFloatBuffer()
                                var c = 0; var acc = 0f
                                while (fb.hasRemaining()) {
                                    acc += fb.get().coerceIn(-1f, 1f); c++
                                    if (c >= outCh) { addSample((acc / c * 32767f).roundToInt()); c = 0; acc = 0f }
                                }
                            } else {
                                val sb = slice.asShortBuffer()
                                var c = 0; var acc = 0
                                while (sb.hasRemaining()) {
                                    acc += sb.get().toInt(); c++
                                    if (c >= outCh) { addSample(acc / c); c = 0; acc = 0 }
                                }
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                }
            }
            return List(bins) { i ->
                if (count[i] <= 0L) 0f else (sum[i] / count[i]).toFloat().coerceIn(0f, 1f)
            }
        } catch (_: Exception) {
            return emptyList()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 读取缓存；没有则后台解码并写缓存。供时间线在 IO 线程调用。 */
    fun peaksForAsset(projectDir: File, assetIndex: Int, asset: Asset): List<Float> {
        if (!asset.hasAudio) return emptyList()
        loadCached(projectDir, assetIndex)?.let { return it }
        val file = File(projectDir, asset.file)
        if (!file.isFile) return emptyList()
        val peaks = extract(file, asset.duration)
        if (peaks.isNotEmpty()) saveCache(projectDir, assetIndex, peaks)
        return peaks
    }
}
