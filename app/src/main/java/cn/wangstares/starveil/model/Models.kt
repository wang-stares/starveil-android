package cn.wangstares.starveil.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/** 与 Windows 端 project.json 保持一致的数据模型（camelCase）。 */

@Serializable
data class ClickEvent(
    val id: String,
    val t: Double,
    val x: Double,
    val y: Double,
    val button: String = "left",
    val enabled: Boolean = true,
)

@Serializable
data class Segment(
    val id: String,
    val start: Double,
    val end: Double,
)

@Serializable
data class Caption(
    val id: String,
    val start: Double,
    val end: Double,
    val text: String,
    val text2: String? = null,
)

@Serializable
data class Marker(
    val id: String,
    val t: Double,
    val label: String? = null,
)

@Serializable
data class Scene(
    val ratio: String = "16:9",
    val bgName: String = "午夜星河",
    val bgFrom: String = "#221742",
    val bgTo: String = "#07060F",
    val bgAngle: Double = 160.0,
    val padding: Double = 3.2,
    val radius: Double = 2.2,
    val shadow: Double = 45.0,
    val showClicks: Boolean = true,
    val captionSize: Double = 4.4,
    val captionBg: Double = 73.0,
    val captionBottom: Double = 88.5,
    val captionColor: String = "#FFFFFF",
)

@Serializable
data class ZoomStyle(
    val enabled: Boolean = true,
    val mode: String = "classic",
    val scale: Double = 1.9,
    val dwell: Double =2.4,
    val easing: String = "silky",
)

@Serializable
data class Asset(
    val file: String,
    val width: Int = 0,
    val height: Int = 0,
    val duration: Double = 0.0,
    val fps: Double = 30.0,
    val hasAudio: Boolean = false,
)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val createdAt: String,
    val updatedAt: String,
    val asset: Asset,
    val clicks: List<ClickEvent> = emptyList(),
    val segments: List<Segment> = emptyList(),
    val captions: List<Caption> = emptyList(),
    val markers: List<Marker> = emptyList(),
    val scene: Scene = Scene(),
    val zoom: ZoomStyle = ZoomStyle(),
)

@Serializable
data class ExportOptions(
    val format: String = "mp4",
    val fps: Int = 30,
    val height: Int = 1080,
    val quality: Int = 20,
    val outPath: String = "",
)

@Serializable
data class ScenePreset(
    val id: String,
    val name: String,
    val scene: Scene,
    val blurb: String = "",
)

object Ids {
    fun new(prefix: String): String =
        prefix + "_" + UUID.randomUUID().toString().replace("-", "").take(10)

    fun nowIso(): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())
}

val StarJson: Json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    prettyPrint = true
    isLenient = true
}

object ScenePresets {
    val all: List<ScenePreset> = listOf(
        ScenePreset("default", "星幕默认", Scene(), "午夜星河，万金油"),
        ScenePreset(
            "midnight", "极夜影院",
            Scene(
                bgName = "墨黑", bgFrom = "#111017", bgTo = "#050508",
                padding = 0.0, radius = 0.0, shadow = 0.0,
            ),
            "全屏铺满，沉浸观影",
        ),
        ScenePreset(
            "moon", "月银卡片",
            Scene(
                bgName = "月银光晕", bgFrom = "#2B2742", bgTo = "#0F0E1A",
                padding = 5.0, radius = 3.2, shadow = 62.0,
            ),
            "暖月留白，卡片质感",
        ),
        ScenePreset(
            "vertical", "竖屏星语",
            Scene(
                ratio = "9:16", bgName = "极光垂幕", bgFrom = "#0D2F3F", bgTo = "#120C26",
                bgAngle = 140.0, padding = 5.5, radius = 3.0, shadow = 50.0,
            ),
            "短视频竖屏，极光冷调",
        ),
        ScenePreset(
            "square", "方寸星河",
            Scene(
                ratio = "1:1", bgName = "紫罗兰雾", bgFrom = "#3B2462", bgTo = "#100B1E",
                padding = 5.0, radius = 3.5, shadow = 52.0,
            ),
            "方形封面，紫雾留白",
        ),
        ScenePreset(
            "clean", "素净教程",
            Scene(
                bgName = "月银光晕", bgFrom = "#2B2742", bgTo = "#0F0E1A",
                padding = 4.0, radius = 2.0, shadow = 30.0, showClicks = true,
            ),
            "克制干净，软件教学",
        ),
    )
}
