package cn.wangstares.starveil.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 星幕设计系统 · 午夜紫 + 月光银（与桌面端 docs/design-system.md 对应）。 */
object StarColors {
    val Void = Color(0xFF07060F)
    val Deep = Color(0xFF0B0913)
    val Panel = Color(0xFF120E20)
    val Elevated = Color(0xFF191330)
    val Hover = Color(0xFF211940)
    val Line = Color(0x14FFFFFF)
    val LineStrong = Color(0x26FFFFFF)

    val Violet300 = Color(0xFFC9B8FF)
    val Violet400 = Color(0xFFB49CFF)
    val Violet500 = Color(0xFF9B7BFF)
    val Violet600 = Color(0xFF7C5CE6)
    val Aurora = Color(0xFF6F8CFF)
    val Moon = Color(0xFFF4E6C6)
    val Star = Color(0xFFFFF6E8)

    val Rose = Color(0xFFFF5C7A)
    val Mint = Color(0xFF8FE3CF)
    val Amber = Color(0xFFFFB86B)

    val TextPrimary = Color(0xFFF3EFFC)
    val TextSecondary = Color(0xFFB4AAD0)
    val TextMuted = Color(0xFF7E759C)
}

val BrandSerif = FontFamily.Serif
val UiSans = FontFamily.SansSerif

private val StarColorScheme = darkColorScheme(
    primary = StarColors.Violet500,
    onPrimary = StarColors.Void,
    primaryContainer = StarColors.Violet600,
    onPrimaryContainer = StarColors.Star,
    secondary = StarColors.Aurora,
    onSecondary = StarColors.Void,
    tertiary = StarColors.Moon,
    onTertiary = StarColors.Void,
    background = StarColors.Deep,
    onBackground = StarColors.TextPrimary,
    surface = StarColors.Panel,
    onSurface = StarColors.TextPrimary,
    surfaceVariant = StarColors.Elevated,
    onSurfaceVariant = StarColors.TextSecondary,
    outline = StarColors.LineStrong,
    outlineVariant = StarColors.Line,
    error = StarColors.Rose,
    onError = StarColors.Star,
    surfaceContainer = StarColors.Panel,
    surfaceContainerHigh = StarColors.Elevated,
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
    displaySmall = TextStyle(fontFamily = BrandSerif, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 44.sp, color = StarColors.TextPrimary),
    headlineMedium = TextStyle(fontFamily = UiSans, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp, color = StarColors.TextPrimary),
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