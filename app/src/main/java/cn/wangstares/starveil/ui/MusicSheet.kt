package cn.wangstares.starveil.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangstares.starveil.StarVeilApplication
import cn.wangstares.starveil.editor.EditorState
import cn.wangstares.starveil.model.LibraryItem
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.StarSlider
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private fun fmtMusicClock(sec: Double): String {
    val total = sec.coerceAtLeast(0.0).roundToInt()
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

/** 剪辑台「音乐」面板：当前配乐音量 / 移除 + 素材库音乐（扫描、导入、排序、一键设为配乐）。 */
@Composable
fun MusicSheetContent(state: EditorState, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as StarVeilApplication
    val library = app.library
    val scope = rememberCoroutineScope()
    var attaching by remember { mutableStateOf(false) }

    fun useMusic(item: LibraryItem) {
        if (attaching) return
        attaching = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { state.store.attachMusic(state.project.id, item, library.fileOf(item)) }
            }
            attaching = false
            result.onSuccess { track ->
                state.mutate { p -> p.copy(music = track) }
                toast("已把「${item.name}」设为配乐")
            }.onFailure { toast(it.message ?: "设置配乐失败") }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val music = state.project.music
        GlassCard(
            Modifier.fillMaxWidth(),
            padding = PaddingValues(13.dp),
            shape = RoundedCornerShape(16.dp),
            color = if (music != null) Color(0xFFF4F8FF) else StarColors.Panel,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(StarColors.AccentSoft),
                    contentAlignment = Alignment.Center,
                ) { Glyph(GlyphKind.Music, tint = StarColors.Violet300, size = 18.dp) }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(
                        music?.name ?: "还没有配乐",
                        color = StarColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                    )
                    Text(
                        if (music != null) {
                            (if (music.duration > 0) "时长 ${fmtMusicClock(music.duration)} · " else "") +
                                "自动循环到成片结束" + if (state.project.audioMute) " · 原声已静音" else ""
                        } else {
                            "从下方素材库选一首音乐，导出时自动与原声混合"
                        },
                        color = StarColors.TextMuted, fontSize = 10.5.sp, lineHeight = 14.sp,
                    )
                }
                if (music != null) {
                    Text(
                        "移除",
                        color = StarColors.Rose,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            state.mutate { p -> p.copy(music = null) }
                            toast("已移除配乐")
                        }.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            if (music != null) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("配乐音量", color = StarColors.TextSecondary, fontSize = 11.5.sp, modifier = Modifier.width(56.dp))
                    Box(Modifier.weight(1f)) {
                        StarSlider(
                            value = music.volume.toFloat().coerceIn(0f, 100f),
                            onValueChange = { v ->
                                state.mutate { p -> p.copy(music = p.music?.copy(volume = v.toDouble())) }
                            },
                            range = 0f..100f,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${music.volume.roundToInt()}%", color = StarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(38.dp))
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("淡入时长", color = StarColors.TextSecondary, fontSize = 11.5.sp, modifier = Modifier.width(56.dp))
                    Box(Modifier.weight(1f)) {
                        StarSlider(
                            value = music.fadeIn.toFloat().coerceIn(0f, 5f),
                            onValueChange = { v ->
                                state.mutate { p -> p.copy(music = p.music?.copy(fadeIn = v.toDouble().coerceIn(0.0, 5.0))) }
                            },
                            range = 0f..5f,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(String.format(Locale.US, "%.1fs", music.fadeIn), color = StarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(38.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("淡出时长", color = StarColors.TextSecondary, fontSize = 11.5.sp, modifier = Modifier.width(56.dp))
                    Box(Modifier.weight(1f)) {
                        StarSlider(
                            value = music.fadeOut.toFloat().coerceIn(0f, 5f),
                            onValueChange = { v ->
                                state.mutate { p -> p.copy(music = p.music?.copy(fadeOut = v.toDouble().coerceIn(0.0, 5.0))) }
                            },
                            range = 0f..5f,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(String.format(Locale.US, "%.1fs", music.fadeOut), color = StarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(38.dp))
                }
                Text("淡入从片头开始，淡出在成片结尾结束；导出时生效。", color = StarColors.TextMuted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        }

        SectionLabel("音乐素材库")
        LibraryContent(
            kind = "audio",
            onKindChange = null,
            canUseMusic = true,
            toast = toast,
            onUseMusic = { useMusic(it) },
        )
        Spacer(Modifier.height(2.dp))
    }
}
