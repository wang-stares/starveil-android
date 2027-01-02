package cn.wangstares.starveil.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.core.CROP_PRESETS
import cn.wangstares.starveil.core.ENTER_ANIMATIONS
import cn.wangstares.starveil.core.EXIT_ANIMATIONS
import cn.wangstares.starveil.core.FULL_CROP
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.core.TITLE_ANIM_MAX
import cn.wangstares.starveil.core.TITLE_ANIM_MIN
import cn.wangstares.starveil.core.TITLE_ENTER_OPTIONS
import cn.wangstares.starveil.core.TITLE_EXIT_OPTIONS
import cn.wangstares.starveil.core.TITLE_PRESETS
import cn.wangstares.starveil.core.TITLE_SIZE_MAX
import cn.wangstares.starveil.core.TITLE_SIZE_MIN
import cn.wangstares.starveil.core.TITLE_SPOTS
import cn.wangstares.starveil.core.TRANSITIONS
import cn.wangstares.starveil.core.UserPresets
import cn.wangstares.starveil.core.applyTitlePresetStyle
import cn.wangstares.starveil.core.assetAt
import cn.wangstares.starveil.core.projectAssets
import cn.wangstares.starveil.core.buildZoomSessions
import cn.wangstares.starveil.core.clipSpeed
import cn.wangstares.starveil.core.cropForAspect
import cn.wangstares.starveil.core.defaultAnimation
import cn.wangstares.starveil.core.defaultSegment
import cn.wangstares.starveil.core.defaultTransition
import cn.wangstares.starveil.core.effectiveTransitionDuration
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.editor.sourceToTimeline
import cn.wangstares.starveil.model.CropRect
import cn.wangstares.starveil.model.ScenePreset
import cn.wangstares.starveil.model.ScenePresets
import kotlin.math.max
import kotlin.math.min
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.LabeledSlider
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.components.StarSwitch
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.theme.StarColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/* ============================== 通用小件 ============================== */

@Composable
fun ActionChip(modifier: Modifier, glyph: GlyphKind, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph(glyph, tint = if (enabled) StarColors.Violet300 else StarColors.TextMuted, size = 19.dp)
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (enabled) StarColors.TextPrimary else StarColors.TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun SmallChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = StarColors.Violet300,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(StarColors.AccentSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        maxLines = 1,
    )
}

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun fmt2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

