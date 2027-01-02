package cn.wangstares.starveil.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.theme.StarColors
import cn.wangstares.starveil.updater.ReleaseNote
import cn.wangstares.starveil.updater.parseChangelog
import cn.wangstares.starveil.updater.splitReleaseItem

private var cachedChangelog: List<ReleaseNote>? = null

/** 读取内置 CHANGELOG.md（assets）并解析成版本公告列表；失败时返回空列表。 */
fun loadReleaseNotes(context: Context): List<ReleaseNote> {
    cachedChangelog?.let { return it }
    val parsed = runCatching {
        context.assets.open("CHANGELOG.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.map { parseChangelog(it) }.getOrDefault(emptyList())
    if (parsed.isNotEmpty()) cachedChangelog = parsed
    return parsed
}

/** 启动时的新版本公告弹窗：当前版本第一次打开时展示一次。 */
@Composable
fun AnnouncementDialog(release: ReleaseNote, onClose: () -> Unit) {
    AnnouncementFrame(onDismiss = onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.AccentSoft),
                contentAlignment = Alignment.Center,
            ) { Glyph(GlyphKind.Sparkle, tint = StarColors.Violet500, size = 20.dp) }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                Text("新版本更新公告", color = StarColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "StarVeil v${release.version}" + if (release.title.isNotBlank()) " · ${release.title}" else "",
                    color = StarColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Glyph(GlyphKind.Close, tint = StarColors.TextMuted, size = 15.dp) }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReleaseBody(release)
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.Violet500)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Text("知道了", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** 设置页的版本更新公告：可切换查看本版及历史版本。 */
@Composable
fun ReleaseHistoryDialog(releases: List<ReleaseNote>, currentVersion: String, onDismiss: () -> Unit) {
    if (releases.isEmpty()) {
        AnnouncementFrame(onDismiss = onDismiss) {
            Text("暂时没有版本更新公告", color = StarColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("内置的更新记录为空，或读取失败。", color = StarColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.align(Alignment.End).clip(RoundedCornerShape(12.dp)).background(StarColors.Violet500)
                    .clickable(onClick = onDismiss).padding(horizontal = 18.dp, vertical = 9.dp),
            ) { Text("关闭", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        return
    }
    var selected by remember(releases) {
        mutableStateOf(releases.firstOrNull { it.version == currentVersion } ?: releases.first())
    }
    AnnouncementFrame(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.AccentSoft),
                contentAlignment = Alignment.Center,
            ) { Glyph(GlyphKind.Sparkle, tint = StarColors.Violet500, size = 20.dp) }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                Text("版本更新公告", color = StarColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "StarVeil v${selected.version}" + if (selected.title.isNotBlank()) " · ${selected.title}" else "",
                    color = StarColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(50)).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Glyph(GlyphKind.Close, tint = StarColors.TextMuted, size = 15.dp) }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            releases.forEach { note ->
                val active = note.version == selected.version
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (active) StarColors.Violet500 else StarColors.Panel)
                        .border(1.dp, if (active) StarColors.Violet500 else StarColors.Line, RoundedCornerShape(50))
                        .clickable { selected = note }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "v${note.version}",
                        color = if (active) Color.White else StarColors.TextSecondary,
                        fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                    )
                    if (note.version == currentVersion) {
                        Spacer(Modifier.width(4.dp))
                        Pill(
                            "当前", color = if (active) Color.White else StarColors.AccentText,
                            background = if (active) Color(0x33FFFFFF) else StarColors.AccentSoft,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected.title.isNotBlank()) {
                Text(selected.title, color = StarColors.AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            ReleaseBody(selected)
        }
    }
}

@Composable
private fun AnnouncementFrame(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 36.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 580.dp)
                    .clip(RoundedCornerShape(22.dp)).background(StarColors.Panel)
                    .border(1.dp, StarColors.Line, RoundedCornerShape(22.dp))
                    .padding(18.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun ReleaseBody(release: ReleaseNote) {
    release.sections.forEach { section ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(section.heading, color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            section.items.forEach { raw ->
                val (lead, body) = splitReleaseItem(raw)
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.padding(top = 6.dp).size(5.dp)
                            .clip(RoundedCornerShape(50)).background(StarColors.Violet400),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        buildAnnotatedString {
                            if (lead.isNotEmpty()) {
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = StarColors.TextPrimary)) {
                                    append(lead)
                                }
                                if (body.isNotEmpty()) append(" ")
                            }
                            withStyle(SpanStyle(color = StarColors.TextSecondary)) { append(body) }
                        },
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
