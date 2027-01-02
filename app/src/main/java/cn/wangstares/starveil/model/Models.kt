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
    /** 所属素材在工程 assets 中的下标（0 为第一段素材）。 */
    val assetIndex: Int = 0,
)

@Serializable
data class CropRect(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val w: Double = 1.0,
    val h: Double = 1.0,
)

@Serializable
data class ClipAnimation(
    val type: String = "none",
    val duration: Double = 0.5,
)

@Serializable
data class ClipTransition(
    val type: String = "none",
    val duration: Double = 0.5,
)

@Serializable
data class Segment(
    val id: String,
    val start: Double,
    val end: Double,
    /** 片段倍速（0.25×–4×），变速时成片时长按倍速缩放。 */
    val speed: Double = 1.0,
    /** 裁剪取景：x/y/w/h 为原画面 0–1 比例。 */
    val crop: CropRect = CropRect(),
    /** 画面旋转角度（-45°–45°），超出画面时自动 cover 放大。 */
    val rotation: Double = 0.0,
    /** 入场动画。 */
    val enter: ClipAnimation = ClipAnimation(),
    /** 出场动画。 */
    val exit: ClipAnimation = ClipAnimation(),
    /** 切入本片段时的转场（与上一段重叠播放）。 */
    val transition: ClipTransition = ClipTransition(),
    /** 本片段使用工程 assets 中的哪一段素材，默认第一段。 */
    val assetIndex: Int = 0,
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
    val bgName: String = "星夜蓝",
    val bgFrom: String = "#22397D",
    val bgTo: String = "#080D1F",
    val bgAngle: Double = 160.0,
    /** 工程目录内的自定义背景图片文件名；空串时使用渐变背景。 */
    val bgImage: String = "",
    val padding: Double = 3.2,
    val radius: Double = 2.2,
    val shadow: Double = 45.0,
    val showClicks: Boolean = true,
    val captionSize: Double = 4.4,
    val captionBg: Double = 73.0,
    val captionBottom: Double = 88.5,
    val captionColor: String = "#FFFFFF",
    /** 样机外框：none / window-light / window-dark / browser-light / browser-dark / phone / tablet */
    val frame: String = "none",
    val vignette: Double = 0.0,
    val grain: Double = 0.0,
    val spotlight: Double = 0.0,
    /** 调色滤镜预设 id（none / clear / warm / cool / film / vivid / mono / dusk） */
    val filterId: String = "none",
    val brightness: Double = 0.0,
    val contrast: Double = 0.0,
    val saturation: Double = 0.0,
    val hue: Double = 0.0,
    /** 画面水平镜像 / 垂直翻转（剪映式基础变换） */
    val flipH: Boolean = false,
    val flipV: Boolean = false,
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
    /** 原始文件名，用于导入预览、素材列表与时间线提示。 */
    val name: String = "",
)

@Serializable
data class MusicTrack(
    val file: String,
    val name: String = "",
    val duration: Double = 0.0,
    val volume: Double = 80.0,
    val libraryId: String = "",
    val fadeIn: Double = 0.0,
    val fadeOut: Double = 0.0,
)

@Serializable
data class LibraryItem(
    val id: String,
    /** audio / video */
    val kind: String,
    val name: String,
    val file: String,
    val sourcePath: String,
    val size: Long = 0,
    val duration: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 30.0,
    val hasAudio: Boolean = false,
    val addedAt: Long = 0,
    val modifiedAt: Long = 0,
)

