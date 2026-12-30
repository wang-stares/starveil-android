package cn.wangstares.starveil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.model.ScenePresets
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.LabeledSlider
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.theme.StarColors
import java.util.Locale
import kotlin.math.roundToInt

/* ============================== 剪辑 ============================== */

@Composable
fun EditTabContent(state: EditorState, toast: (String) -> Unit) {
    val p = state.project
    val segCount = p.segments.size
    val segIdx = p.segments.indexOfFirst { it.id == state.selectedSegmentId }.let { if (it < 0) 0 else it }
    val seg = p.segments.getOrNull(segIdx)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(Modifier.weight(1f), GlyphKind.Scissors, "在播放头分割") {
                val before = state.project.segments.size
                state.splitAtPlayhead()
                toast(if (state.project.segments.size > before) "已在此处分割片段" else "播放头太靠近片段边缘，无法分割")
            }
            ActionChip(Modifier.weight(1f), GlyphKind.Trash, "删除选中片段", enabled = segCount > 1) {
                state.deleteSelectedSegment()
                toast("已删除片段，可点右上角撤销")
            }
            ActionChip(Modifier.weight(1f), GlyphKind.Marker, "打一个标记") {
                state.addMarker()
                toast("已打标记")
            }
        }
        if (seg != null) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("选中片段 ${segIdx + 1} / $segCount", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${timeShort(seg.start)} → ${timeShort(seg.end)}", color = StarColors.Violet300, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("修剪", color = StarColors.TextMuted, fontSize = 11.5.sp)
                    SmallChip("左缘到播放头") {
                        state.trimSelected("left")
                        toast("已把片段起点修剪到播放头")
                    }
                    SmallChip("右缘到播放头") {
                        state.trimSelected("right")
                        toast("已把片段终点修剪到播放头")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("点时间线里的片段可切换选中；分割、修剪、删除都不会改动原始素材。", color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("点击记录", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Spacer(Modifier.width(8.dp))
            Pill("${p.clicks.count { it.enabled }} / ${p.clicks.size} 参与运镜", color = StarColors.AccentText, background = StarColors.AccentSoft)
        }
        if (p.clicks.isEmpty()) {
            Text(
                "这个视频没有点击记录（录制时未开启触控观察，或是导入的视频）。仍可在「运镜」页调整镜头参数，在「画布」页调整场景。",
                color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
            )
        } else {
            p.clicks.forEachIndexed { i, c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(StarColors.Panel)
                        .border(1.dp, StarColors.Line, RoundedCornerShape(13.dp))
                        .clickable { state.toggleClick(c.id) }
                        .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(if (c.enabled) StarColors.AccentSoft else Color(0xFFF0F2F6)),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", color = if (c.enabled) StarColors.Violet300 else StarColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                        Text("第 ${String.format(Locale.US, "%.1f", c.t)} 秒", color = StarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(String.format(Locale.US, "点击位置 %.0f%% × %.0f%%", c.x * 100, c.y * 100), color = StarColors.TextMuted, fontSize = 10.5.sp)
                    }
                    Pill(if (c.enabled) "运镜" else "已关", color = if (c.enabled) StarColors.AccentText else StarColors.TextMuted, background = if (c.enabled) StarColors.AccentSoft else Color(0xFFF0F2F6))
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).clickable { state.deleteClick(c.id) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
            }
        }
    }
}

@Composable
private fun ActionChip(modifier: Modifier, glyph: GlyphKind, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph(glyph, tint = if (enabled) StarColors.Violet300 else StarColors.TextMuted, size = 20.dp)
        Spacer(Modifier.height(5.dp))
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
    )
}

/* ============================== 字幕 ============================== */

@Composable
fun CaptionTabContent(state: EditorState, onImportSrt: () -> Unit, onExportSrt: () -> Unit, toast: (String) -> Unit) {
    val p = state.project
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallChip("＋ 在播放头添加") {
                state.addCaptionAtPlayhead()
                toast("已添加字幕，直接改文字就行")
            }
            Spacer(Modifier.weight(1f))
            SmallChip("导入 SRT", onClick = onImportSrt)
            SmallChip("导出 SRT", onClick = { if (p.captions.isEmpty()) toast("还没有字幕可以导出") else onExportSrt() })
        }
        if (p.captions.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                Text("还没有字幕", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "把播放头移到想出现字幕的位置，点「＋ 在播放头添加」；主行写中文，副行写英文或译文，两行都会出现在成片里。也可以导入现成的 SRT。",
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
                    .clickable { state.selectedCaptionId = cap.id }
                    .padding(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${timeShort(cap.start)} → ${timeShort(cap.end)}", color = StarColors.Violet300, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (selected) {
                        Text("已选中 · 可对齐播放头", color = StarColors.TextMuted, fontSize = 10.5.sp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).clickable { state.deleteCaption(cap.id) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(GlyphKind.Trash, tint = StarColors.TextMuted, size = 13.dp) }
                }
                CaptionField(cap.text, "主行字幕（中文）", true) { state.updateCaption(cap.copy(text = it)) }
                CaptionField(cap.text2 ?: "", "副行字幕（英文 / 译文，可留空）", false) { state.updateCaption(cap.copy(text2 = it.ifBlank { null })) }
                if (selected) {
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
                }
            }
        }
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

