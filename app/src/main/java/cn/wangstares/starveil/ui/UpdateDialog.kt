package cn.wangstares.starveil.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.wangstares.starveil.BuildConfig
import cn.wangstares.starveil.ui.components.BrandMark
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.components.ThinDivider
import cn.wangstares.starveil.ui.theme.StarColors
import cn.wangstares.starveil.updater.ReleaseInfo
import cn.wangstares.starveil.updater.SourceProbe
import cn.wangstares.starveil.updater.UPDATE_REPO_URL
import cn.wangstares.starveil.updater.UpdatePhase
import cn.wangstares.starveil.updater.UpdateSource
import cn.wangstares.starveil.updater.UpdateUiState
import cn.wangstares.starveil.updater.cleanReleaseNotes
import cn.wangstares.starveil.updater.formatBytes
import cn.wangstares.starveil.updater.formatReleaseDate
import cn.wangstares.starveil.updater.formatSpeed
import cn.wangstares.starveil.updater.progressPercent

/** 首页顶部的更新提醒卡：新版本可用 / 后台下载中 / 已下载待安装。 */
fun shouldShowUpdateBanner(state: UpdateUiState): Boolean {
    if (state.readyVersion != null) return true
    val info = state.info ?: return false
    if (!info.available) return false
    return when (state.phase) {
        UpdatePhase.AVAILABLE,
        UpdatePhase.PROBING,
        UpdatePhase.DOWNLOADING,
        UpdatePhase.VERIFYING,
        UpdatePhase.READY,
        UpdatePhase.ERROR -> true
        else -> false
    }
}

