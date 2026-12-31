package cn.wangstares.starveil.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.core.FPS_MAX
import cn.wangstares.starveil.core.FPS_MIN
import cn.wangstares.starveil.core.FPS_PRESETS
import cn.wangstares.starveil.core.clampFps
import kotlin.math.roundToInt
import cn.wangstares.starveil.ui.theme.StarColors

/** 整页画布：暖白底 + 两处很淡的星幕蓝光晕。 */
@Composable
fun StarVeilBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(StarColors.Void)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 顶部左侧蓝色柔光
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x1F2E6BFF), Color(0x0D2E6BFF), Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.02f),
                    radius = h * 0.48f,
                ),
                radius = h * 0.48f,
                center = Offset(w * 0.12f, h * 0.02f),
            )
            // 右下角极淡同色光晕
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x142E6BFF), Color(0x082E6BFF), Color.Transparent),
                    center = Offset(w * 0.96f, h * 0.62f),
                    radius = h * 0.42f,
                ),
                radius = h * 0.42f,
                center = Offset(w * 0.96f, h * 0.62f),
            )
        }
        content()
    }
}

/** 星幕标志：四芒星 + 倾斜轨道 + 点击卫星（星幕蓝版）。 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension * 0.42f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        // 轨道椭圆
        rotate(degrees = -24f, pivot = c) {
            drawOval(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xE68FB2FF), Color(0xB8B9D2FF), Color(0x5C2E6BFF)),
                    start = Offset(c.x - r, c.y),
                    end = Offset(c.x + r, c.y + r * 0.4f),
                ),
                topLeft = Offset(c.x - r * 1.12f, c.y - r * 0.40f),
                size = Size(r * 2.24f, r * 0.80f),
                style = Stroke(width = (size.toPx() * 0.045f).coerceAtLeast(1.6f), cap = StrokeCap.Round),
            )
        }
        // 四芒星
        val star = Path().apply {
            val outer = r * 1.02f
            val inner = r * 0.24f
            moveTo(c.x, c.y - outer)
            quadraticTo(c.x + inner * 0.35f, c.y - inner * 0.35f, c.x + outer * 0.86f, c.y)
            quadraticTo(c.x + inner * 0.35f, c.y + inner * 0.35f, c.x, c.y + outer)
            quadraticTo(c.x - inner * 0.35f, c.y + inner * 0.35f, c.x - outer * 0.86f, c.y)
            quadraticTo(c.x - inner * 0.35f, c.y - inner * 0.35f, c.x, c.y - outer)
            close()
        }
        drawPath(
            path = star,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF6E9DFF), Color(0xFF3E7BFF), Color(0xFF2E6BFF), Color(0xFF1F4FD6)),
                start = Offset(c.x - r * 0.4f, c.y - r),
                end = Offset(c.x + r * 0.5f, c.y + r),
            ),
        )
        // 卫星光点
        rotate(degrees = -24f, pivot = c) {
            val sat = Offset(c.x + r * 0.86f, c.y - r * 0.30f)
            drawCircle(color = Color(0x332E6BFF), radius = r * 0.26f, center = sat)
            drawCircle(color = Color(0xFF2E6BFF), radius = r * 0.15f, center = sat)
            drawCircle(color = Color.White, radius = r * 0.075f, center = sat)
        }
    }
}

/** 品牌标题：黑体粗字「StarVeil」+ 中文副标。 */
@Composable
fun BrandWordmark(modifier: Modifier = Modifier, compact: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BrandMark(size = if (compact) 30.dp else 42.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                "StarVeil",
                fontFamily = MaterialTheme.typography.displaySmall.fontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (compact) 25.sp else 36.sp,
                letterSpacing = (-0.6).sp,
                color = StarColors.TextPrimary,
                lineHeight = if (compact) 28.sp else 38.sp,
            )
            if (!compact) {
                Text("星 幕  ·  STARVEIL", fontSize = 10.sp, letterSpacing = 2.4.sp, color = StarColors.TextMuted, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    val bg = if (enabled) StarColors.Violet500 else Color(0xFFE2E6EE)
    Box(
        modifier
            .height(height)
            .then(if (enabled) Modifier.shadow(12.dp, shape, ambientColor = StarColors.Violet500, spotColor = StarColors.Violet500) else Modifier)
            .clip(shape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (leading != null) {
                Box(Modifier.padding(end = 8.dp)) { leading() }
            }
            Text(
                text,
                color = if (enabled) StarColors.OnAccent else StarColors.TextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                letterSpacing = 0.2.sp,
            )
            if (trailing != null) {
                Box(Modifier.padding(start = 6.dp)) { trailing() }
            }
        }
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    contentColor: Color = StarColors.TextPrimary,
    leading: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .height(height)
            .clip(shape)
            .background(StarColors.Panel)
            .border(1.dp, StarColors.Line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            Box(Modifier.padding(end = 6.dp)) { leading() }
        }
        Text(
            text,
            color = if (enabled) contentColor else StarColors.TextMuted,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
        )
    }
}

/** 小圆角图标按钮（顶栏用）。 */
@Composable
fun IconCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    background: Color = StarColors.Panel,
    borderColor: Color = StarColors.Line,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .border(1.dp, borderColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    color: Color = StarColors.Panel,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(shape)
            .background(color)
            .border(1.dp, StarColors.Line, shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = StarColors.Violet300) {
    Text(
        text.uppercase(),
        modifier = modifier,
        color = color,
        fontSize = 10.5.sp,
        letterSpacing = 1.6.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, color: Color = StarColors.AccentText, background: Color = StarColors.AccentSoft, dot: Boolean = false) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Box(Modifier.width(6.dp))
        }
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 分段选择器（灰底轨道 + 蓝色胶囊选中）。 */
@Composable
fun Segmented(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFE9ECF2))
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .then(if (active) Modifier.background(StarColors.Violet500) else Modifier)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (active) StarColors.OnAccent else StarColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun StarSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = StarColors.Violet500,
            checkedBorderColor = StarColors.Violet500,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFFD9DDE6),
            uncheckedBorderColor = Color(0xFFD9DDE6),
            disabledCheckedTrackColor = Color(0xFFB9CDFF),
            disabledUncheckedTrackColor = Color(0xFFE6E9EF),
        ),
    )
}

