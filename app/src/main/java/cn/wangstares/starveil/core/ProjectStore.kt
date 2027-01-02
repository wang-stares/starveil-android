package cn.wangstares.starveil.core

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import cn.wangstares.starveil.model.Asset
import cn.wangstares.starveil.model.Ids
import cn.wangstares.starveil.model.LibraryItem
import cn.wangstares.starveil.model.MusicTrack
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.model.Scene
import cn.wangstares.starveil.model.Segment
import cn.wangstares.starveil.model.StarJson
import cn.wangstares.starveil.model.ZoomStyle
import java.io.File
import kotlin.math.roundToInt

/** 导入预览用：读取系统选择器 Uri 的元数据，不复制文件。 */
data class ImportVideoInfo(
    val uri: Uri,
    val name: String,
    val width: Int = 0,
    val height: Int = 0,
    val duration: Double = 0.0,
    val fps: Double = 30.0,
    val hasAudio: Boolean = false,
    val error: String? = null,
)

/** 本地工程仓库：每个工程一个目录，包含 project.json 与素材文件。 */
class ProjectStore(context: Context) {
    private val appContext = context.applicationContext
    private val root: File = File(appContext.filesDir, "projects").apply { mkdirs() }

    fun dirOf(id: String): File = File(root, id)

    fun videoFile(project: Project): File = File(dirOf(project.id), project.asset.file)

    fun videoFile(project: Project, assetIndex: Int): File =
        File(dirOf(project.id), assetAt(project, assetIndex).file)

    fun assetFile(project: Project, asset: Asset): File = File(dirOf(project.id), asset.file)

    /** 当前工程目录里的配乐文件；未设置配乐或文件丢失时返回 null。 */
    fun musicFile(project: Project): File? {
        val music = project.music ?: return null
        val f = File(dirOf(project.id), music.file)
        return if (f.isFile) f else null
    }

    fun list(): List<Project> {
        val out = ArrayList<Project>()
        root.listFiles()?.forEach { dir ->
            val f = File(dir, "project.json")
            if (f.isFile) {
                runCatching { normalizeProject(StarJson.decodeFromString(Project.serializer(), f.readText())) }
                    .getOrNull()?.let { out.add(it) }
            }
        }
        return out.sortedByDescending { it.updatedAt }
    }

    fun load(id: String): Project? {
        val f = File(dirOf(id), "project.json")
        if (!f.isFile) return null
        return runCatching { normalizeProject(StarJson.decodeFromString(Project.serializer(), f.readText())) }.getOrNull()
    }

    fun save(project: Project): Project {
        val dir = dirOf(project.id).apply { mkdirs() }
        val normalized = normalizeProject(project)
        val stamped = normalized.copy(updatedAt = Ids.nowIso())
        val tmp = File(dir, "project.json.tmp")
        tmp.writeText(StarJson.encodeToString(Project.serializer(), stamped))
        val target = File(dir, "project.json")
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
        return stamped
    }

    /** 重命名工程；名字去首尾空格并限长 24 字，空名不改。返回更新后的工程。 */
    fun rename(id: String, name: String): Project? {
        val p = load(id) ?: return null
        val trimmed = name.trim().take(24)
        if (trimmed.isEmpty()) return null
        return save(p.copy(name = trimmed))
    }

    fun delete(id: String) {
        val dir = dirOf(id)
        if (dir.canonicalPath.startsWith(root.canonicalPath)) dir.deleteRecursively()
    }

    /** 复制工程：复制全部素材、配乐、背景与波形缓存，生成独立的新工程目录。 */
    fun duplicateProject(id: String): Project {
        val srcDir = dirOf(id)
        val original = load(id) ?: throw IllegalStateException("找不到要复制的工程")
        if (!srcDir.isDirectory) throw IllegalStateException("工程目录已丢失")
        val newId = Ids.new("prj")
        val dstDir = dirOf(newId)
        try {
            copyDir(srcDir, dstDir)
            val now = Ids.nowIso()
            val copy = normalizeProject(
                original.copy(
                    id = newId,
                    name = copyProjectName(original.name),
                    createdAt = now,
                    updatedAt = now,
                )
            )
            val stamped = copy.copy(updatedAt = now)
            File(dstDir, "project.json").writeText(StarJson.encodeToString(Project.serializer(), stamped))
            return stamped
        } catch (e: Exception) {
            runCatching { dstDir.deleteRecursively() }
            throw e
        }
    }