@Composable
fun UpdateBanner(state: UpdateUiState, onClick: () -> Unit) {
    if (!shouldShowUpdateBanner(state)) return
    val version = state.readyVersion ?: state.info?.latestVersion ?: ""
    val phase = state.phase
    val busy = phase == UpdatePhase.PROBING || phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.VERIFYING
    val ready = phase == UpdatePhase.READY
    val shape = RoundedCornerShape(20.dp)
    val bg = when {
        ready -> Brush.linearGradient(listOf(Color(0xFFF0FAF4), Color(0xFFE6F5EC)))
        else -> Brush.linearGradient(listOf(Color(0xFFF4F8FF), Color(0xFFE9F1FF)))
    }
    val borderColor = if (ready) Color(0x26127A48) else Color(0x2E2E6BFF)
    val percent = progressPercent(state.downloaded, state.total.takeIf { it > 0 } ?: (state.info?.asset?.size ?: 0L))
    val activeLabel = state.probes.firstOrNull { it.id == state.activeSourceId }?.label
        ?: state.info?.sources?.firstOrNull { it.id == state.activeSourceId }?.label
        ?: "最快线路"
    val title = when (phase) {
        UpdatePhase.READY -> "新版本 v$version 已就绪"
        UpdatePhase.PROBING -> "正在更新到 v$version"
        UpdatePhase.DOWNLOADING -> "正在下载新版本 v$version"
        UpdatePhase.VERIFYING -> "正在校验新版本 v$version"
        UpdatePhase.ERROR -> "新版本 v$version 下载未完成"
        else -> "发现新版本 v$version"
    }
    val subtitle = when (phase) {
        UpdatePhase.READY -> "已从最快下载源下载并校验 · 点击立即安装"
        UpdatePhase.PROBING -> "正在测试下载源速度，自动选择最快线路…"
        UpdatePhase.DOWNLOADING -> "$percent% · ${formatSpeed(state.speedBps)} · $activeLabel"
        UpdatePhase.VERIFYING -> "正在核对安装包大小与 SHA-256…"
        UpdatePhase.ERROR -> "点击查看原因并重试"
        else -> "点击查看更新内容并下载"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (ready) Color(0xFF0F9B5C) else StarColors.Violet500),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(if (ready) GlyphKind.Check else GlyphKind.Download, tint = Color.White, size = 18.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = StarColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = StarColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Pill(
                text = when {
                    ready -> "安装"
                    busy -> "$percent%"
                    else -> "查看"
                },
                color = if (ready) Color(0xFF0C7A48) else StarColors.AccentText,
                background = if (ready) Color(0xFFDDF2E5) else Color(0xFFDFE9FF),
            )
            Spacer(Modifier.width(4.dp))
            Glyph(GlyphKind.ChevronRight, tint = StarColors.TextMuted, size = 16.dp)
        }
        if (busy) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x142E6BFF))) {
                val fraction = when (phase) {
                    UpdatePhase.PROBING -> 0.32f
                    UpdatePhase.VERIFYING -> 1f
                    else -> (percent / 100f).coerceIn(0.03f, 1f)
                }
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(StarColors.Violet500))
            }
        }
    }
}

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onAutoCheck: (Boolean) -> Unit,
    onAutoDownload: (Boolean) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val info = state.info
    val available = info?.available == true
    val latest = info?.latestVersion ?: state.readyVersion ?: BuildConfig.VERSION_NAME
    val phase = state.phase
    val isBusy = phase == UpdatePhase.PROBING || phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.VERIFYING
    val notes = cleanReleaseNotes(info?.notes.orEmpty())
    val asset = info?.asset
    val percent = progressPercent(state.downloaded, state.total.takeIf { it > 0 } ?: (asset?.size ?: 0L))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = !isBusy),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 30.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(StarColors.Panel)
                    .border(1.dp, StarColors.Line, RoundedCornerShape(28.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "版本更新",
                            color = StarColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.3).sp,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "自动识别新版本 · 多源测速 · 从最快线路下载",
                            color = StarColors.TextMuted,
                            fontSize = 11.5.sp,
                        )
                    }
                    IconCircleButton(
                        onClick = onDismiss,
                        size = 32.dp,
                        background = Color(0xFFF4F6FA),
                        borderColor = StarColors.Line,
                    ) {
                        Glyph(GlyphKind.Close, tint = StarColors.TextSecondary, size = 15.dp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                UpdateHeroCard(state, latest, available)
                Spacer(Modifier.height(12.dp))
                AutoUpdateCard(state.autoCheck, state.autoDownload, onAutoCheck, onAutoDownload)

                if (available && notes.isNotBlank() && phase != UpdatePhase.CHECKING) {
                    Spacer(Modifier.height(12.dp))
                    UpdateNotesCard(info!!, notes) { url -> openExternal(context, url) }
                }

                if (available) {
                    if (shouldShowSources(state)) {
                        Spacer(Modifier.height(12.dp))
                        UpdateSourcesCard(state)
                    } else {
                        Spacer(Modifier.height(12.dp))
                        UpdateSourceHint()
                    }
                }

                if (isBusy) {
                    Spacer(Modifier.height(12.dp))
                    UpdateProgressCard(state, percent)
                }

                if (!state.error.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    UpdateErrorCard(state.error)
                }

                Spacer(Modifier.height(16.dp))
                when {
                    phase == UpdatePhase.CHECKING -> {
                        GradientButton("正在检查更新…", onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth())
                    }
                    isBusy -> {
                        GhostButton(
                            text = if (state.cancelling) "正在取消…" else "取消下载",
                            onClick = onCancel,
                            enabled = !state.cancelling,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    phase == UpdatePhase.READY -> {
                        GradientButton(
                            text = "立即安装",
                            onClick = onInstall,
                            modifier = Modifier.fillMaxWidth(),
                            leading = { Glyph(GlyphKind.Download, tint = Color.White, size = 18.dp) },
                        )
                        Spacer(Modifier.height(9.dp))
                        Text(
                            "将打开系统安装器；首次安装需允许「安装未知应用」。\n覆盖安装不会清除现有工程与素材。",
                            color = StarColors.TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    available && (phase == UpdatePhase.AVAILABLE || phase == UpdatePhase.ERROR) -> {
                        GradientButton(
                            text = if (phase == UpdatePhase.ERROR) "重新下载" else "立即下载",
                            onClick = onDownload,
                            modifier = Modifier.fillMaxWidth(),
                            leading = { Glyph(GlyphKind.Download, tint = Color.White, size = 18.dp) },
                        )
                        Spacer(Modifier.height(8.dp))
                        GhostButton("重新检查", onClick = onCheck, modifier = Modifier.fillMaxWidth())
                    }
                    phase == UpdatePhase.UP_TO_DATE -> {
                        GradientButton(
                            text = "重新检查更新",
                            onClick = onCheck,
                            modifier = Modifier.fillMaxWidth(),
                            leading = { Glyph(GlyphKind.Refresh, tint = Color.White, size = 18.dp) },
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { openExternal(context, info?.releaseUrl ?: "$UPDATE_REPO_URL/releases") },
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) {
                            Text("查看历史版本", color = StarColors.AccentText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    else -> {
                        GradientButton(
                            text = if (phase == UpdatePhase.ERROR) "重新检查更新" else "检查更新",
                            onClick = onCheck,
                            modifier = Modifier.fillMaxWidth(),
                            leading = { Glyph(GlyphKind.Refresh, tint = Color.White, size = 18.dp) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateHeroCard(state: UpdateUiState, latest: String, available: Boolean) {
    val phase = state.phase
    val shape = RoundedCornerShape(20.dp)
    val brush = when {
        available && phase == UpdatePhase.READY -> Brush.linearGradient(listOf(Color(0xFFEFFAF3), Color(0xFFE6F5EC)))
        available -> Brush.linearGradient(listOf(Color(0xFFF3F7FF), Color(0xFFE8F0FF)))
        else -> Brush.linearGradient(listOf(Color(0xFFF8F9FC), Color(0xFFF2F4F9)))
    }
    val borderColor = when {
        available && phase == UpdatePhase.READY -> Color(0x26127A48)
        available -> Color(0x292E6BFF)
        else -> StarColors.Line
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(brush)
            .border(1.dp, borderColor, shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("星幕 StarVeil", color = StarColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(1.dp))
                Text("当前版本 v${BuildConfig.VERSION_NAME} · ANDROID", color = StarColors.TextSecondary, fontSize = 11.5.sp)
            }
            if (available && latest != BuildConfig.VERSION_NAME) {
                Pill("v$latest", color = Color.White, background = StarColors.Violet500)
            } else {
                val (label, fg, bg) = when (phase) {
                    UpdatePhase.CHECKING -> Triple("检查中…", StarColors.AccentText, StarColors.AccentSoft)
                    UpdatePhase.UP_TO_DATE -> Triple("已是最新", StarColors.Mint, Color(0xFFE9F7EE))
                    UpdatePhase.READY -> Triple("待安装", StarColors.Mint, Color(0xFFE9F7EE))
                    UpdatePhase.ERROR -> Triple("更新失败", StarColors.Rose, Color(0xFFFFF0EE))
                    else -> Triple("版本更新", StarColors.AccentText, StarColors.AccentSoft)
                }
                Pill(label, color = fg, background = bg)
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(heroSubtitle(state, latest, available), color = StarColors.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

private fun heroSubtitle(state: UpdateUiState, latest: String, available: Boolean): String {
    val info = state.info
    return when {
        state.phase == UpdatePhase.CHECKING -> "正在连接 GitHub 检查最新版本…"
        state.phase == UpdatePhase.UP_TO_DATE -> "当前已是最新版本，星幕会在启动时按设置自动检查更新。"
        state.phase == UpdatePhase.IDLE -> "点击「检查更新」识别 GitHub 上的最新版本，也可以开启自动更新。"
        available -> buildString {
            append("发现新版本 v$latest")
            formatReleaseDate(info?.publishedAt.orEmpty()).takeIf { it.isNotEmpty() }?.let { append(" · 发布于 $it") }
            val size = info?.asset?.size ?: 0L
            if (size > 0L) append(" · 安装包 ${formatBytes(size)}")
        }
        state.phase == UpdatePhase.READY -> "新版本 v$latest 已下载并校验完成，点击下方按钮即可安装。"
        state.phase == UpdatePhase.ERROR -> "检查更新失败，请检查网络后重试。"
        else -> "星幕会检查 GitHub 上的最新版本，并优先从最快下载源更新。"
    }
}

@Composable
private fun AutoUpdateCard(
    autoCheck: Boolean,
    autoDownload: Boolean,
    onAutoCheck: (Boolean) -> Unit,
    onAutoDownload: (Boolean) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFFAFBFD))
            .border(1.dp, StarColors.Line, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        SwitchRow(
            title = "自动检查更新",
            subtitle = "启动时自动识别新版本（30 分钟内不重复检查）",
            checked = autoCheck,
            onChange = onAutoCheck,
        )
        ThinDivider()
        SwitchRow(
            title = "自动下载更新",
            subtitle = "发现新版本后自动测速，并从最快下载源下载",
            checked = autoDownload,
            onChange = onAutoDownload,
        )
    }
}

@Composable
private fun UpdateNotesCard(info: ReleaseInfo, notes: String, onOpenUrl: (String) -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFFAFBFD))
            .border(1.dp, StarColors.Line, shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "更新内容" + if (info.releaseName.isNotBlank()) " · ${info.releaseName}" else "",
                color = StarColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "完整日志",
                color = StarColors.AccentText,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenUrl(info.releaseUrl) }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            notes,
            color = Color(0xFF4B4E5C),
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            maxLines = 10,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun shouldShowSources(state: UpdateUiState): Boolean = when (state.phase) {
    UpdatePhase.PROBING,
    UpdatePhase.DOWNLOADING,
    UpdatePhase.VERIFYING,
    UpdatePhase.READY,
    UpdatePhase.ERROR -> true
    else -> state.probes.isNotEmpty()
}

@Composable
private fun UpdateSourceHint() {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFF5F8FF))
            .border(1.dp, Color(0x1F2E6BFF), shape)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(GlyphKind.Download, tint = StarColors.Violet500, size = 16.dp)
        Spacer(Modifier.width(9.dp))
        Text(
            "下载前会同时测试 GitHub 官方与 4 个镜像源的速度，自动从最快线路下载，并在完成后校验 SHA-256。",
            color = Color(0xFF4D618F),
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
        )
    }
}

@Composable
private fun UpdateSourcesCard(state: UpdateUiState) {
    val info = state.info ?: return
    val probeMap = state.probes.associateBy { it.id }
    val rows = info.sources.sortedWith(
        compareBy<UpdateSource> { s ->
            val p = probeMap[s.id]
            when {
                p == null -> 1
                p.ok -> 0
                else -> 2
            }
        }.thenByDescending { s -> probeMap[s.id]?.speedBps ?: 0L }
    )
    val firstOkId = state.probes.firstOrNull { it.ok }?.id
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下载源测速", color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                when (state.phase) {
                    UpdatePhase.PROBING -> "正在同时测速…"
                    UpdatePhase.DOWNLOADING -> "已选择最快线路"
                    UpdatePhase.VERIFYING -> "下载完成，正在校验"
                    UpdatePhase.READY -> "已从最快线路完成下载"
                    else -> "自动选择最快线路"
                },
                color = StarColors.TextMuted,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { source ->
                val probe = probeMap[source.id]
                val active = state.phase == UpdatePhase.DOWNLOADING && state.activeSourceId == source.id
                SourceRow(
                    source = source,
                    probe = probe,
                    active = active,
                    phase = state.phase,
                    liveSpeed = state.speedBps,
                    fastest = probe?.ok == true && source.id == firstOkId && state.phase != UpdatePhase.DOWNLOADING,
                )
            }
        }
    }
}

@Composable
private fun SourceRow(
    source: UpdateSource,
    probe: SourceProbe?,
    active: Boolean,
    phase: UpdatePhase,
    liveSpeed: Long,
    fastest: Boolean,
) {
    val shape = RoundedCornerShape(14.dp)
    val ok = probe?.ok == true
    val failed = probe != null && !probe.ok
    val pending = probe == null
    val bg = when {
        active -> Color(0xFFF0F5FF)
        failed -> Color(0xFFFAFAFB)
        ok -> Color.White
        else -> Color(0xFFFAFBFD)
    }
    val border = when {
        active -> Color(0x592E6BFF)
        ok -> StarColors.Line
        else -> Color(0x0D181816)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(8.dp).clip(CircleShape).background(
                when {
                    active -> StarColors.Violet500
                    ok -> Color(0xFF12A15F)
                    failed -> Color(0xFFD46A5E)
                    else -> Color(0xFFC8CCD6)
                }
            )
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(source.label, color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(1.dp))
            Text(
                when {
                    pending -> if (phase == UpdatePhase.PROBING) "正在测速…" else "等待测速"
                    failed -> "不可用" + (probe?.error?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                    active -> "正在下载 · ${formatSpeed(liveSpeed)} · 延迟 ${probe?.latencyMs ?: 0} ms"
                    else -> (if (source.url.startsWith("https://github.com/")) "官方直连" else "镜像加速") +
                        " · 延迟 ${probe?.latencyMs ?: 0} ms"
                },
                color = StarColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        when {
            pending -> if (phase == UpdatePhase.PROBING) {
                CircularProgressIndicator(Modifier.size(14.dp), color = StarColors.Violet500, strokeWidth = 2.dp)
            }
            ok && active -> Pill("使用中", color = Color.White, background = StarColors.Violet500)
            ok -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatSpeed(probe?.speedBps ?: 0L), color = StarColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    if (fastest) {
                        Spacer(Modifier.width(6.dp))
                        Pill("最快", color = StarColors.Mint, background = Color(0xFFE9F7EE))
                    }
                }
            }
            else -> Text("不可用", color = StarColors.TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun UpdateProgressCard(state: UpdateUiState, percent: Int) {
    val phase = state.phase
    val shape = RoundedCornerShape(16.dp)
    val title = when (phase) {
        UpdatePhase.PROBING -> "正在测试下载源速度…"
        UpdatePhase.DOWNLOADING -> {
            val label = state.activeSourceId?.let { id -> state.info?.sources?.firstOrNull { it.id == id }?.label } ?: "最快线路"
            "正在从 $label 下载"
        }
        else -> "正在校验安装包完整性…"
    }
    val sub = when (phase) {
        UpdatePhase.PROBING -> "同时测试各下载源，选择速度最快的一条线路"
        UpdatePhase.DOWNLOADING -> {
            val total = state.total.takeIf { it > 0 } ?: (state.info?.asset?.size ?: 0L)
            "${formatBytes(state.downloaded)} / ${formatBytes(total)} · ${formatSpeed(state.speedBps)}"
        }
        else -> "正在核对文件大小与 SHA-256，请稍候"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFF5F8FF))
            .border(1.dp, Color(0x242E6BFF), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = StarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                if (phase == UpdatePhase.PROBING) "测速中" else "$percent%",
                color = StarColors.AccentText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(9.dp))
        if (phase == UpdatePhase.PROBING || phase == UpdatePhase.VERIFYING) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = StarColors.Violet500,
                trackColor = Color(0xFFE3EAF8),
            )
        } else {
            Box(
                Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE3EAF8))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((percent / 100f).coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF6B96FF), StarColors.Violet500)))
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(sub, color = Color(0xFF6B7A9C), fontSize = 11.5.sp)
    }
}

@Composable
private fun UpdateErrorCard(message: String) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFFFF3F1))
            .border(1.dp, Color(0x2EC23629), shape)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(StarColors.Rose))
        Spacer(Modifier.width(9.dp))
        Text(message, color = Color(0xFFA93328), fontSize = 12.sp, lineHeight = 17.sp)
    }
}

private fun openExternal(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}