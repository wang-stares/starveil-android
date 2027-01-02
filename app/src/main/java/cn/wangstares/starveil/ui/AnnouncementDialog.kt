package cn.wangstares.starveil.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.theme.StarColors
import cn.wangstares.starveil.updater.ReleaseNote
import cn.wangstares.starveil.updater.parseChangelog
import cn.wangstares.starveil.updater.splitReleaseItem

private var cachedChangelog: List<ReleaseNote>? = null

/** 与桌面端 AnnouncementDialog 同一套弹窗令牌：白卡片、纯文字标题、细分隔线、蓝色小节标题。 */
private val CardShape = RoundedCornerShape(22.dp)
private val CardBorder = Color(0x12181816)
private val Hairline = Color(0x0F181816)
private val SoftLine = Color(0x0D181816)
private val ModalSub = Color(0xFF6B6E7C)
private val HintText = Color(0xFF9A9DAA)
private val HistoryListBackground = Color(0xFFF8F9FB)
private val HistoryItemActive = Color(0x1C2E6BFF)
private val BulletColor = Color(0x992E6BFF)

/** 读取内置 CHANGELOG.md（assets）并解析成版本公告列表；失败时返回空列表。 */
fun loadReleaseNotes(context: Context): List<ReleaseNote> {
    cachedChangelog?.let { return it }
    val parsed = runCatching {
        context.assets.open("CHANGELOG.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.map { parseChangelog(it) }.getOrDefault(emptyList())
    if (parsed.isNotEmpty()) cachedChangelog = parsed
    return parsed
}

/** 启动时的新版本公告弹窗：当前版本第一次打开时展示一次。布局与桌面端 v0.21.x 的更新公告一致。 */
@Composable
fun AnnouncementDialog(release: ReleaseNote, onClose: () -> Unit) {
    AnnouncementFrame(onDismiss = onClose) {
        AnnouncementHeader(
            title = "v${release.version} 更新公告",
            sub = release.title.ifBlank { "星幕版本更新" },
            onClose = onClose,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 10.dp),
        ) {
            ReleaseBody(release)
        }
        AnnouncementFooter(
            hint = "之后也可以在「设置 → 关于与更新 → 查看更新公告」重新查看",
            action = "知道了",
            onAction = onClose,
        )
    }
}

/** 设置页的版本更新公告：左侧版本列表 + 右侧正文，可切换查看本版及历史版本。 */
@Composable
fun ReleaseHistoryDialog(releases: List<ReleaseNote>, currentVersion: String, onDismiss: () -> Unit) {
    if (releases.isEmpty()) {
        AnnouncementFrame(onDismiss = onDismiss) {
            AnnouncementHeader(
                title = "版本更新公告",
                sub = "星幕每个版本的改动记录",
                onClose = onDismiss,
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp)) {
                Text("暂时没有版本更新公告", color = StarColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("内置的更新记录为空，或读取失败。", color = StarColors.TextSecondary, fontSize = 12.sp, lineHeight = 19.sp)
            }
            AnnouncementFooter(hint = "完整历史同时记录在仓库 CHANGELOG.md 中", action = "关闭", onAction = onDismiss)
        }
        return
    }
    var selected by remember(releases) {
        mutableStateOf(releases.firstOrNull { it.version == currentVersion } ?: releases.first())
    }
    AnnouncementFrame(onDismiss = onDismiss) {
        AnnouncementHeader(
            title = "版本更新公告",
            sub = "星幕每个版本的改动记录",
            onClose = onDismiss,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 430.dp),
        ) {
            Column(
                Modifier
                    .width(116.dp)
                    .fillMaxHeight()
                    .background(HistoryListBackground)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                releases.forEach { note ->
                    val active = note.version == selected.version
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) HistoryItemActive else Color.Transparent)
                            .clickable { selected = note }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            "v${note.version}",
                            color = if (active) StarColors.AccentText else StarColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            note.title.ifBlank { "版本更新" },
                            color = if (active) StarColors.AccentText else HintText,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(SoftLine))
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "v${selected.version}",
                        color = StarColors.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        selected.title,
                        color = StarColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f).alignByBaseline(),
                    )
                }
                Spacer(Modifier.height(10.dp))
                ReleaseBody(selected)
            }
        }
        AnnouncementFooter(
            hint = "完整历史同时记录在仓库 CHANGELOG.md 中",
            action = "关闭",
            onAction = onDismiss,
        )
    }
}

@Composable
private fun AnnouncementHeader(title: String, sub: String, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 18.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = StarColors.TextPrimary,
                    fontSize = 19.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        color = ModalSub,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Glyph(GlyphKind.Close, tint = StarColors.TextSecondary, size = 16.dp) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
    }
}

@Composable
private fun AnnouncementFooter(hint: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(SoftLine))
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 13.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                hint,
                color = HintText,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(StarColors.Violet500)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 17.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(action, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AnnouncementFrame(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .shadow(18.dp, CardShape, clip = false)
                    .clip(CardShape)
                    .background(Color.White)
                    .border(1.dp, CardBorder, CardShape),
                content = content,
            )
        }
    }
}

@Composable
private fun ReleaseBody(release: ReleaseNote) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        release.sections.forEach { section ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    section.heading,
                    color = StarColors.AccentText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.3.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    section.items.forEach { raw ->
                        val (lead, body) = splitReleaseItem(raw)
                        Row(Modifier.fillMaxWidth()) {
                            Box(
                                Modifier
                                    .padding(start = 1.dp, top = 8.dp)
                                    .size(4.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(BulletColor),
                            )
                            Spacer(Modifier.width(8.dp))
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
                                lineHeight = 20.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
