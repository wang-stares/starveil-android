package cn.wangstares.starveil.core

import cn.wangstares.starveil.model.TitleLayer
import kotlin.math.max
import kotlin.math.min

const val TITLE_ANIM_MIN = 0.15
const val TITLE_ANIM_MAX = 1.2
const val TITLE_SIZE_MIN = 2.2
const val TITLE_SIZE_MAX = 18.0
const val TITLE_MIN_LEN = 0.4
const val TITLE_DEFAULT_ANIM_DURATION = 0.45
const val TITLE_DEFAULT_BG = "#0B1220"

/** 与桌面 src/lib/titles.ts、Rust exporter 共用的动画常量。 */
const val TITLE_SCALE_FROM = 0.86
const val TITLE_SCALE_EXIT_TO = 0.86
const val TITLE_RISE_EM = 0.55
const val TITLE_RISE_EXIT_EM = 0.35

data class TitleOption(val value: String, val label: String)

val TITLE_ENTER_OPTIONS = listOf(
    TitleOption("none", "无"),
    TitleOption("fade", "淡入"),
    TitleOption("rise", "上浮"),
    TitleOption("scale", "缩放"),
)

val TITLE_EXIT_OPTIONS = listOf(
    TitleOption("none", "无"),
    TitleOption("fade", "淡出"),
    TitleOption("rise", "上浮"),
    TitleOption("scale", "缩放"),
)

val TITLE_ALIGN_OPTIONS = listOf(
    TitleOption("left", "左对齐"),
    TitleOption("center", "居中"),
    TitleOption("right", "右对齐"),
)

data class TitlePreset(
    val id: String,
    val name: String,
    val blurb: String,
    val text: String,
    val subtext: String,
    val x: Double,
    val y: Double,
    val size: Double,
    val color: String,
    val bgColor: String,
    val bgOpacity: Double,
    val bold: Boolean,
    val align: String,
    val enter: String,
    val exit: String,
    val animDuration: Double,
)

val TITLE_PRESETS = listOf(
    TitlePreset(
        id = "hero",
        name = "居中大标题",
        blurb = "大字上浮 · 开场点题",
        text = "在这里输入标题",
        subtext = "一句话补充说明",
        x = 50.0, y = 40.0, size = 8.4,
        color = "#FFFFFF", bgColor = TITLE_DEFAULT_BG, bgOpacity = 0.0,
        bold = true, align = "center", enter = "rise", exit = "fade", animDuration = 0.45,
    ),
    TitlePreset(
        id = "lower",
        name = "左下标语",
        blurb = "深色底条 · 讲解字幕",
        text = "一句话重点",
        subtext = "补充说明文字",
        x = 28.0, y = 80.0, size = 4.8,
        color = "#FFFFFF", bgColor = TITLE_DEFAULT_BG, bgOpacity = 70.0,
        bold = true, align = "left", enter = "rise", exit = "fade", animDuration = 0.42,
    ),
    TitlePreset(
        id = "tag",
        name = "角标标签",
        blurb = "圆角小标 · 缩放弹出",
        text = "星幕小课堂",
        subtext = "",
        x = 17.0, y = 12.0, size = 3.3,
        color = "#FFFFFF", bgColor = "#14265A", bgOpacity = 82.0,
        bold = true, align = "center", enter = "scale", exit = "fade", animDuration = 0.32,
    ),
    TitlePreset(
        id = "quote",
        name = "底部金句",
        blurb = "居中金句 · 缩放强调",
        text = "把这一刻，留在星幕里",
        subtext = "",
        x = 50.0, y = 83.0, size = 5.6,
        color = "#FFFFFF", bgColor = TITLE_DEFAULT_BG, bgOpacity = 0.0,
        bold = true, align = "center", enter = "scale", exit = "fade", animDuration = 0.4,
    ),
)

data class TitleSpot(val label: String, val x: Double, val y: Double)

/** 九宫格快速定位：左侧 / 顶部位置留出边距，避免文字贴边。 */
val TITLE_SPOTS = listOf(
    TitleSpot("左上", 20.0, 16.0),
    TitleSpot("上中", 50.0, 14.0),
    TitleSpot("右上", 80.0, 16.0),
    TitleSpot("左中", 20.0, 50.0),
    TitleSpot("居中", 50.0, 44.0),
    TitleSpot("右中", 80.0, 50.0),
    TitleSpot("左下", 24.0, 82.0),
    TitleSpot("下中", 50.0, 84.0),
    TitleSpot("右下", 76.0, 82.0),
)

fun titlePreset(id: String): TitlePreset = TITLE_PRESETS.firstOrNull { it.id == id } ?: TITLE_PRESETS[0]

fun TitlePreset.applyStyleTo(t: TitleLayer): TitleLayer = t.copy(
    x = x, y = y, size = size, color = color, bgColor = bgColor, bgOpacity = bgOpacity,
    bold = bold, align = align, enter = enter, exit = exit, animDuration = animDuration,
)