/** 三列一组的多选按钮，用于转场 / 动画 / 裁剪比例等片段级开关。 */
@Composable
private fun PickRows(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    options.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { (id, label) ->
                val active = id == selected
                Box(
                    Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                        .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(10.dp))
                        .clickable { onPick(id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (active) StarColors.AccentText else StarColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(5.dp))
    }
}

/* ============================== 剪辑面板 ============================== */

@Composable
fun EditSheetContent(state: EditorState, toast: (String) -> Unit) {
    val p = state.project
    val segCount = p.segments.size
    val segIdx = p.segments.indexOfFirst { it.id == state.selectedSegmentId }.let { if (it < 0) 0 else it }
    val seg = p.segments.getOrNull(segIdx)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(Modifier.weight(1f), GlyphKind.Scissors, "分割") {
                val before = state.project.segments.size
                state.splitAtPlayhead()
                toast(if (state.project.segments.size > before) "已在播放头分割片段" else "播放头太靠近片段边缘，无法分割")
            }
            ActionChip(Modifier.weight(1f), GlyphKind.Trash, "删除片段", enabled = segCount > 1) {
                state.deleteSelectedSegment()
                toast("已删除片段，可点右上角撤销")
            }
            ActionChip(Modifier.weight(1f), GlyphKind.Marker, "打标记") {
                if (state.duration > 0) {
                    state.addMarker()
                    toast("已在播放头打上标记")
                }
            }
        }

        if (seg != null) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("选中片段 ${segIdx + 1} / $segCount", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${timeShort(seg.start)} → ${timeShort(seg.end)}", color = StarColors.Violet300, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("修剪", color = StarColors.TextMuted, fontSize = 11.5.sp)
                    SmallChip("片头到播放头") {
                        state.trimSelected("left")
                        toast("已把片段片头修剪到播放头")
                    }
                    SmallChip("片尾到播放头") {
                        state.trimSelected("right")
                        toast("已把片段片尾修剪到播放头")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("在时间线上直接拖动片段两端的白色手柄也能修剪，松手才记一步撤销。", color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        // ---------------- 片段变换（变速 / 裁剪 / 旋转 / 动画 / 转场） ----------------
        if (seg != null) {
            val speed = clipSpeed(seg)
            val asset = assetAt(p, seg.assetIndex)
            val sourceAspect = if (asset.height > 0) asset.width.toDouble() / asset.height.toDouble() else 16.0 / 9.0
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("片段变换", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    SmallChip("重置") {
                        val id = seg.id
                        state.mutate { proj ->
                            proj.copy(segments = proj.segments.map { s ->
                                if (s.id == id) defaultSegment(s.id, s.start, s.end) else s
                            })
                        }
                        toast("已重置选中片段的变速、裁剪、旋转、动画与转场")
                    }
                }
                Spacer(Modifier.height(8.dp))
                LabeledSlider(
                    "变速（保音高）",
                    if (abs(speed - 1.0) < 0.01) "1.00×" else String.format(Locale.US, "%.2f×", speed),
                    speed.toFloat().coerceIn(0.25f, 4f), 0.25f..4f,
                    { v -> state.updateSelectedSegment { it.copy(speed = v.toDouble().coerceIn(0.25, 4.0)) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0).forEach { sp ->
                        val active = abs(speed - sp) < 0.01
                        Box(
                            Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                                .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(9.dp))
                                .clickable { state.updateSelectedSegment { it.copy(speed = sp) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (sp == sp.toInt().toDouble()) "${sp.toInt()}×" else "${sp}×",
                                color = if (active) StarColors.AccentText else StarColors.TextSecondary,
                                fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("裁剪比例", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                val crop = seg.crop
                // 判断当前裁剪是否接近某个比例预设，用于高亮
                val activePreset = CROP_PRESETS.firstOrNull { preset ->
                    val target = if (preset.id == "original") FULL_CROP else cropForAspect(preset.id, sourceAspect)
                    abs(target.w - crop.w) < 0.015 && abs(target.h - crop.h) < 0.015
                }?.id ?: ""
                PickRows(CROP_PRESETS.map { it.id to it.label }, activePreset) { id ->
                    state.updateSelectedCrop { cropForAspect(id, sourceAspect) }
                }
                if (crop.w < 0.995) {
                    LabeledSlider(
                        "水平取景",
                        "${(crop.x.coerceIn(0.0, 1.0 - crop.w) / (1.0 - crop.w) * 100).roundToInt()}%",
                        (crop.x.coerceIn(0.0, 1.0 - crop.w) / (1.0 - crop.w)).toFloat(), 0f..1f,
                        { v -> state.updateSelectedCrop { it.copy(x = v.toDouble() * (1.0 - it.w)) } },
                    )
                }
                if (crop.h < 0.995) {
                    LabeledSlider(
                        "垂直取景",
                        "${(crop.y.coerceIn(0.0, 1.0 - crop.h) / (1.0 - crop.h) * 100).roundToInt()}%",
                        (crop.y.coerceIn(0.0, 1.0 - crop.h) / (1.0 - crop.h)).toFloat(), 0f..1f,
                        { v -> state.updateSelectedCrop { it.copy(y = v.toDouble() * (1.0 - it.h)) } },
                    )
                }
                if (crop.w < 0.995 || crop.h < 0.995 || abs(crop.x) > 1e-4 || abs(crop.y) > 1e-4) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("裁剪框 ${(crop.w * 100).roundToInt()}% × ${(crop.h * 100).roundToInt()}%", color = StarColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        SmallChip("还原裁剪") { state.updateSelectedCrop { FULL_CROP } }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LabeledSlider(
                    "旋转",
                    "${seg.rotation.roundToInt()}°",
                    seg.rotation.toFloat().coerceIn(-45f, 45f), -45f..45f,
                    { v -> state.updateSelectedSegment { it.copy(rotation = v.toDouble().coerceIn(-45.0, 45.0)) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("快捷角度", color = StarColors.TextMuted, fontSize = 11.sp)
                    listOf(-30.0, -15.0, 0.0, 15.0, 30.0).forEach { deg ->
                        val active = abs(seg.rotation - deg) < 0.5
                        Box(
                            Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                                .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(9.dp))
                                .clickable { state.updateSelectedSegment { it.copy(rotation = deg) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${deg.roundToInt()}°", color = if (active) StarColors.AccentText else StarColors.TextSecondary, fontSize = 10.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("入场动画", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                PickRows(ENTER_ANIMATIONS.map { it.id to it.label }, seg.enter.type) { id ->
                    state.updateSelectedSegment { it.copy(enter = defaultAnimation(id)) }
                }
                if (seg.enter.type != "none") {
                    LabeledSlider(
                        "入场时长", String.format(Locale.US, "%.2fs", seg.enter.duration),
                        seg.enter.duration.toFloat().coerceIn(0.2f, 2f), 0.2f..2f,
                        { v -> state.updateSelectedSegment { it.copy(enter = it.enter.copy(duration = v.toDouble().coerceIn(0.2, 2.0))) } },
                    )
                }
                Text("出场动画", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                PickRows(EXIT_ANIMATIONS.map { it.id to it.label }, seg.exit.type) { id ->
                    state.updateSelectedSegment { it.copy(exit = defaultAnimation(id)) }
                }
                if (seg.exit.type != "none") {
                    LabeledSlider(
                        "出场时长", String.format(Locale.US, "%.2fs", seg.exit.duration),
                        seg.exit.duration.toFloat().coerceIn(0.2f, 2f), 0.2f..2f,
                        { v -> state.updateSelectedSegment { it.copy(exit = it.exit.copy(duration = v.toDouble().coerceIn(0.2, 2.0))) } },
                    )
                }
            }

            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("片头转场", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (segIdx == 0) {
                        Pill("首段无转场", color = StarColors.TextMuted, background = StarColors.Panel)
                    } else {
                        val eff = effectiveTransitionDuration(p.segments, segIdx)
                        Pill(
                            if (eff > 0.0) "实际 ${String.format(Locale.US, "%.2fs", eff)}" else "未启用",
                            color = if (eff > 0.0) StarColors.AccentText else StarColors.TextMuted,
                            background = if (eff > 0.0) StarColors.AccentSoft else StarColors.Panel,
                        )
                    }
                }
                if (segIdx == 0) {
                    Spacer(Modifier.height(6.dp))
                    Text("转场属于后一段的片头：请选中第二段及之后的片段来设置切入转场（与上一段重叠播放）。", color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                } else {
                    Spacer(Modifier.height(6.dp))
                    PickRows(TRANSITIONS.map { it.id to it.label }, if (seg.transition.type == "none") "none" else seg.transition.type) { id ->
                        state.setSelectedTransition(id)
                    }
                    if (seg.transition.type != "none") {
                        LabeledSlider(
                            "转场时长", String.format(Locale.US, "%.2fs", seg.transition.duration),
                            seg.transition.duration.toFloat().coerceIn(0.2f, 1.5f), 0.2f..1.5f,
                            { v -> state.updateSelectedSegment { it.copy(transition = it.transition.copy(duration = v.toDouble().coerceIn(0.2, 1.5))) } },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.3, 0.5, 0.8, 1.0).forEach { d ->
                                val active = abs(seg.transition.duration - d) < 0.01
                                Box(
                                    Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(9.dp))
                                        .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                                        .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(9.dp))
                                        .clickable { state.updateSelectedSegment { it.copy(transition = it.transition.copy(duration = d)) } },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${d}s", color = if (active) StarColors.AccentText else StarColors.TextSecondary, fontSize = 10.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("时长会按相邻两段时长的一半自动限幅；时间线上两段之间会出现转场标记。", color = StarColors.TextMuted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    }
                }
            }
        }

        // ---------------- 标记 ----------------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("标记", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Spacer(Modifier.width(8.dp))
            Pill("${p.markers.size} 个", color = StarColors.Amber, background = Color(0x1F9A5C00))
        }
        if (p.markers.isEmpty()) {
            Text("还没有标记。把播放头停到想记住的位置，点上面的「打标记」。", color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
        } else {
            p.markers.forEachIndexed { i, m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(StarColors.Panel)
                        .border(1.dp, StarColors.Line, RoundedCornerShape(13.dp))
                        .clickable { state.jumpTo(m.t) }
                        .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(GlyphKind.Marker, tint = StarColors.Amber, size = 14.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("标记 ${i + 1} · ${timeShort(m.t)}", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).clickable { state.deleteMarker(m.id) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
            }
        }

        // ---------------- 聚焦点（点击记录 + 手动缩放点） ----------------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("聚焦点", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Spacer(Modifier.width(8.dp))
            Pill("${p.clicks.count { it.enabled }} / ${p.clicks.size} 参与运镜", color = StarColors.AccentText, background = StarColors.AccentSoft)
            Spacer(Modifier.weight(1f))
            SmallChip("＋ 播放头居中点") {
                if (state.addZoomPointAtPlayhead()) toast("已在播放头加一个居中聚焦点") else toast("当前没有可用画面")
            }
        }
        Text("每个聚焦点会在它的时刻生成一次推近。开关控制是否参与运镜，点一行可跳到那个时刻。", color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
        if (p.clicks.isEmpty()) {
            Text(
                "这个视频还没有点击记录（录制时未开启触控观察，或是导入的视频）。可以点右上角加一个居中聚焦点，或到「运镜」面板里开启「在预览上点选聚焦点」。",
                color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
            )
        } else {
            p.clicks.forEachIndexed { i, c ->
                val tl = sourceToTimeline(p.segments, c.t, c.assetIndex)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(StarColors.Panel)
                        .border(1.dp, StarColors.Line, RoundedCornerShape(13.dp))
                        .clickable { tl?.let { state.jumpTo(it) } }
                        .padding(start = 9.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(if (c.enabled) StarColors.AccentSoft else Color(0xFFF0F2F6)),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", color = if (c.enabled) StarColors.Violet300 else StarColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                        Text(
                            if (tl != null) timeShort(tl) else "已剪掉 · 源 ${timeShort(c.t)}",
                            color = if (tl != null) StarColors.TextPrimary else StarColors.TextMuted,
                            fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                        )
                        Text(String.format(Locale.US, "位置 %.0f%% · %.0f%%", c.x * 100, c.y * 100), color = StarColors.TextMuted, fontSize = 10.5.sp)
                    }
                    StarSwitch(checked = c.enabled, onCheckedChange = { state.toggleClick(c.id) }, modifier = Modifier.scale(0.78f))
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).clickable { state.deleteClick(c.id) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/* ============================== 运镜面板 ============================== */

private data class ZoomQuick(val name: String, val sub: String, val scale: Double, val dwell: Double, val easing: String)

private val ZOOM_QUICK = listOf(
    ZoomQuick("讲解型", "1.8× · 3.2s", 1.8, 3.2, "gentle"),
    ZoomQuick("教程型", "1.9× · 2.4s", 1.9, 2.4, "silky"),
    ZoomQuick("快节奏", "2.1× · 1.6s", 2.1, 1.6, "snappy"),
)

@Composable
fun MotionSheetContent(
    state: EditorState,
    focusMode: Boolean,
    onToggleFocus: () -> Unit,
    toast: (String) -> Unit,
) {
    val z = state.project.zoom
    val sessions = projectAssets(state.project).indices.flatMap { buildZoomSessions(state.project.clicks, z, it) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp)) {
            SwitchRow(
                "自动运镜",
                if (z.mode == "push") "按成片时间整片缓慢推进，不依赖点击" else "点击时推近到焦点，停留后平滑回落",
                z.enabled,
                { v -> state.updateZoom { it.copy(enabled = v) } },
            )
        }
        if (!z.enabled) {
            Text("已关闭：成片保持 1.0× 全局视图，场景画布、点击涟漪与字幕仍然生效。", color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp)
        } else {
            SectionLabel("运镜风格")
            Segmented(
                listOf("classic" to "经典推近", "flow" to "流动跟随", "push" to "缓慢推进"),
                z.mode,
                { m ->
                    state.updateZoom { cur ->
                        val nextScale = when {
                            m == "push" -> if (cur.scale < 1.02 || cur.scale > 1.8) 1.12 else cur.scale
                            cur.scale < 1.2 -> 1.9
                            else -> cur.scale
                        }
                        cur.copy(mode = m, scale = nextScale)
                    }
                },
                Modifier.fillMaxWidth(),
            )
            if (z.mode == "push") {
                GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                    LabeledSlider("缓慢推进倍率", fmt2(z.scale) + "×", z.scale.toFloat(), 1.02f..1.8f, { v ->
                        state.updateZoom { it.copy(scale = v.toDouble()) }
                    })
                    Text(
                        "从片头 1.00× 平滑推进到片尾倍率，适合讲解、开箱和氛围感成片，不需要逐个点聚焦点。",
                        color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                    )
                }
            } else {
                SectionLabel("运镜节奏")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZOOM_QUICK.forEach { q ->
                        val active = abs(z.scale - q.scale) < 0.01 && abs(z.dwell - q.dwell) < 0.01 && z.easing == q.easing
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                                .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(14.dp))
                                .clickable { state.updateZoom { it.copy(scale = q.scale, dwell = q.dwell, easing = q.easing) } }
                                .padding(vertical = 9.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(q.name, color = if (active) StarColors.AccentText else StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(q.sub, color = StarColors.TextMuted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                SectionLabel("缓动曲线")
                Segmented(
                    listOf("silky" to "丝滑", "snappy" to "迅捷", "gentle" to "柔和"),
                    z.easing,
                    { e -> state.updateZoom { it.copy(easing = e) } },
                    Modifier.fillMaxWidth(),
                )
                GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                    LabeledSlider("放大倍率", fmt1(z.scale) + "×", z.scale.toFloat(), 1.2f..3f, { v ->
                        state.updateZoom { it.copy(scale = v.toDouble()) }
                    })
                    LabeledSlider("停留时长", fmt1(z.dwell) + " 秒", z.dwell.toFloat(), 0.6f..5f, { v ->
                        state.updateZoom { it.copy(dwell = v.toDouble()) }
                    })
                }
            }
        }

        if (z.mode == "push") {
            SectionLabel("本片运镜")
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
                Text(
                    if (z.enabled) "整片缓慢推进 · ${fmt2(z.scale)}×" else "缓慢推进已关闭，成片保持 1.0× 全局视图。",
                    color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "缓慢推进不使用聚焦点；想按点击推近，请切回「经典推近」或「流动跟随」。",
                    color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                )
            }
        } else {
        SectionLabel("手动聚焦")
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(StarColors.AccentSoft), contentAlignment = Alignment.Center) {
                    Glyph(GlyphKind.Focus, tint = StarColors.Violet300, size = 17.dp)
                }
                Column(Modifier.weight(1f).padding(start = 9.dp)) {
                    Text("在预览上点选聚焦点", color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("打开后在预览画面里点一下，就会在当前时刻落一个聚焦点，自动生成一次推近。", color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(
                    text = if (focusMode) "结束点选" else "开始点选",
                    onClick = onToggleFocus,
                    height = 36.dp,
                    contentColor = if (focusMode) StarColors.AccentText else StarColors.TextPrimary,
                    leading = { Glyph(GlyphKind.Focus, tint = if (focusMode) StarColors.Violet300 else StarColors.TextSecondary, size = 14.dp) },
                    modifier = Modifier.weight(1f),
                )
                GhostButton(
                    text = "播放头居中点",
                    onClick = {
                        if (state.addZoomPointAtPlayhead()) toast("已在播放头加一个居中聚焦点") else toast("当前没有可用画面")
                    },
                    height = 36.dp,
                    leading = { Glyph(GlyphKind.Plus, tint = StarColors.TextSecondary, size = 14.dp) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SectionLabel("本片运镜 · ${sessions.size} 次")
        if (sessions.isEmpty()) {
            Text(
                if (z.enabled) "当前没有可用的聚焦点。在预览上点选一个，或在「剪辑」面板里加一个居中聚焦点。" else "自动运镜已关闭，打开后这里会列出每一次推近。",
                color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
            )
        } else {
            sessions.forEachIndexed { i, s ->
                val startTl = sourceToTimeline(state.project.segments, s.start, s.clicks.firstOrNull()?.assetIndex ?: 0)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(StarColors.Panel)
                        .border(1.dp, StarColors.Line, RoundedCornerShape(13.dp))
                        .clickable { startTl?.let { state.jumpTo(it + 0.05) } }
                        .padding(start = 9.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(StarColors.AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", color = StarColors.Violet300, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                        Text(
                            if (s.clicks.size > 1) "${s.clicks.size} 次点击连续运镜" else "单次点击推近",
                            color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            (startTl?.let { timeShort(it) } ?: "--:--") + " · 停留 ${fmt1(z.dwell)}s",
                            color = StarColors.TextMuted, fontSize = 10.5.sp,
                        )
                    }
                    Text(fmt1(z.scale) + "×", color = StarColors.Violet300, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).clickable {
                            state.deleteZoomSession(s)
                            toast("已删除这次运镜")
                        },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
            }
        }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/* ============================== 标题图层面板 ============================== */

private val TITLE_TEXT_SWATCHES = listOf("#FFFFFF", "#FFE08A", "#BBD3FF", "#7CE0C3", "#FFC97A", "#FF9FB2")
private val TITLE_BG_SWATCHES = listOf("#0B1220", "#14265A", "#2E6BFF", "#1F2937", "#3D2C2F", "#0C3A56")

@Composable
fun TitleSheetContent(state: EditorState, toast: (String) -> Unit) {
    val p = state.project
    val titles = p.titles.sortedBy { it.start }
    var pickerTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // titleId to "color" / "bgColor"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("添加标题图层")
        TITLE_PRESETS.chunked(2).forEach { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowPresets.forEach { preset ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(StarColors.Panel)
                            .border(1.dp, StarColors.Line, RoundedCornerShape(14.dp))
                            .clickable {
                                val created = state.addTitleAtPlayhead(preset.id)
                                toast(if (created != null) "已添加「${preset.name}」，直接改文字就行" else "时间线太短，暂时无法添加标题")
                            }
                            .padding(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(StarColors.AccentSoft),
                            contentAlignment = Alignment.Center,
                        ) { Glyph(GlyphKind.Type, tint = StarColors.Violet300, size = 16.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(preset.name, color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(preset.blurb, color = StarColors.TextMuted, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        SectionLabel("全部标题 · ${titles.size} 条")
        if (titles.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp), shape = RoundedCornerShape(16.dp)) {
                Text("还没有标题图层", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "选上面任意一个样式，就能在播放头加入独立文字标题。标题叠在画面与字幕上方，不改原视频；位置、字号、颜色、底框和入出场动画都能改，并会一起导出到成片。",
                    color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
                )
            }
        }

        titles.forEach { title ->
            val selected = title.id == state.selectedTitleId
            val titleId = title.id
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) StarColors.AccentSoft else StarColors.Panel)
                    .border(1.dp, if (selected) StarColors.Violet400.copy(alpha = 0.75f) else StarColors.Line, RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { state.selectTitle(title.id) },
                ) {
                    Box(
                        Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(StarColors.AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Text("T", color = StarColors.Violet300, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            title.text.lineSequence().firstOrNull().orEmpty().ifBlank { "（空标题）" },
                            color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text("${timeShort(title.start)} → ${timeShort(title.end)}", color = StarColors.Violet300, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).clickable {
                            state.deleteTitle(title.id)
                            toast("已删除标题")
                        },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }

                if (selected) {
                    CaptionField(title.text, "主标题文字（可换行）", true) { value ->
                        state.updateTitle(titleId) { it.copy(text = value) }
                    }
                    CaptionField(title.subtext, "副标题 / 补充说明（可选）", false) { value ->
                        state.updateTitle(titleId) { it.copy(subtext = value) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 7.dp)) {
                        SmallChip("起点 = 播放头") {
                            val ns = state.t.coerceIn(0.0, state.duration)
                            if (title.end - ns >= 0.1) {
                                state.updateTitle(titleId) { it.copy(start = min(ns, it.end - 0.1)) }
                                toast("标题起点已对齐播放头")
                            } else toast("播放头太靠后，标题至少要留 0.1 秒")
                        }
                        SmallChip("终点 = 播放头") {
                            val ne = state.t.coerceIn(0.0, state.duration)
                            if (ne - title.start >= 0.1) {
                                state.updateTitle(titleId) { it.copy(end = max(ne, it.start + 0.1)) }
                                toast("标题终点已对齐播放头")
                            } else toast("播放头太靠前，标题至少要留 0.1 秒")
                        }
                    }
                    val maxDur = max(0.4f, min(8.0, state.duration - title.start).toFloat())
                    if (maxDur > 0.5f) {
                        LabeledSlider(
                            "标题时长",
                            fmt1(title.end - title.start) + " s",
                            (title.end - title.start).toFloat().coerceIn(min(0.4f, maxDur), maxDur),
                            0.4f..maxDur,
                            { v -> state.updateTitle(titleId) { it.copy(end = min(state.duration, it.start + v.toDouble())) } },
                        )
                    }

                    Text("套用样式", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    TITLE_PRESETS.chunked(2).forEach { rowPresets ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowPresets.forEach { preset ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(StarColors.Panel)
                                        .border(1.dp, StarColors.Line, RoundedCornerShape(9.dp))
                                        .clickable {
                                            state.updateTitle(titleId) { applyTitlePresetStyle(it, preset.id) }
                                            toast("已套用「${preset.name}」样式，文字与时间保持不变")
                                        },
                                    contentAlignment = Alignment.Center,
                                ) { Text(preset.name, color = StarColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium) }
                            }
                        }
                    }

                    Text("位置", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    TITLE_SPOTS.chunked(3).forEach { rowSpots ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            rowSpots.forEach { spot ->
                                val active = abs(title.x - spot.x) < 0.6 && abs(title.y - spot.y) < 0.6
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) StarColors.AccentSoft else Color(0xFFF3F5F9))
                                        .border(1.dp, if (active) StarColors.Violet400.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(8.dp))
                                        .clickable { state.updateTitle(titleId) { it.copy(x = spot.x, y = spot.y) } },
                                    contentAlignment = Alignment.Center,
                                ) { Text(spot.label, color = if (active) StarColors.Violet300 else StarColors.TextSecondary, fontSize = 10.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal) }
                            }
                        }
                    }
                    LabeledSlider("水平位置", "${title.x.roundToInt()}%", title.x.toFloat(), 0f..100f, { v -> state.updateTitle(titleId) { it.copy(x = v.toDouble()) } })
                    LabeledSlider("垂直位置", "${title.y.roundToInt()}%", title.y.toFloat(), 0f..100f, { v -> state.updateTitle(titleId) { it.copy(y = v.toDouble()) } })
                    LabeledSlider("字号", fmt1(title.size) + "%", title.size.toFloat(), TITLE_SIZE_MIN.toFloat()..TITLE_SIZE_MAX.toFloat(), { v -> state.updateTitle(titleId) { it.copy(size = v.toDouble()) } })

                    Text("对齐", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Segmented(
                        options = listOf("left" to "左对齐", "center" to "居中", "right" to "右对齐"),
                        selected = title.align,
                        onSelect = { v -> state.updateTitle(titleId) { it.copy(align = v) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow(
                        title = "粗体",
                        subtitle = null,
                        checked = title.bold,
                        onChange = { v -> state.updateTitle(titleId) { it.copy(bold = v) } },
                    )

                    Text("文字颜色", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TITLE_TEXT_SWATCHES.forEach { hex ->
                            val active = title.color.equals(hex, ignoreCase = true)
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex.toColorInt()))
                                    .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                                    .clickable { state.updateTitle(titleId) { it.copy(color = hex) } }
                            )
                        }
                        val customText = runCatching { Color(title.color.toColorInt()) }.getOrNull()
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(customText ?: StarColors.AccentSoft)
                                .border(1.dp, StarColors.Violet400.copy(alpha = 0.7f), CircleShape)
                                .clickable { pickerTarget = titleId to "color" },
                            contentAlignment = Alignment.Center,
                        ) { Glyph(GlyphKind.Palette, tint = if (customText != null && TITLE_TEXT_SWATCHES.none { it.equals(title.color, true) }) Color.White else StarColors.Violet500, size = 12.dp) }
                    }

                    Text("底框颜色", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TITLE_BG_SWATCHES.forEach { hex ->
                            val active = title.bgColor.equals(hex, ignoreCase = true)
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex.toColorInt()))
                                    .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                                    .clickable { state.updateTitle(titleId) { it.copy(bgColor = hex) } }
                            )
                        }
                        val customBg = runCatching { Color(title.bgColor.toColorInt()) }.getOrNull()
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(customBg ?: StarColors.AccentSoft)
                                .border(1.dp, StarColors.Violet400.copy(alpha = 0.7f), CircleShape)
                                .clickable { pickerTarget = titleId to "bgColor" },
                            contentAlignment = Alignment.Center,
                        ) { Glyph(GlyphKind.Palette, tint = if (customBg != null && TITLE_BG_SWATCHES.none { it.equals(title.bgColor, true) }) Color.White else StarColors.Violet500, size = 12.dp) }
                    }
                    LabeledSlider("底框浓度", "${title.bgOpacity.roundToInt()}%", title.bgOpacity.toFloat(), 0f..100f, { v -> state.updateTitle(titleId) { it.copy(bgOpacity = v.toDouble()) } })

                    Text("入场动画", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    Segmented(
                        options = TITLE_ENTER_OPTIONS.map { it.value to it.label },
                        selected = title.enter,
                        onSelect = { v -> state.updateTitle(titleId) { it.copy(enter = v) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("出场动画", color = StarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    Segmented(
                        options = TITLE_EXIT_OPTIONS.map { it.value to it.label },
                        selected = title.exit,
                        onSelect = { v -> state.updateTitle(titleId) { it.copy(exit = v) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LabeledSlider(
                        "动画时长", fmt2(title.animDuration) + " s", title.animDuration.toFloat(),
                        TITLE_ANIM_MIN.toFloat()..TITLE_ANIM_MAX.toFloat(),
                        { v -> state.updateTitle(titleId) { it.copy(animDuration = v.toDouble()) } },
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    val sub = title.subtext.trim()
                    if (sub.isNotEmpty()) {
                        Text(sub, color = StarColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text("${title.enter} 入场 · ${title.exit} 出场 · 字号 ${fmt1(title.size)}%", color = StarColors.TextMuted, fontSize = 10.5.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    val target = pickerTarget
    if (target != null) {
        val item = p.titles.firstOrNull { it.id == target.first }
        if (item != null) {
            val isText = target.second == "color"
            ColorPickerDialog(
                initialHex = if (isText) item.color else item.bgColor,
                title = if (isText) "标题文字颜色" else "标题底框颜色",
                extraSwatches = if (isText) TITLE_TEXT_SWATCHES else TITLE_BG_SWATCHES,
                onDismiss = { pickerTarget = null },
                onConfirm = { hex ->
                    state.updateTitle(item.id) { if (isText) it.copy(color = hex) else it.copy(bgColor = hex) }
                    pickerTarget = null
                    toast(if (isText) "标题文字颜色已改为 $hex" else "标题底框颜色已改为 $hex")
                },
            )
        }
    }
}

/* ============================== 字幕面板 ============================== */

@Composable
fun CaptionSheetContent(state: EditorState, onImportSrt: () -> Unit, onExportSrt: () -> Unit, toast: (String) -> Unit) {
    val p = state.project
    val scene = p.scene
    var colorPicker by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    val captionColors = listOf("#FFFFFF", "#EAF2FF", "#BBD3FF", "#8FB3FF", "#7CE0C3", "#FFC97A")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallChip("＋ 播放头添加") {
                state.addCaptionAtPlayhead()
                toast("已添加字幕，直接改文字就行")
            }
            Spacer(Modifier.weight(1f))
            SmallChip("导入 SRT", onClick = onImportSrt)
            SmallChip("导出 SRT", onClick = { if (p.captions.isEmpty()) toast("还没有字幕可以导出") else onExportSrt() })
        }
        if (p.captions.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp), shape = RoundedCornerShape(14.dp)) {
                Text("批量处理", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CaptionBatchField(findText, "查找文字", Modifier.weight(1f)) { if (it.length <= 40) findText = it }
                    CaptionBatchField(replaceText, "替换为（可留空）", Modifier.weight(1f)) { if (it.length <= 40) replaceText = it }
                    SmallChip("全部替换") {
                        if (findText.isEmpty()) {
                            toast("先填要查找的文字")
                        } else {
                            val count = state.replaceCaptionText(findText, replaceText)
                            toast(if (count > 0) "已替换 $count 处文字" else "没有找到「$findText」")
                            if (count > 0) findText = ""
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("全部字幕整体平移", color = StarColors.TextMuted, fontSize = 10.5.sp)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallChip("−1s") {
                        toast(if (state.shiftCaptions(-1.0)) "全部字幕已前移 1 秒" else "已到开头，无法继续前移")
                    }
                    SmallChip("−0.1s") {
                        toast(if (state.shiftCaptions(-0.1)) "全部字幕已前移 0.1 秒" else "已到开头，无法继续前移")
                    }
                    SmallChip("+0.1s") {
                        toast(if (state.shiftCaptions(0.1)) "全部字幕已后移 0.1 秒" else "已到结尾，无法继续后移")
                    }
                    SmallChip("+1s") {
                        toast(if (state.shiftCaptions(1.0)) "全部字幕已后移 1 秒" else "已到结尾，无法继续后移")
                    }
                }
            }
        }
        if (p.captions.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp), shape = RoundedCornerShape(16.dp)) {
                Text("还没有字幕", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "把播放头移到想出现字幕的位置，点「＋ 播放头添加」；主行写中文，副行写英文或译文，两行都会出现在成片里。也可以导入现成的 SRT，或在时间线上点字幕条直接定位。",
                    color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
                )
            }
        }
        p.captions.forEach { cap ->
            val selected = cap.id == state.selectedCaptionId
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) StarColors.AccentSoft else StarColors.Panel)
                    .border(1.dp, if (selected) StarColors.Violet400.copy(alpha = 0.75f) else StarColors.Line, RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        state.selectedCaptionId = cap.id
                        state.jumpTo(cap.start)
                    },
                ) {
                    Text("${timeShort(cap.start)} → ${timeShort(cap.end)}", color = StarColors.Violet300, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (selected) {
                        Text("已选中 · 点时间可跳转", color = StarColors.TextMuted, fontSize = 10.5.sp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).clickable { state.deleteCaption(cap.id) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
                if (selected) {
                    CaptionField(cap.text, "主行字幕（中文）", true) { state.updateCaption(cap.copy(text = it)) }
                    CaptionField(cap.text2 ?: "", "副行字幕（英文 / 译文，可留空）", false) { state.updateCaption(cap.copy(text2 = it.ifBlank { null })) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 7.dp)) {
                        SmallChip("起点 = 播放头") {
                            val ns = state.t.coerceAtLeast(0.0)
                            if (cap.end - ns >= 0.2) {
                                state.updateCaption(cap.copy(start = ns))
                                toast("字幕起点已对齐播放头")
                            } else toast("播放头太靠后，字幕至少要留 0.2 秒")
                        }
                        SmallChip("终点 = 播放头") {
                            val ne = state.t
                            if (ne - cap.start >= 0.2) {
                                state.updateCaption(cap.copy(end = ne.coerceAtMost(state.duration)))
                                toast("字幕终点已对齐播放头")
                            } else toast("播放头太靠前，字幕至少要留 0.2 秒")
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text(cap.text.ifBlank { "（空字幕）" }, color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!cap.text2.isNullOrBlank()) {
                        Text(cap.text2!!, color = StarColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        SectionLabel("字幕样式")
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            LabeledSlider("字幕字号", fmt1(scene.captionSize), scene.captionSize.toFloat(), 2.4f..7f, { v ->
                state.updateScene { it.copy(captionSize = v.toDouble()) }
            })
            LabeledSlider("字幕底距", fmt1(scene.captionBottom) + "%", scene.captionBottom.toFloat(), 70f..95f, { v ->
                state.updateScene { it.copy(captionBottom = v.toDouble()) }
            })
            LabeledSlider("字幕底框浓度", "${scene.captionBg.roundToInt()}%", scene.captionBg.toFloat(), 0f..100f, { v ->
                state.updateScene { it.copy(captionBg = v.toDouble()) }
            })
            Text("字幕颜色", color = StarColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                captionColors.forEach { hex ->
                    val active = scene.captionColor.equals(hex, ignoreCase = true)
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(hex.toColorInt()))
                            .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                            .clickable { state.updateScene { it.copy(captionColor = hex) } }
                    )
                }
                val isCustom = captionColors.none { it.equals(scene.captionColor, ignoreCase = true) }
                val customValid = runCatching { Color(scene.captionColor.toColorInt()) }.getOrNull()
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isCustom && customValid != null) customValid else StarColors.AccentSoft)
                        .border(if (isCustom) 2.dp else 1.dp, if (isCustom) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                        .clickable { colorPicker = true },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!isCustom) Glyph(GlyphKind.Plus, tint = StarColors.Violet500, size = 13.dp)
                }
            }
            Text(
                if (captionColors.any { it.equals(scene.captionColor, ignoreCase = true) }) "点最右侧的 ＋ 用取色器选任意颜色" else "当前为自定义颜色 ${scene.captionColor}，点最右侧色块可重新取色",
                color = StarColors.TextMuted, fontSize = 10.5.sp, modifier = Modifier.padding(top = 7.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
    }
    if (colorPicker) {
        ColorPickerDialog(
            initialHex = scene.captionColor,
            title = "字幕颜色",
            extraSwatches = captionColors,
            onDismiss = { colorPicker = false },
            onConfirm = { hex ->
                state.updateScene { it.copy(captionColor = hex) }
                colorPicker = false
                toast("字幕颜色已改为 $hex")
            },
        )
    }
}

@Composable
private fun CaptionBatchField(value: String, placeholder: String, modifier: Modifier = Modifier, onValueChange: (String) -> Unit) {
    Box(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFFF6F8FB))
            .border(1.dp, StarColors.Line, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = StarColors.TextMuted, fontSize = 10.5.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = StarColors.TextPrimary, fontSize = 11.5.sp),
            cursorBrush = SolidColor(StarColors.Violet400),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CaptionField(value: String, placeholder: String, strong: Boolean, onValueChange: (String) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF6F8FB))
            .border(1.dp, StarColors.Line, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(
                color = if (strong) StarColors.TextPrimary else StarColors.TextSecondary,
                fontSize = if (strong) 14.sp else 12.5.sp,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            ),
            cursorBrush = SolidColor(StarColors.Violet400),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, color = StarColors.TextMuted, fontSize = if (strong) 13.5.sp else 12.sp)
                }
                inner()
            },
        )
    }
}

/* ============================== 画布面板 ============================== */

private data class BgPreset(val name: String, val from: String, val to: String, val angle: Double)

private val BACKGROUNDS = listOf(
    BgPreset("星夜蓝", "#22397D", "#080D1F", 160.0),
    BgPreset("极光青", "#0C3A56", "#101A3B", 140.0),
    BgPreset("月白", "#F1F5FF", "#D6E2FA", 160.0),
    BgPreset("靛紫雾", "#35275F", "#0C0F24", 155.0),
    BgPreset("墨黑", "#12141C", "#05060B", 180.0),
    BgPreset("暖栗", "#3D2C2F", "#130E12", 160.0),
)

private val START_COLORS = listOf("#0B1026", "#22397D", "#2E6BFF", "#35275F", "#0C3A56", "#12141C", "#5B2B3A", "#3D2C2F")
private val END_COLORS = listOf("#05060B", "#080D1F", "#0C0F24", "#101A3B", "#D6E2FA", "#EDF3FF", "#130E12", "#F4F7FF")

@Composable
fun SceneSheetContent(state: EditorState, toast: (String) -> Unit = {}) {
    val scene = state.project.scene
    val ctx = LocalContext.current
    var userPresets by remember { mutableStateOf(UserPresets.load(ctx)) }
    var savePresetOpen by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<String?>(null) } // "from" / "to"
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching { ProjectStore(ctx).importBackgroundImage(state.project.id, uri) }
                .onSuccess { file ->
                    state.updateScene { it.copy(bgImage = file) }
                    toast("已更换背景图片，自动铺满画布")
                }
                .onFailure { toast(it.message ?: "导入背景图片失败") }
        }
    }
    val sceneKey = scene.copy(
        bgImage = "", filterId = "none",
        brightness = 0.0, contrast = 0.0, saturation = 0.0, hue = 0.0,
        flipH = false, flipV = false,
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("画幅比例")
        val ratioRows = listOf(
            listOf("16:9", "9:16", "1:1", "4:3"),
            listOf("3:4", "21:9", "2.39:1", "1:2.39"),
        )
        ratioRows.forEach { row ->
            Segmented(
                row.map { it to it },
                if (scene.ratio in row) scene.ratio else "",
                { r -> state.updateScene { it.copy(ratio = r) } },
                Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
        }

        SectionLabel("样机外框")
        val frameChoices = listOf(
            "none" to "无外框", "window-light" to "浅色窗口", "window-dark" to "深色窗口", "browser-light" to "浅色浏览器",
            "browser-dark" to "深色浏览器", "phone" to "手机样机", "tablet" to "平板样机",
        )
        frameChoices.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (id, label) ->
                    val active = scene.frame == id
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                            .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(12.dp))
                            .clickable { state.updateScene { it.copy(frame = id) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (active) StarColors.AccentText else StarColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(6.dp))
        }

        SectionLabel("画面方向")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("水平镜像" to scene.flipH, "垂直翻转" to scene.flipV).forEachIndexed { idx, (label, on) ->
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) StarColors.AccentSoft else StarColors.Panel)
                        .border(1.dp, if (on) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(12.dp))
                        .clickable {
                            state.updateScene {
                                if (idx == 0) it.copy(flipH = !it.flipH) else it.copy(flipV = !it.flipV)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) StarColors.AccentText else StarColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("场景预设", Modifier.weight(1f))
            Text("我的预设 ${userPresets.size}", color = StarColors.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
            SmallChip("＋ 存为预设") { savePresetOpen = true }
        }
        ScenePresets.all.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    PresetTile(preset, active = preset.scene.copy(bgImage = "", filterId = "none", brightness = 0.0, contrast = 0.0, saturation = 0.0, hue = 0.0, flipH = false, flipV = false) == sceneKey, onClick = {
                        state.applyPreset(preset)
                        toast("已套用「${preset.name}」")
                    }, modifier = Modifier.weight(1f))
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (userPresets.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 13.dp, vertical = 10.dp), shape = RoundedCornerShape(14.dp)) {
                Text(
                    "调好背景、留白、圆角与画幅后，点右上角「＋ 存为预设」，就能把自己的风格存下来，下次一键套用。",
                    color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                )
            }
        } else {
            userPresets.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { preset ->
                        PresetTile(
                            preset, active = preset.scene.copy(bgImage = "", filterId = "none", brightness = 0.0, contrast = 0.0, saturation = 0.0, hue = 0.0, flipH = false, flipV = false) == sceneKey,
                            onClick = {
                                state.applyPreset(preset)
                                toast("已套用「${preset.name}」")
                            },
                            onDelete = {
                                val next = userPresets.filterNot { it.id == preset.id }
                                if (UserPresets.save(ctx, next)) {
                                    userPresets = next
                                    toast("已删除预设「${preset.name}」")
                                } else toast("删除失败，请重试")
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        SectionLabel("背景")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BACKGROUNDS.forEach { bg ->
                val active = scene.bgFrom.equals(bg.from, ignoreCase = true) && scene.bgTo.equals(bg.to, ignoreCase = true)
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                        state.updateScene { it.copy(bgName = bg.name, bgFrom = bg.from, bgTo = bg.to, bgAngle = bg.angle, bgImage = "") }
                    }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(bg.from.toColorInt()), Color(bg.to.toColorInt()))))
                            .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                    )
                    Text(bg.name, color = if (active) StarColors.AccentText else StarColors.TextMuted, fontSize = 9.5.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自定义渐变", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (scene.bgName.isBlank()) "自定义渐变" else scene.bgName, color = StarColors.TextMuted, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)) {
                Text("起始色", color = StarColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                SmallChip("取色器") { pickerTarget = "from" }
            }
            ColorDots(START_COLORS, scene.bgFrom) { hex -> state.updateScene { it.copy(bgFrom = hex, bgName = "自定义渐变") } }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)) {
                Text("结束色", color = StarColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                SmallChip("取色器") { pickerTarget = "to" }
            }
            ColorDots(END_COLORS, scene.bgTo) { hex -> state.updateScene { it.copy(bgTo = hex, bgName = "自定义渐变") } }
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("背景图片", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (scene.bgImage.isBlank()) "可选：JPG / PNG，自动铺满画布并居中裁切"
                        else "已使用自定义图片，自动铺满画布；点上方渐变色可切回",
                        color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 2.dp, end = 8.dp),
                    )
                }
                if (scene.bgImage.isNotBlank()) {
                    SmallChip("清除") { state.updateScene { it.copy(bgImage = "") } }
                    Spacer(Modifier.width(6.dp))
                }
                SmallChip(if (scene.bgImage.isBlank()) "选择图片" else "更换图片") { bgLauncher.launch("image/*") }
            }
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            LabeledSlider("留白（内边距）", fmt1(scene.padding) + "%", scene.padding.toFloat(), 0f..10f, { v ->
                state.updateScene { it.copy(padding = v.toDouble()) }
            })
            LabeledSlider("圆角", fmt1(scene.radius) + "%", scene.radius.toFloat(), 0f..8f, { v ->
                state.updateScene { it.copy(radius = v.toDouble()) }
            })
            LabeledSlider("阴影强度", "${scene.shadow.roundToInt()}%", scene.shadow.toFloat(), 0f..90f, { v ->
                state.updateScene { it.copy(shadow = v.toDouble()) }
            })
            LabeledSlider("背景角度", "${scene.bgAngle.roundToInt()}°", scene.bgAngle.toFloat(), 0f..360f, { v ->
                state.updateScene { it.copy(bgAngle = v.toDouble()) }
            })
        }
        SectionLabel("镜头质感")
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), shape = RoundedCornerShape(16.dp)) {
            LabeledSlider("暗角", "${scene.vignette.roundToInt()}%", scene.vignette.toFloat(), 0f..100f, { v ->
                state.updateScene { it.copy(vignette = v.toDouble().coerceIn(0.0, 100.0)) }
            })
            LabeledSlider("胶片颗粒", "${scene.grain.roundToInt()}%", scene.grain.toFloat(), 0f..100f, { v ->
                state.updateScene { it.copy(grain = v.toDouble().coerceIn(0.0, 100.0)) }
            })
            LabeledSlider("点击聚光", "${scene.spotlight.roundToInt()}%", scene.spotlight.toFloat(), 0f..100f, { v ->
                state.updateScene { it.copy(spotlight = v.toDouble().coerceIn(0.0, 100.0)) }
            })
            Text(
                "暗角与颗粒为整片增加镜头质感；点击聚光会在点击后短暂压暗四周，把视线聚到操作位置。",
                color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
            )
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp)) {
            SwitchRow(
                "显示点击涟漪",
                "在聚焦点位置绘制星环，焦点更醒目",
                scene.showClicks,
                { v -> state.updateScene { it.copy(showClicks = v) } },
            )
        }
        SectionLabel("声音")
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp)) {
            SwitchRow(
                "静音原声",
                "预览与导出都不使用原视频音轨",
                state.project.audioMute,
                { v -> state.mutate { p -> p.copy(audioMute = v) } },
            )
            LabeledSlider(
                "原声音量",
                "${state.project.originalVolume.roundToInt()}%",
                state.project.originalVolume.toFloat().coerceIn(0f, 200f),
                0f..200f,
                { v -> state.mutate { p -> p.copy(originalVolume = v.toDouble().coerceIn(0.0, 200.0)) } },
            )
            Text(
                if (state.project.audioMute) "原声已静音；关闭静音后此音量生效。"
                else "0–200% 调节原视频音量；变速时自动保持音高（WSOLA），转场处自动交叉淡化。",
                color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
    }

    if (pickerTarget != null) {
        val target = pickerTarget ?: "from"
        val isFrom = target == "from"
        ColorPickerDialog(
            initialHex = if (isFrom) scene.bgFrom else scene.bgTo,
            title = if (isFrom) "渐变起始色" else "渐变结束色",
            extraSwatches = if (isFrom) START_COLORS else END_COLORS,
            onDismiss = { pickerTarget = null },
            onConfirm = { hex ->
                state.updateScene {
                    if (isFrom) it.copy(bgFrom = hex, bgName = "自定义渐变") else it.copy(bgTo = hex, bgName = "自定义渐变")
                }
                pickerTarget = null
                toast("已应用自定义颜色 $hex")
            },
        )
    }

    if (savePresetOpen) {
        TextInputDialog(
            title = "存为我的预设",
            subtitle = "保存当前画幅、背景、外框、质感与字幕样式",
            initial = "我的预设 ${userPresets.size + 1}",
            placeholder = "给预设起个名字",
            confirmLabel = "保存预设",
            maxLength = 14,
            onDismiss = { savePresetOpen = false },
            onConfirm = { name ->
                val preset = UserPresets.makePreset(name, state.project.scene, userPresets)
                val next = (listOf(preset) + userPresets).take(12)
                if (UserPresets.save(ctx, next)) {
                    userPresets = next
                    savePresetOpen = false
                    toast("已保存预设「${preset.name}」")
                } else {
                    savePresetOpen = false
                    toast("保存失败，请检查存储空间后重试")
                }
            },
        )
    }
}

@Composable
private fun PresetTile(
    preset: ScenePreset,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
) {
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .padding(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(Color(preset.scene.bgFrom.toColorInt()), Color(preset.scene.bgTo.toColorInt())))),
                contentAlignment = Alignment.Center,
            ) {
                val rw = when (preset.scene.ratio) { "9:16" -> 0.34f; "1:1" -> 0.55f; "4:3" -> 0.66f; "21:9" -> 0.86f; else -> 0.74f }
                Box(
                    Modifier.fillMaxWidth(rw).fillMaxHeight(0.62f).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.94f))
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(preset.name, color = if (active) StarColors.AccentText else StarColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (onDelete != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xCC0D0F16))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphKind.Close, tint = Color.White, size = 9.dp)
            }
        }
    }
}

@Composable
private fun ColorDots(colors: List<String>, selected: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        colors.forEach { hex ->
            val active = selected.equals(hex, ignoreCase = true)
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color(hex.toColorInt()))
                    .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                    .clickable { onPick(hex) }
            )
        }
    }
}