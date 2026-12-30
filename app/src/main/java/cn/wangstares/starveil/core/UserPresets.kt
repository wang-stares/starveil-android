package cn.wangstares.starveil.core

import android.content.Context
import cn.wangstares.starveil.model.ScenePreset
import cn.wangstares.starveil.model.StarJson
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** 用户自建场景预设的本地存取（filesDir/user_scene_presets.json）。 */
object UserPresets {
    private const val FILE_NAME = "user_scene_presets.json"
    private val listSerializer = ListSerializer(ScenePreset.serializer())

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    fun encode(list: List<ScenePreset>): String = StarJson.encodeToString(listSerializer, list)

    fun decode(json: String): List<ScenePreset> =
        runCatching { StarJson.decodeFromString(listSerializer, json) }.getOrDefault(emptyList())

    fun load(context: Context): List<ScenePreset> {
        val f = file(context)
        if (!f.isFile) return emptyList()
        return runCatching { decode(f.readText()) }.getOrDefault(emptyList())
    }

    fun save(context: Context, list: List<ScenePreset>): Boolean =
        runCatching {
            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(encode(list))
            if (!tmp.renameTo(file(context))) {
                file(context).writeText(encode(list))
                tmp.delete()
            }
        }.isSuccess

    /** 生成一个新的用户预设（名字去空格、去重、限长）。 */
    fun makePreset(name: String, scene: cn.wangstares.starveil.model.Scene, existing: List<ScenePreset>): ScenePreset {
        val base = name.trim().take(14).ifEmpty { "我的预设" }
        var candidate = base
        var n = 2
        while (existing.any { it.name == candidate }) {
            candidate = "${base.take(11)} $n"
            n++
        }
        return ScenePreset(
            id = cn.wangstares.starveil.model.Ids.new("upre"),
            name = candidate,
            scene = scene.copy(
                bgImage = "", filterId = "none",
                brightness = 0.0, contrast = 0.0, saturation = 0.0, hue = 0.0,
                flipH = false, flipV = false,
            ),
            blurb = "我的画布",
        )
    }
}