/** 独立文字标题图层：叠在画面与字幕之上，时间、位置、样式与动画均可调。 */
@Serializable
data class TitleLayer(
    val id: String,
    val text: String = "",
    val subtext: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0,
    /** 标题中心在画布中的位置（0–100，占画布宽 / 高百分比）。 */
    val x: Double = 50.0,
    val y: Double = 40.0,
    /** 主标题字号（占画布高度百分比）。 */
    val size: Double = 6.0,
    val color: String = "#FFFFFF",
    val bgColor: String = "#0B1220",
    val bgOpacity: Double = 0.0,
    val bold: Boolean = true,
    val align: String = "center",
    val enter: String = "rise",
    val exit: String = "fade",
    /** 入场 / 出场动画时长（秒）。 */
    val animDuration: Double = 0.45,
)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val createdAt: String,
    val updatedAt: String,
    /** 第一段素材，保留给旧工程与旧版本兼容；完整素材列表见 assets。 */
    val asset: Asset,
    /** 同一工程可追加多段视频素材，按时间线顺序排列；为空时等价于 [asset]。 */
    val assets: List<Asset> = emptyList(),
    val clicks: List<ClickEvent> = emptyList(),
    val segments: List<Segment> = emptyList(),
    val captions: List<Caption> = emptyList(),
    val titles: List<TitleLayer> = emptyList(),
    val markers: List<Marker> = emptyList(),
    val scene: Scene = Scene(),
    val zoom: ZoomStyle = ZoomStyle(),
    val audioMute: Boolean = false,
    /** 原声音量百分比 0–200。 */
    val originalVolume: Double = 100.0,
    val music: MusicTrack? = null,
)

@Serializable
data class ExportOptions(
    val format: String = "mp4",
    val codec: String = "h264",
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
        ScenePreset("default", "星幕默认", Scene(), "星夜蓝，万金油"),
        ScenePreset(
            "midnight", "极夜影院",
            Scene(
                bgName = "墨黑", bgFrom = "#12141C", bgTo = "#05060B",
                padding = 0.0, radius = 0.0, shadow = 0.0,
            ),
            "全屏铺满，沉浸观影",
        ),
        ScenePreset(
            "moon", "月白卡片",
            Scene(
                bgName = "月白", bgFrom = "#EDF3FF", bgTo = "#CFDEF9",
                padding = 5.0, radius = 3.2, shadow = 52.0,
            ),
            "浅色留白，卡片质感",
        ),
        ScenePreset(
            "vertical", "竖屏星语",
            Scene(
                ratio = "9:16", bgName = "极光青", bgFrom = "#0C3A56", bgTo = "#101A3B",
                bgAngle = 140.0, padding = 5.5, radius = 3.0, shadow = 50.0,
            ),
            "短视频竖屏，极光冷调",
        ),
        ScenePreset(
            "square", "方寸星河",
            Scene(
                ratio = "1:1", bgName = "靛紫雾", bgFrom = "#35275F", bgTo = "#0C0F24",
                padding = 5.0, radius = 3.5, shadow = 52.0,
            ),
            "方形封面，靛紫留白",
        ),
        ScenePreset(
            "clean", "素净教程",
            Scene(
                bgName = "月白", bgFrom = "#F4F7FF", bgTo = "#DCE7FB",
                padding = 4.0, radius = 2.0, shadow = 26.0, showClicks = true,
            ),
            "克制干净，软件教学",
        ),
        ScenePreset(
            "story-phone", "掌中故事",
            Scene(
                ratio = "3:4", frame = "phone",
                bgName = "极光青", bgFrom = "#0C3A56", bgTo = "#101A3B", bgAngle = 150.0,
                padding = 4.5, radius = 3.0, shadow = 54.0, grain = 10.0,
            ),
            "竖屏手机样机，适合口播与开箱",
        ),
        ScenePreset(
            "cinema-wide", "宽银幕影院",
            Scene(
                ratio = "2.39:1", bgName = "墨黑", bgFrom = "#12141C", bgTo = "#05060B",
                padding = 4.0, radius = 1.5, shadow = 0.0, vignette = 45.0, grain = 18.0,
            ),
            "2.39:1 宽银幕，暗角与胶片颗粒",
        ),
        ScenePreset(
            "browser-clear", "澄明窗口",
            Scene(
                frame = "browser-light", bgName = "月白", bgFrom = "#EDF3FF", bgTo = "#CFDEF9",
                padding = 5.0, radius = 2.4, shadow = 40.0, spotlight = 25.0,
            ),
            "浅色浏览器窗口，点击聚光",
        ),
    )
}