/** 用预设新建一条标题，自动落在 [0, total] 内并至少保留 0.4 秒。 */
fun buildTitleFromPreset(presetId: String, id: String, start: Double, total: Double, text: String? = null): TitleLayer {
    val preset = titlePreset(presetId)
    val safeTotal = max(total, TITLE_MIN_LEN)
    val s = start.coerceIn(0.0, max(0.0, safeTotal - TITLE_MIN_LEN))
    val e = min(safeTotal, max(s + TITLE_MIN_LEN, s + 3.2))
    return TitleLayer(
        id = id,
        text = text ?: preset.text,
        subtext = preset.subtext,
        start = s,
        end = e,
        x = preset.x,
        y = preset.y,
        size = preset.size,
        color = preset.color,
        bgColor = preset.bgColor,
        bgOpacity = preset.bgOpacity,
        bold = preset.bold,
        align = preset.align,
        enter = preset.enter,
        exit = preset.exit,
        animDuration = preset.animDuration,
    )
}

/** 套用另一个预设的外观，只改样式，保留文字与起止时间。 */
fun applyTitlePresetStyle(title: TitleLayer, presetId: String): TitleLayer = titlePreset(presetId).applyStyleTo(title)

private fun easeOutCubic(p: Double): Double {
    val q = 1.0 - p
    return 1.0 - q * q * q
}

private fun easeInCubic(p: Double): Double = p * p * p

data class TitleAnimState(
    val alpha: Double,
    /** 竖直偏移，单位为主标题字号（em）；正值向下。 */
    val dyEm: Double,
    val scale: Double,
)

/**
 * 标题在时间 time 的动画状态；不在标题区间或完全透明时返回 null。
 * 与桌面预览 drawTitleLayer、Rust 导出器 title_anim_state 使用同一套公式。
 */
fun titleAnimState(title: TitleLayer, time: Double): TitleAnimState? {
    if (time < title.start || time > title.end) return null
    val dur = (if (title.animDuration.isFinite()) title.animDuration else TITLE_DEFAULT_ANIM_DURATION)
        .coerceIn(TITLE_ANIM_MIN, TITLE_ANIM_MAX)
    val enterP = ((time - title.start) / dur).coerceIn(0.0, 1.0)
    val exitR = ((title.end - time) / dur).coerceIn(0.0, 1.0)
    var alpha = 1.0
    var dyEm = 0.0
    var scale = 1.0

    when (title.enter) {
        "fade" -> alpha *= enterP
        "rise" -> {
            val a = easeOutCubic(enterP)
            alpha *= a
            dyEm += (1.0 - a) * TITLE_RISE_EM
        }
        "scale" -> {
            val a = easeOutCubic(enterP)
            alpha *= a
            scale *= TITLE_SCALE_FROM + (1.0 - TITLE_SCALE_FROM) * a
        }
    }

    val k = easeInCubic((1.0 - exitR).coerceIn(0.0, 1.0))
    when (title.exit) {
        "fade" -> alpha *= 1.0 - k
        "rise" -> {
            alpha *= 1.0 - k
            dyEm -= TITLE_RISE_EXIT_EM * k
        }
        "scale" -> {
            alpha *= 1.0 - k
            scale *= 1.0 - (1.0 - TITLE_SCALE_EXIT_TO) * k
        }
    }

    val a = alpha.coerceIn(0.0, 1.0)
    if (a <= 0.001) return null
    return TitleAnimState(alpha = a, dyEm = dyEm, scale = max(0.05, scale))
}

private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")
private val TITLE_ANIMS = setOf("none", "fade", "rise", "scale")
private val TITLE_ALIGNS = setOf("left", "center", "right")

/** 规整一条标题：时间夹在成片内、数值限幅、颜色与枚举兜底；时间无效时返回 null。 */
fun sanitizeTitle(raw: TitleLayer, total: Double): TitleLayer? {
    val safeTotal = max(0.0, total)
    val start = (if (raw.start.isFinite()) raw.start else 0.0).coerceIn(0.0, safeTotal)
    val end = (if (raw.end.isFinite()) raw.end else start + 3.0).coerceIn(start, safeTotal)
    if (end - start <= 0.05) return null
    return TitleLayer(
        id = raw.id.ifEmpty { "ttl" },
        text = raw.text,
        subtext = raw.subtext,
        start = start,
        end = end,
        x = (if (raw.x.isFinite()) raw.x else 50.0).coerceIn(0.0, 100.0),
        y = (if (raw.y.isFinite()) raw.y else 40.0).coerceIn(0.0, 100.0),
        size = (if (raw.size.isFinite()) raw.size else 6.0).coerceIn(TITLE_SIZE_MIN, TITLE_SIZE_MAX),
        color = if (HEX_COLOR.matches(raw.color)) raw.color else "#FFFFFF",
        bgColor = if (HEX_COLOR.matches(raw.bgColor)) raw.bgColor else TITLE_DEFAULT_BG,
        bgOpacity = (if (raw.bgOpacity.isFinite()) raw.bgOpacity else 0.0).coerceIn(0.0, 100.0),
        bold = raw.bold,
        align = if (raw.align in TITLE_ALIGNS) raw.align else "center",
        enter = if (raw.enter in TITLE_ANIMS) raw.enter else "rise",
        exit = if (raw.exit in TITLE_ANIMS) raw.exit else "fade",
        animDuration = (if (raw.animDuration.isFinite()) raw.animDuration else TITLE_DEFAULT_ANIM_DURATION)
            .coerceIn(TITLE_ANIM_MIN, TITLE_ANIM_MAX),
    )
}
