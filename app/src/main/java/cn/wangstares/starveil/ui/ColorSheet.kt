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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.core.ColorFilterPreset
import cn.wangstares.starveil.core.ColorFilters
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.ui.theme.StarColors
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.LabeledSlider
import cn.wangstares.starveil.ui.components.SectionLabel
import kotlin.math.roundToInt

private fun signed(v: Double): String {
    val n = v.roundToInt()
    return if (n > 0) "+$n" else n.toString()
}

private fun resetGrade(state: EditorState) {
    state.updateScene {
        it.copy(filterId = "none", brightness = 0.0, contrast = 0.0, saturation = 0.0, hue = 0.0)
    }
}

/**
 * 剪映式调色面板：顶部横滑滤镜卡，下面是一组可继续微调的调节滑杆。
 * 所有参数写入 Scene，预览与导出共用同一条调色管线。
 */
@Composable
fun ColorSheetContent(state: EditorState, toast: (String) -> Unit = {}) {
    val scene = state.project.scene
    val selected = ColorFilters.byId(scene.filterId)

    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("滤镜", Modifier.weight(1f))
            Text(
                "当前 · ${selected.name}",
                color = StarColors.TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(end = 8.dp),
            )
            SmallChip("还原原图") {
                resetGrade(state)
                toast("已还原为原图")
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ColorFilters.all, key = { it.id }) { preset ->
                FilterCard(
                    preset = preset,
                    active = scene.filterId == preset.id,
                    onClick = {
                        state.updateScene {
                            it.copy(
                                filterId = preset.id,
                                brightness = preset.brightness,
                                contrast = preset.contrast,
                                saturation = preset.saturation,
                                hue = preset.hue,
                            )
                        }
                        toast("已套用「${preset.name}」，可在下方继续微调")
                    },
                )
            }
        }

        GlassCard(
            Modifier.fillMaxWidth(),
            padding = PaddingValues(horizontal = 13.dp, vertical = 11.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("调节", Modifier.weight(1f))
                    Text("预览与导出同步", color = StarColors.TextMuted, fontSize = 10.5.sp)
                }
                LabeledSlider(
                    "亮度",
                    signed(scene.brightness),
                    scene.brightness.toFloat(),
                    -100f..100f,
                    onValueChange = { v -> state.updateScene { it.copy(brightness = v.toDouble()) } },
                )
                LabeledSlider(
                    "对比度",
                    signed(scene.contrast),
                    scene.contrast.toFloat(),
                    -100f..100f,
                    onValueChange = { v -> state.updateScene { it.copy(contrast = v.toDouble()) } },
                )
                LabeledSlider(
                    "饱和度",
                    signed(scene.saturation),
                    scene.saturation.toFloat(),
                    -100f..100f,
                    onValueChange = { v -> state.updateScene { it.copy(saturation = v.toDouble()) } },
                )
                LabeledSlider(
                    "色相",
                    "${scene.hue.roundToInt()}°",
                    scene.hue.toFloat(),
                    -180f..180f,
                    onValueChange = { v -> state.updateScene { it.copy(hue = v.toDouble()) } },
                )
            }
        }

        Text(
            "滤镜只是把一组调色数值写入工程，套用后仍可用滑杆单独改亮度、对比度、饱和度与色相；调色只作用于视频画面，不改变背景、外框与字幕。",
            color = StarColors.TextMuted,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun FilterCard(preset: ColorFilterPreset, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .width(78.dp)
            .clip(shape)
            .background(if (active) StarColors.AccentSoft else StarColors.Panel)
            .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Color(preset.swatchFrom), Color(preset.swatchTo)))),
        ) {
            if (active) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(StarColors.Violet500),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(GlyphKind.Check, tint = Color.White, size = 11.dp)
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            preset.name,
            color = if (active) StarColors.AccentText else StarColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(
            preset.blurb,
            color = StarColors.TextMuted,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
