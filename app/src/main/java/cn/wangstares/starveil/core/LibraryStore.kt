package cn.wangstares.starveil.core

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.LibraryItem
import cn.wangstares.starveil.model.StarJson
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.roundToInt

/** 扫描到的本地候选素材（未入库时只在内存里展示，不复制文件）。 */
data class ScanCandidate(
    val path: String,
    val name: String,
    val kind: String,
    val size: Long,
    val modifiedAt: Long,
    val inLibrary: Boolean,
)

@Serializable
private data class LibraryData(val items: List<LibraryItem> = emptyList())

/**
 * 跨工程复用的素材库：音乐与视频复制进 filesDir/library，任意工程都能再次使用；
 * 同一来源（content URI / 本地路径）+ 文件大小只入库一次，不重复占用空间。
 */
class LibraryStore(context: Context) {
    private val appContext = context.applicationContext
    private val root: File = File(appContext.filesDir, "library").apply { mkdirs() }
    private val indexFile: File = File(root, "library.json")

    private val audioExts = setOf("mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "wma")
    private val videoExts = setOf("mp4", "mov", "mkv", "webm", "m4v", "avi")

    fun fileOf(item: LibraryItem): File = File(root, item.file)

    fun list(kind: String? = null): List<LibraryItem> {
        val all = load()
        return if (kind == null) all else all.filter { it.kind == kind }
    }

    private fun load(): List<LibraryItem> {
        if (!indexFile.isFile) return emptyList()
        return runCatching { StarJson.decodeFromString(LibraryData.serializer(), indexFile.readText()).items }.getOrDefault(emptyList())
    }

    private fun save(items: List<LibraryItem>) {
        val tmp = File(root, "library.json.tmp")
        tmp.writeText(StarJson.encodeToString(LibraryData.serializer(), LibraryData(items)))
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun extOfName(name: String): String =
        name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }

    private fun extFromMime(mime: String): String = when {
        mime.contains("mpeg", true) || mime.contains("mp3", true) -> "mp3"
        mime.contains("wav", true) || mime.contains("wave", true) -> "wav"
        mime.contains("mp4", true) || mime.contains("m4a", true) -> "m4a"
        mime.contains("aac", true) -> "aac"
        mime.contains("flac", true) -> "flac"
        mime.contains("ogg", true) -> "ogg"
        mime.contains("opus", true) -> "opus"
        mime.contains("webm", true) -> "webm"
        mime.contains("matroska", true) -> "mkv"
        mime.contains("quicktime", true) -> "mov"
        mime.contains("3gpp", true) -> "mp4"
        else -> ""
    }

    /**
     * 把外部选择器或 MediaStore 的素材加入素材库。
     * @param sourcePath 去重用的来源标识（content://... 或本地绝对路径）
     */
    fun addFromUri(
        kind: String,
        uri: Uri,
        sourcePath: String = uri.toString(),
        displayNameHint: String? = null,
        sizeHint: Long = -1L,
        modifiedHint: Long = 0L,
    ): LibraryItem {
        if (kind != "audio" && kind != "video") throw IllegalStateException("不支持的素材类型")
        val resolver = appContext.contentResolver
        var displayName = displayNameHint ?: "未命名素材"
        var size = sizeHint
        if (displayNameHint == null || size <= 0L) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i -> c.getString(i)?.let { displayName = it } }
                        c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { i -> if (!c.isNull(i)) size = c.getLong(i) }
                    }
                }
            }
        }
        var ext = extOfName(displayName)
        if (ext.isEmpty()) ext = extFromMime(resolver.getType(uri) ?: "")
        val allowed = if (kind == "audio") audioExts else videoExts
        if (ext !in allowed) {
            throw IllegalStateException(if (kind == "audio") "仅支持 MP3 / WAV / M4A / AAC / FLAC / OGG 等音频" else "仅支持 MP4 / MOV / MKV / WebM 等视频")
        }
        // 目录型 / 无扩展名来源：用 MIME 推断后再兜底
        if (size <= 0L) size = -1L

        val items = load().toMutableList()
        items.firstOrNull { it.kind == kind && it.sourcePath == sourcePath && (size <= 0L || it.size == size) }?.let { return it }

        val id = Ids.new("lib")
        val fileName = "$id.$ext"
        val dst = File(root, fileName)
        val tmp = File(root, "$id.part")
        try {
            resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, 1 shl 20) }
            } ?: throw IllegalStateException("无法读取所选文件")
            if (tmp.length() <= 0L) throw IllegalStateException("所选文件是空的")
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            val actualSize = dst.length()
            var duration = 0.0
            var width = 0
            var height = 0
            var fps = 30.0
            var hasAudio = kind == "audio"
            if (kind == "video") {
                val meta = probeVideo(dst)
                duration = (meta.second.duration * 1000).roundToInt() / 1000.0
                width = meta.second.width
                height = meta.second.height
                fps = if (meta.second.fps > 0.5) meta.second.fps else 30.0
                hasAudio = meta.second.hasAudio
                if (width <= 0 || height <= 0 || duration <= 0.01) throw IllegalStateException("无法识别该视频的画面，请换一个视频再试")
            } else {
                duration = probeAudioDuration(dst)
            }
            val name = displayName.trim().ifEmpty { if (kind == "audio") "本地音乐" else "本地视频" }
            val item = LibraryItem(
                id = id,
                kind = kind,
                name = name,
                file = fileName,
                sourcePath = sourcePath,
                size = actualSize,
                duration = duration,
                width = width,
                height = height,
                fps = fps,
                hasAudio = hasAudio,
                addedAt = System.currentTimeMillis(),
                modifiedAt = if (modifiedHint > 0L) modifiedHint else System.currentTimeMillis(),
            )
            items.add(0, item)
            save(items)
            return item
        } catch (e: Exception) {
            tmp.delete()
            dst.delete()
            throw e
        }
    }

    fun remove(id: String) {
        val items = load().toMutableList()
        val pos = items.indexOfFirst { it.id == id }
        if (pos < 0) return
        val removed = items.removeAt(pos)
        File(root, removed.file).delete()
        save(items)
    }

    /** 一键扫描系统媒体库里的本地音乐 / 视频；只返回候选，不复制文件。 */
    fun scan(kind: String): List<ScanCandidate> {
        val resolver = appContext.contentResolver
        val collection = if (kind == "audio") MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DURATION,
        )
        val selection = if (kind == "audio") "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.MediaColumns.DURATION} >= 5000"
        else "${MediaStore.MediaColumns.DURATION} >= 500"
        val existing = load().filter { it.kind == kind }.map { it.sourcePath }.toSet()
        val out = ArrayList<ScanCandidate>()
        try {
            resolver.query(collection, projection, selection, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (c.moveToNext() && out.size < 400) {
                    val id = c.getLong(idIdx)
                    val name = c.getString(nameIdx) ?: "未命名"
                    val uri = ContentUris.withAppendedId(collection, id).toString()
                    out.add(
                        ScanCandidate(
                            path = uri,
                            name = name,
                            kind = kind,
                            size = if (c.isNull(sizeIdx)) 0L else c.getLong(sizeIdx),
                            modifiedAt = if (c.isNull(dateIdx)) 0L else c.getLong(dateIdx) * 1000L,
                            inLibrary = uri in existing,
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            throw IllegalStateException("没有读取本地媒体库的权限，可以点「导入本地${if (kind == "audio") "音乐" else "视频"}」手动选择", e)
        }
        return out
    }

    private fun probeVideo(file: File): Pair<Long, cn.wangstares.starveil.model.Asset> {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val fpsRaw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
            val fps = if (fpsRaw != null && fpsRaw in 5.0..120.0) fpsRaw else 30.0
            return Pair(0L, cn.wangstares.starveil.model.Asset("", w, h, durMs / 1000.0, fps, hasAudio))
        } finally {
            retriever.release()
        }
    }

    private fun probeAudioDuration(file: File): Double {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ms / 1000.0
        } catch (_: Exception) {
            0.0
        } finally {
            retriever.release()
        }
    }
}
