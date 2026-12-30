package cn.wangstares.starveil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.core.ColorMath
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.theme.StarColors

private val PICKER_SWATCHES = listOf(
    "#FFFFFF", "#EAF2FF", "#BBD3FF", "#2E6BFF", "#7CE0C3",
    "#FFC97A", "#22397D", "#35275F", "#12141C", "#FF6B6B",
)

/**
 * 剪映风格的 HSV 取色器：饱和度/明度方块 + 色相滑条 + 十六进制输入 + 快捷色板。
 * 纯本地绘制，不依赖第三方库。
 */
@Composable
fun ColorPickerDialog(
    initialHex: String,
    title: String = "自定义颜色",
    extraSwatches: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val initHsv = remember { ColorMath.hexToHsv(initialHex) ?: ColorMath.Hsv(220f, 0.6f, 0.9f) }
    var hue by remember { mutableStateOf(initHsv.h) }
    var sat by remember { mutableStateOf(initHsv.s) }
    var value by remember { mutableStateOf(initHsv.v) }
    var hexText by remember { mutableStateOf(ColorMath.normalizeHex(initialHex) ?: ColorMath.hsvToHex(initHsv.h, initHsv.s, initHsv.v)) }

    val currentHex = ColorMath.hsvToHex(hue, sat, value)
    val hexValid = ColorMath.normalizeHex(hexText) != null

    fun setFromHsv(h: Float, s: Float, v: Float) {
        hue = h
        sat = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        hexText = ColorMath.hsvToHex(hue, sat, value)
    }

    fun pickHex(raw: String) {
        val hsv = ColorMath.hexToHsv(raw) ?: return
        hue = hsv.h
        sat = hsv.s
        value = hsv.v
        hexText = ColorMath.normalizeHex(raw) ?: hexText
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(StarColors.Elevated)
                    .border(1.dp, StarColors.LineStrong, RoundedCornerShape(26.dp))
                    .padding(18.dp),
            ) {
                // 标题栏
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(currentHex.toColorInt()))
                            .border(1.dp, StarColors.LineStrong, CircleShape),
                    )
                    Column(Modifier.weight(1f).padding(start = 11.dp)) {
                        Text(title, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 16.5.sp)
                        Text("拖动选色，或直接输入色值", color = StarColors.TextMuted, fontSize = 11.5.sp)
                    }
                    IconCircleButton(onClick = onDismiss, size = 32.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
                        Glyph(GlyphKind.Close, tint = StarColors.TextSecondary, size = 15.dp)
                    }
                }
                Spacer(Modifier.height(14.dp))

                // 饱和度 / 明度方块
                var svSize by remember { mutableStateOf(IntSize.Zero) }
                fun pickSv(pos: Offset) {
                    if (svSize.width <= 0 || svSize.height <= 0) return
                    setFromHsv(hue, (pos.x / svSize.width).coerceIn(0f, 1f), 1f - (pos.y / svSize.height).coerceIn(0f, 1f))
                }
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .onSizeChanged { svSize = it }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                pickSv(down.position)
                                down.consume()
                                drag(down.id) { change ->
                                    pickSv(change.position)
                                    change.consume()
                                }
                            }
                        },
                ) {
                    drawRect(Color.hsv(hue.coerceIn(0f, 359.9f), 1f, 1f))
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val cx = sat * size.width
                    val cy = (1f - value) * size.height
                    val r = 9.dp.toPx()
                    drawCircle(Color.Black.copy(alpha = 0.35f), radius = r + 1.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White, radius = r, center = Offset(cx, cy), style = Stroke(2.6.dp.toPx()))
                }
                Spacer(Modifier.height(12.dp))

                // 色相滑条
                var hueW by remember { mutableStateOf(0) }
                fun pickHue(pos: Offset) {
                    if (hueW <= 0) return
                    val h = (pos.x / hueW).coerceIn(0f, 0.9999f) * 360f
                    setFromHsv(h, sat, value)
                }
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .onSizeChanged { hueW = it.width }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                pickHue(down.position)
                                down.consume()
                                drag(down.id) { change ->
                                    pickHue(change.position)
                                    change.consume()
                                }
                            }
                        },
                ) {
                    drawRect(
                        Brush.horizontalGradient(
                            (0..6).map { Color.hsv((it * 60f).coerceAtMost(359.9f), 1f, 1f) }
                        )
                    )
                    val tx = (hue / 360f).coerceIn(0f, 1f) * size.width
                    val halfW = 4.5.dp.toPx()
                    val thumbW = 9.dp.toPx()
                    val x = (tx - halfW).coerceIn(0f, (size.width - thumbW).coerceAtLeast(0f))
                    drawRoundRect(
                        Color.White,
                        topLeft = Offset(x, 1.dp.toPx()),
                        size = Size(thumbW, size.height - 2.dp.toPx()),
                        cornerRadius = CornerRadius(halfW, halfW),
                    )
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.25f),
                        topLeft = Offset(x, 1.dp.toPx()),
                        size = Size(thumbW, size.height - 2.dp.toPx()),
                        cornerRadius = CornerRadius(halfW, halfW),
                        style = Stroke(1.dp.toPx()),
                    )
                }
                Spacer(Modifier.height(12.dp))

                // 十六进制输入 + 新旧对比
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF6F8FB))
                            .border(1.dp, if (hexValid) StarColors.Line else StarColors.Rose, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("#", color = StarColors.TextMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        BasicTextField(
                            value = hexText.removePrefix("#"),
                            onValueChange = { raw ->
                                val cleaned = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                                hexText = "#$cleaned"
                                if (cleaned.length == 6) pickHex("#$cleaned")
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = StarColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                            ),
                            cursorBrush = SolidColor(StarColors.Violet400),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (hexText.length <= 1) Text("RRGGBB", color = StarColors.TextMuted, fontSize = 13.sp)
                                inner()
                            },
                        )
                    }
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(initialHex.toColorInt()))
                            .border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)),
                    )
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(currentHex.toColorInt()))
                            .border(2.dp, StarColors.Violet500, RoundedCornerShape(12.dp)),
                    )
                }
                if (!hexValid) {
                    Text("色值需为 6 位十六进制，例如 2E6BFF", color = StarColors.Rose, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp, start = 2.dp))
                }
                Spacer(Modifier.height(12.dp))

                // 快捷色板
                val swatches = remember(extraSwatches) { (PICKER_SWATCHES + extraSwatches).mapNotNull { ColorMath.normalizeHex(it) }.distinct().take(10) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    swatches.forEach { hex ->
                        val active = hex.equals(currentHex, ignoreCase = true)
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).background(Color(hex.toColorInt()))
                                .border(if (active) 2.dp else 1.dp, if (active) StarColors.Violet500 else StarColors.LineStrong, CircleShape)
                                .clickable { pickHex(hex) },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("取消", onClick = onDismiss, modifier = Modifier.weight(1f), height = 48.dp, contentColor = StarColors.TextSecondary)
                    GradientButton(
                        text = "使用 $currentHex",
                        onClick = { onConfirm(currentHex) },
                        modifier = Modifier.weight(1.4f),
                        height = 48.dp,
                    )
                }
            }
        }
    }
}