/* ============================== 画布 ============================== */

@Composable
fun SceneTabContent(state: EditorState) {
    val scene = state.project.scene
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("画布比例")
        Segmented(
            listOf("16:9" to "16:9", "9:16" to "9:16", "1:1" to "1:1", "4:3" to "4:3"),
            scene.ratio,
            { r -> state.updateScene { it.copy(ratio = r) } },
            Modifier.fillMaxWidth(),
        )
        SectionLabel("场景预设")
        ScenePresets.all.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    val active = preset.scene == scene
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) StarColors.AccentSoft else StarColors.Panel)
                            .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(14.dp))
                            .clickable { state.applyPreset(preset) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(
                                Brush.linearGradient(listOf(Color(preset.scene.bgFrom.toColorInt()), Color(preset.scene.bgTo.toColorInt())))
                            )
                        )
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(preset.name, color = StarColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(preset.blurb, color = StarColors.TextMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
            LabeledSlider("留白（内边距）", String.format(Locale.US, "%.1f%%", scene.padding), scene.padding.toFloat(), 0f..10f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(padding = nv) }
            })
            LabeledSlider("圆角", String.format(Locale.US, "%.1f%%", scene.radius), scene.radius.toFloat(), 0f..8f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(radius = nv) }
            })
            LabeledSlider("阴影强度", "${scene.shadow.roundToInt()}%", scene.shadow.toFloat(), 0f..90f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(shadow = nv) }
            })
            LabeledSlider("背景角度", "${scene.bgAngle.roundToInt()}°", scene.bgAngle.toFloat(), 0f..360f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(bgAngle = nv) }
            })
        }
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
            LabeledSlider("字幕字号", String.format(Locale.US, "%.1f", scene.captionSize), scene.captionSize.toFloat(), 2.4f..7f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(captionSize = nv) }
            })
            LabeledSlider("字幕底距", String.format(Locale.US, "%.1f%%", scene.captionBottom), scene.captionBottom.toFloat(), 70f..95f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(captionBottom = nv) }
            })
            LabeledSlider("字幕底框浓度", "${scene.captionBg.roundToInt()}%", scene.captionBg.toFloat(), 0f..100f, { v ->
                val nv = v.toDouble()
                state.updateScene { it.copy(captionBg = nv) }
            })
            Text("字幕颜色", color = StarColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("#FFFFFF", "#EAF2FF", "#BBD3FF", "#8FB3FF", "#7CE0C3", "#FFC97A").forEach { hex ->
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
            }
            SwitchRow(
                "显示点击涟漪",
                "在点击位置绘制星环，焦点更醒目",
                scene.showClicks,
                { v -> state.updateScene { it.copy(showClicks = v) } },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/* ============================== 运镜 ============================== */

@Composable
fun MotionTabContent(state: EditorState) {
    val z = state.project.zoom
    val enabledCount = state.project.clicks.count { it.enabled }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
            SwitchRow(
                "自动运镜",
                "由每次点击驱动：推近 → 停留 → 平滑回落",
                z.enabled,
                { v -> state.updateZoom { it.copy(enabled = v) } },
            )
            if (!z.enabled) {
                Text(
                    "已关闭：成片保持 1.0× 全局视图，场景画布、点击涟漪与字幕仍然生效。",
                    color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                )
            }
        }
        if (z.enabled) {
            SectionLabel("运镜风格")
            Segmented(
                listOf("classic" to "经典推近", "flow" to "流动跟随"),
                z.mode,
                { m -> state.updateZoom { it.copy(mode = m) } },
                Modifier.fillMaxWidth(),
            )
            SectionLabel("缓动曲线")
            Segmented(
                listOf("silky" to "丝滑", "snappy" to "迅捷", "gentle" to "柔和"),
                z.easing,
                { e -> state.updateZoom { it.copy(easing = e) } },
                Modifier.fillMaxWidth(),
            )
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                LabeledSlider("放大倍率", String.format(Locale.US, "%.1f×", z.scale), z.scale.toFloat(), 1.2f..3f, { v ->
                    val nv = v.toDouble()
                    state.updateZoom { it.copy(scale = nv) }
                })
                LabeledSlider("停留时长", String.format(Locale.US, "%.1f 秒", z.dwell), z.dwell.toFloat(), 0.6f..5f, { v ->
                    val nv = v.toDouble()
                    state.updateZoom { it.copy(dwell = nv) }
                })
            }
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), color = StarColors.AccentSoft) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(GlyphKind.Sparkle, tint = StarColors.Violet300, size = 16.dp, filled = true)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (enabledCount == 0) {
                            "当前没有启用中的点击记录。录屏时开启「点击自动运镜」即可自动生成；也可以在「剪辑」页查看已有记录。"
                        } else {
                            "共 $enabledCount 个点击参与运镜，可在「剪辑」页逐个开关或删除；「流动跟随」会在推近基础上略微加深镜头。"
                        },
                        color = StarColors.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}