    private fun copyDir(src: File, dst: File) {
        dst.mkdirs()
        src.listFiles()?.forEach { f ->
            if (f.name == "project.json.tmp") return@forEach
            val target = File(dst, f.name)
            if (f.isDirectory) copyDir(f, target)
            else f.copyTo(target, overwrite = true)
        }
    }

    /** 把用户选择的 JPG / PNG 背景图片复制到工程目录，返回保存时用的相对文件名。 */
    fun importBackgroundImage(projectId: String, uri: Uri): String {
        val dir = dirOf(projectId)
        if (!dir.isDirectory) throw IllegalStateException("工程不存在")
        val resolver = appContext.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
        } ?: ""
        val mime = resolver.getType(uri) ?: ""
        val ext = when {
            mime.contains("png", true) || name.endsWith(".png", true) -> "png"
            mime.contains("jpeg", true) || mime.contains("jpg", true) || name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "jpg"
            else -> throw IllegalStateException("背景图片仅支持 JPG / PNG")
        }
        val tmp = File(dir, "background.tmp")
        try {
            resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, 1 shl 18) }
            } ?: throw IllegalStateException("无法读取所选图片")
            // 先校验能被系统解码，避免把损坏文件写进工程
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) throw IllegalStateException("无法识别该图片，请换一张 JPG / PNG")
            for (old in listOf("background.png", "background.jpg")) {
                File(dir, old).delete()
            }
            val fileName = "background.$ext"
            val dst = File(dir, fileName)
            if (tmp.renameTo(dst)) return fileName
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
            return fileName
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** 读取系统选择器 Uri 的文件名与视频元数据，不复制文件；失败写进 error 字段。 */
    fun inspectImportUri(uri: Uri): ImportVideoInfo {
        val resolver = appContext.contentResolver
        var displayName = "导入的视频.mp4"
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) c.getString(nameIdx)?.let { displayName = it }
                }
            }
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val meta = readMeta(retriever)
            val duration = (meta.duration * 1000).roundToInt() / 1000.0
            if (meta.width <= 0 || meta.height <= 0 || duration <= 0.01) {
                ImportVideoInfo(uri, displayName, error = "无法识别该文件的视频画面，请换一个 MP4 / WebM 文件")
            } else {
                ImportVideoInfo(
                    uri = uri,
                    name = displayName,
                    width = meta.width,
                    height = meta.height,
                    duration = duration,
                    fps = meta.fps,
                    hasAudio = meta.hasAudio,
                )
            }
        } catch (e: Exception) {
            ImportVideoInfo(uri, displayName, error = "读取失败：${e.message ?: "无法打开该文件"}")
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** 把用户通过系统文件选择器选中的视频复制进新工程目录，并生成工程（第一段素材）。 */
    fun importFromUri(uri: Uri, nameHint: String? = null): Project {
        val resolver = appContext.contentResolver
        var displayName = nameHint ?: "导入的视频.mp4"
        if (nameHint == null) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) c.getString(nameIdx)?.let { displayName = it }
                    }
                }
            }
        }
        val ext = displayName.substringAfterLast('.', "mp4").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "mp4" }
        val id = Ids.new("prj")
        val dir = dirOf(id).apply { mkdirs() }
        val fileName = "source.$ext"
        val dst = File(dir, fileName)
        try {
            resolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output -> input.copyTo(output, 1 shl 20) }
            } ?: throw IllegalStateException("无法读取所选文件")
            val meta = probe(dst)
            val duration = (meta.duration * 1000).roundToInt() / 1000.0
            if (meta.width <= 0 || meta.height <= 0 || duration <= 0.01) {
                throw IllegalStateException("无法识别该文件的视频画面，请换一个 MP4 / WebM 文件再试")
            }
            val now = Ids.nowIso()
            val asset = meta.copy(file = fileName, name = displayName, duration = duration)
            val project = Project(
                id = id,
                name = displayName.substringBeforeLast('.').trim().ifEmpty { "导入的视频" },
                createdAt = now,
                updatedAt = now,
                asset = asset,
                assets = listOf(asset),
                segments = listOf(Segment(Ids.new("seg"), 0.0, duration, assetIndex = 0)),
                scene = Scene(),
                zoom = ZoomStyle(),
            )
            save(project)
            return project
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** 向已有工程追加一段视频素材（复制进同一工程目录），返回新的 Asset，不自动改 project.json。 */
    fun appendAssetFromUri(projectId: String, uri: Uri, nameHint: String? = null): Asset {
        val project = load(projectId) ?: throw IllegalStateException("工程不存在")
        val dir = dirOf(projectId)
        val resolver = appContext.contentResolver
        var displayName = nameHint ?: "追加的视频.mp4"
        if (nameHint == null) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) c.getString(nameIdx)?.let { displayName = it }
                    }
                }
            }
        }
        val ext = displayName.substringAfterLast('.', "mp4").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "mp4" }
        val existing = projectAssets(project).map { it.file }.toSet()
        var seq = existing.size + 1
        var fileName = "source-$seq.$ext"
        while (fileName in existing || File(dir, fileName).exists()) {
            seq++
            fileName = "source-$seq.$ext"
        }
        val dst = File(dir, fileName)
        try {
            resolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output -> input.copyTo(output, 1 shl 20) }
            } ?: throw IllegalStateException("无法读取所选文件")
            val meta = probe(dst)
            val duration = (meta.duration * 1000).roundToInt() / 1000.0
            if (meta.width <= 0 || meta.height <= 0 || duration <= 0.01) {
                throw IllegalStateException("无法识别该文件的视频画面，请换一个 MP4 / WebM 文件再试")
            }
            return meta.copy(file = fileName, name = displayName, duration = duration)
        } catch (e: Exception) {
            dst.delete()
            throw e
        }
    }

    /** 用素材库里的视频新建工程（复制一份到工程目录，素材库本身保持不动）。 */
    fun createFromLibrary(item: LibraryItem, libraryFile: File): Project {
        if (item.kind != "video") throw IllegalStateException("只有视频素材可以用来新建工程")
        if (!libraryFile.isFile) throw IllegalStateException("素材库中的视频文件已丢失，请重新加入素材库")
        val ext = libraryFile.extension.lowercase().ifEmpty { "mp4" }
        val id = Ids.new("prj")
        val dir = dirOf(id).apply { mkdirs() }
        val fileName = "source.$ext"
        val dst = File(dir, fileName)
        try {
            libraryFile.copyTo(dst, overwrite = true)
            val meta = probe(dst)
            val duration = (meta.duration * 1000).roundToInt() / 1000.0
            if (meta.width <= 0 || meta.height <= 0 || duration <= 0.01) {
                throw IllegalStateException("素材库中的视频无法识别，请重新导入")
            }
            val now = Ids.nowIso()
            val asset = meta.copy(file = fileName, name = item.name, duration = duration)
            val project = Project(
                id = id,
                name = item.name.substringBeforeLast('.').trim().ifEmpty { "素材库视频" }.take(24),
                createdAt = now,
                updatedAt = now,
                asset = asset,
                assets = listOf(asset),
                segments = listOf(Segment(Ids.new("seg"), 0.0, duration, assetIndex = 0)),
                scene = Scene(),
                zoom = ZoomStyle(),
            )
            save(project)
            return project
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** 把素材库里的音乐复制到工程目录，替换旧配乐并返回轨道信息。 */
    fun attachMusic(projectId: String, item: LibraryItem, libraryFile: File): MusicTrack {
        if (item.kind != "audio") throw IllegalStateException("请选择音频素材作为配乐")
        if (!libraryFile.isFile) throw IllegalStateException("素材库中的音乐文件已丢失，请重新加入素材库")
        val dir = dirOf(projectId)
        if (!dir.isDirectory) throw IllegalStateException("工程不存在")
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith("music.")) f.delete()
        }
        val ext = libraryFile.extension.lowercase().ifEmpty { "mp3" }
        val fileName = "music.$ext"
        libraryFile.copyTo(File(dir, fileName), overwrite = true)
        return MusicTrack(
            file = fileName,
            name = item.name,
            duration = item.duration,
            volume = 80.0,
            libraryId = item.id,
        )
    }

    /** 读取视频元数据：宽高（考虑旋转）、时长（秒）、帧率与是否含音轨。 */
    fun probe(file: File): Asset {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            return readMeta(retriever)
        } finally {
            retriever.release()
        }
    }

    private fun readMeta(retriever: MediaMetadataRetriever): Asset {
        var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (rotation == 90 || rotation == 270) {
            val tmp = w; w = h; h = tmp
        }
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        val fpsRaw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
        val fps = if (fpsRaw != null && fpsRaw in 5.0..240.0) fpsRaw else 30.0
        return Asset(file = "", width = w, height = h, duration = durationMs / 1000.0, fps = fps, hasAudio = hasAudio)
    }
}