@Composable
fun StarSlider(value: Float, onValueChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier) {
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onValueChange,
        valueRange = range,
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = StarColors.Violet500,
            activeTrackColor = StarColors.Violet500,
            inactiveTrackColor = Color(0xFFE1E5ED),
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

/** 带标题和数值的滑杆行。 */
@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(valueText, color = StarColors.Violet300, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        StarSlider(value = value, onValueChange = onValueChange, range = range, modifier = Modifier.fillMaxWidth().height(34.dp))
    }
}

/** 帧率无级调节：15–240 fps 连续滑杆 + 可横向滑动的常用帧率快捷键。 */
@Composable
fun FpsPicker(
    fps: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "帧率",
) {
    val value = clampFps(fps)
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = StarColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("$value fps", color = StarColors.Violet300, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(2.dp))
        StarSlider(
            value = value.toFloat(),
            onValueChange = { onChange(clampFps(it.roundToInt())) },
            range = FPS_MIN.toFloat()..FPS_MAX.toFloat(),
            modifier = Modifier.fillMaxWidth().height(34.dp),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("常用", color = StarColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FPS_PRESETS.forEach { n ->
                    val active = value == n
                    Box(
                        Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) StarColors.Violet500 else Color(0xFFF1F3F7))
                            .clickable { onChange(n) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$n",
                            color = if (active) StarColors.OnAccent else StarColors.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text("$FPS_MIN–$FPS_MAX 无级", color = StarColors.TextMuted, fontSize = 10.5.sp)
        }
    }
}

/** 设置项：标题 + 副标题 + 右侧开关。 */
@Composable
fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (enabled) StarColors.TextPrimary else StarColors.TextMuted, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = StarColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (trailing != null) trailing() else StarSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun RowScope.Spacer8() = Box(Modifier.width(8.dp))

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(StarColors.Line))
}

@Composable
fun ToastPill(text: String, modifier: Modifier = Modifier, color: Color = Color.White) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(0xF21C1D22)).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF4CD07D)))
        Box(Modifier.width(8.dp))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}