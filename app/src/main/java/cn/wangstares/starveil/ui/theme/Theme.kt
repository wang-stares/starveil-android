package cn.wangstares.starveil.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 星幕设计系统 · Miuix 浅色（暖白画布 / 白卡片 / 蓝色强调 #2E6BFF），与桌面端 docs/design-system.md 对应。 */
object StarColors {
    // 画布与表面
    val Void = Color(0xFFF3F4F6)
    val Deep = Color(0xFFEDF0F5)
    val Panel = Color(0xFFFFFFFF)
    val Elevated = Color(0xFFFFFFFF)
    val Hover = Color(0xFFEEF2FA)
    val Line = Color(0x14181816)
    val LineStrong = Color(0x26181816)

    // 品牌强调：星幕蓝
    val Violet300 = Color(0xFF2E6BFF)
    val Violet400 = Color(0xFF1F56E0)
    val Violet500 = Color(0xFF2E6BFF)
    val Violet600 = Color(0xFF1F56E0)
    val Aurora = Color(0xFF5B8BFF)
    val Moon = Color(0xFFB7791F)
    val Star = Color(0xFF161614)
    val OnAccent = Color(0xFFFFFFFF)
    val AccentSoft = Color(0xFFE8EFFF)
    val AccentText = Color(0xFF2454C7)

    val Rose = Color(0xFFC23629)
    val Mint = Color(0xFF0C7A48)
    val Amber = Color(0xFF9A5C00)

    val TextPrimary = Color(0xFF161614)
    val TextSecondary = Color(0xFF5F626E)
    val TextMuted = Color(0xFF969AA6)
}

val BrandSerif = FontFamily.SansSerif
val UiSans = FontFamily.SansSerif

private val StarColorScheme = lightColorScheme(
    primary = StarColors.Violet500,
    onPrimary = StarColors.OnAccent,
    primaryContainer = StarColors.AccentSoft,
    onPrimaryContainer = StarColors.AccentText,
    secondary = StarColors.Aurora,
    onSecondary = StarColors.OnAccent,
    tertiary = StarColors.Moon,
    onTertiary = StarColors.OnAccent,
    background = StarColors.Void,
    onBackground = StarColors.TextPrimary,
    surface = StarColors.Panel,
    onSurface = StarColors.TextPrimary,
    surfaceVariant = StarColors.Hover,
    onSurfaceVariant = StarColors.TextSecondary,
    outline = StarColors.LineStrong,
    outlineVariant = StarColors.Line,
    error = StarColors.Rose,
    onError = StarColors.OnAccent,
    surfaceContainer = StarColors.Panel,
    surfaceContainerHigh = StarColors.Panel,
    surfaceContainerHighest = StarColors.Hover,
)

private val StarShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

private val StarTypography = Typography(
    displaySmall = TextStyle(fontFamily = BrandSerif, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-1).sp, color = StarColors.TextPrimary),
    headlineMedium = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp, color = StarColors.TextPrimary),
    headlineSmall = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp, color = StarColors.TextPrimary),
    titleLarge = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 24.sp, color = StarColors.TextPrimary),
    titleMedium = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp, color = StarColors.TextPrimary),
    titleSmall = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, color = StarColors.TextPrimary),
    bodyLarge = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp, color = StarColors.TextPrimary),
    bodyMedium = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp, color = StarColors.TextPrimary),
    bodySmall = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, color = StarColors.TextSecondary),
    labelLarge = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, color = StarColors.TextPrimary),
    labelMedium = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, color = StarColors.TextPrimary),
    labelSmall = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, color = StarColors.TextSecondary, letterSpacing = 0.6.sp),
)

@Composable
fun StarVeilTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StarColorScheme,
        shapes = StarShapes,
        typography = StarTypography,
        content = content,
    )
}