package cn.wangstares.starveil.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.theme.StarColors

/**
 * 星幕通用二级底部面板：半透明遮罩 + 顶部拖手 + 标题栏 + 可滚动内容。
 * 只在二级菜单内部允许上下滚动；主页、录制设置页等一级页面保持一屏显示。
 */
@Composable
fun StarBottomSheet(
    title: String,
    subtitle: String? = null,
    leading: GlyphKind? = null,
    onDismiss: () -> Unit,
    heightFraction: Float = 0.82f,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x4710141F))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(heightFraction)
                .clip(shape)
                .background(StarColors.Panel)
                .border(1.dp, StarColors.Line, shape)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE2E5EC)))
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(StarColors.AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) { Glyph(leading, tint = StarColors.Violet300, size = 18.dp) }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, color = StarColors.TextMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 1.dp))
                    }
                }
                IconCircleButton(
                    onClick = onDismiss,
                    size = 34.dp,
                    background = StarColors.Panel,
                    borderColor = StarColors.Line,
                ) { Glyph(GlyphKind.ChevronDown, tint = StarColors.TextSecondary, size = 17.dp) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(StarColors.Line))
            if (header != null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) { header() }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
                content = content,
            )
            if (footer != null) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(StarColors.Line))
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) { footer() }
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}