/**
 * 通用文字输入弹窗（首页重命名、保存画布预设等场景）。
 */
@Composable
fun TextInputDialog(
    title: String,
    subtitle: String? = null,
    initial: String,
    placeholder: String = "",
    confirmLabel: String = "确定",
    maxLength: Int = 24,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial.take(maxLength)) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(StarColors.Elevated)
                    .border(1.dp, StarColors.LineStrong, RoundedCornerShape(24.dp))
                    .padding(18.dp),
            ) {
                Text(title, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, color = StarColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF6F8FB))
                        .border(1.dp, StarColors.Line, RoundedCornerShape(14.dp))
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it.replace("\n", " ").take(maxLength) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = StarColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        cursorBrush = SolidColor(StarColors.Violet400),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        decorationBox = { inner ->
                            if (text.isEmpty() && placeholder.isNotEmpty()) {
                                Text(placeholder, color = StarColors.TextMuted, fontSize = 14.sp)
                            }
                            inner()
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("${text.length} / $maxLength", color = StarColors.TextMuted, fontSize = 10.5.sp, modifier = Modifier.align(Alignment.End))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("取消", onClick = onDismiss, modifier = Modifier.weight(1f), height = 46.dp, contentColor = StarColors.TextSecondary)
                    GradientButton(
                        text = confirmLabel,
                        onClick = { onConfirm(text.trim()) },
                        modifier = Modifier.weight(1.2f),
                        enabled = text.isNotBlank(),
                        height = 46.dp,
                    )
                }
            }
        }
    }
}
