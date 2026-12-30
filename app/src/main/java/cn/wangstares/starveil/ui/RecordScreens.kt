package cn.wangstares.starveil.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import cn.wangstares.starveil.record.RecorderController
import cn.wangstares.starveil.record.ScreenRecordService
import cn.wangstares.starveil.record.TouchAccessibilityService
import cn.wangstares.starveil.ui.components.GhostButton
import cn.wangstares.starveil.ui.components.GlassCard
import cn.wangstares.starveil.ui.components.Glyph
import cn.wangstares.starveil.ui.components.GlyphKind
import cn.wangstares.starveil.ui.components.GradientButton
import cn.wangstares.starveil.ui.components.IconCircleButton
import cn.wangstares.starveil.ui.components.Pill
import cn.wangstares.starveil.ui.components.SectionLabel
import cn.wangstares.starveil.ui.components.FpsPicker
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 新建录制页（v0.8）：参数都在一屏内，不需要上下滚动。
 * 工程名称、触控观察说明与录制须知收进右上角「选项」二级面板。
 */
@Composable
fun RecordSetupScreen(onBack: () -> Unit, onEnterRecording: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var fps by remember { mutableIntStateOf(30) }
    var mic by remember { mutableStateOf(true) }
    var clicks by remember { mutableStateOf(TouchAccessibilityService.isSupported()) }
    var accessibilityOn by remember { mutableStateOf(TouchAccessibilityService.isEnabled(ctx)) }
    var toast by remember { mutableStateOf<String?>(null) }
    var showOptions by remember { mutableStateOf(false) }

    val recording by RecorderController.recording.collectAsState()
    val errorMsg by RecorderController.errorMessage.collectAsState()
    val clickSupported = TouchAccessibilityService.isSupported()
    val clickActive = clicks && clickSupported

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityOn = TouchAccessibilityService.isEnabled(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600)
            toast = null
        }
    }
    LaunchedEffect(errorMsg) {
        if (errorMsg != null) {
            toast = errorMsg
            RecorderController.errorMessage.value = null
        }
    }
    LaunchedEffect(recording) {
        if (recording) onEnterRecording()
    }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            val intent = Intent(ctx, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
                putExtra(ScreenRecordService.EXTRA_NAME, name)
                putExtra(ScreenRecordService.EXTRA_FPS, fps)
                putExtra(ScreenRecordService.EXTRA_MIC, mic)
                putExtra(ScreenRecordService.EXTRA_CLICKS, clickActive)
            }
            ContextCompat.startForegroundService(ctx, intent)
        } else {
            toast = "需要允许系统录屏，才能开始录制"
        }
    }

    fun launchProjection() {
        val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (mic && ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            mic = false
            toast = "未获得麦克风权限，本次将不录制讲解声音"
        }
        if (!RecorderController.recording.value) launchProjection()
    }

    fun start() {
        val perms = ArrayList<String>()
        if (mic) perms.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (perms.isEmpty()) launchProjection() else permissionLauncher.launch(perms.toTypedArray())
    }

    fun refreshAccessibility() {
        accessibilityOn = TouchAccessibilityService.isEnabled(ctx)
        toast = if (accessibilityOn) "触控观察已开启，录制时会自动记录点击" else "还没有检测到开启，请在「已下载的服务」里打开星幕"
    }

    StarVeilBackground {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconCircleButton(onClick = onBack, size = 38.dp, background = StarColors.Panel, borderColor = StarColors.Line) {
                        Glyph(GlyphKind.Back, tint = StarColors.TextPrimary, size = 19.dp)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("新建录制", color = StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(
                            "一屏设好就能开录，名称与须知在「选项」里",
                            color = StarColors.TextMuted, fontSize = 11.sp,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.clip(RoundedCornerShape(50)).clickable { showOptions = true }.padding(vertical = 4.dp)) {
                        Pill("选项", color = StarColors.AccentText, background = StarColors.AccentSoft)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ---------------- 一屏核心设置 ----------------
                GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                    FpsPicker(fps = fps, onChange = { fps = it }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        title = "麦克风讲解",
                        subtitle = "同步录入口播声音",
                        checked = mic,
                        onChange = { mic = it },
                    )
                    SwitchRow(
                        title = "点击自动运镜",
                        subtitle = if (clickSupported) "记录每次点按，剪辑时自动推近与回落" else "需要 Android 15 及以上；当前系统只录画面",
                        checked = clickActive,
                        onChange = { clicks = it },
                        enabled = clickSupported,
                    )
                    if (!clickSupported) {
                        // 不支持触控观察的旧系统上，在开关行下方补一条简洁说明
                        Text(
                            "当前系统不支持记录点击，仍可正常录屏，剪辑时手动加聚焦点。",
                            color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        )
                    }
                    if (clickActive) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF6F8FB))
                                .border(1.dp, StarColors.Line, RoundedCornerShape(12.dp))
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(7.dp).clip(RoundedCornerShape(50))
                                    .background(if (accessibilityOn) StarColors.Mint else StarColors.Amber)
                            )
                            Spacer(Modifier.width(7.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (accessibilityOn) "触控观察已开启" else "还差一步：开启触控观察",
                                    color = StarColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (accessibilityOn) "录制时会自动记录每次点按位置" else "仅记录点按位置与时刻，不读取屏幕内容",
                                    color = StarColors.TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            if (!accessibilityOn) {
                                Spacer(Modifier.width(6.dp))
                                SmallChip("去开启") { TouchAccessibilityService.openSettings(ctx) }
                                Spacer(Modifier.width(5.dp))
                                SmallChip("刷新") { refreshAccessibility() }
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                Text(
                    "下一步系统会弹出录屏授权，请选择「立即开始」",
                    color = StarColors.TextMuted,
                    fontSize = 11.5.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                GradientButton(
                    text = "开始录制",
                    onClick = { start() },
                    enabled = !recording,
                    height = 54.dp,
                    modifier = Modifier.fillMaxWidth(),
                    leading = { Glyph(GlyphKind.Record, tint = Color.White, size = 16.dp) },
                )
                Spacer(Modifier.height(8.dp))
            }

            if (toast != null) {
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp, start = 24.dp, end = 24.dp)) {
                    ToastPill(toast!!)
                }
            }

            // ---------------- 选项（二级面板，可滚动） ----------------
            if (showOptions) {
                StarBottomSheet(
                    title = "录制选项",
                    subtitle = "工程名称 · 触控观察 · 录制须知",
                    leading = GlyphKind.Sparkle,
                    onDismiss = { showOptions = false },
                    heightFraction = 0.80f,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionLabel("工程名称")
                        Box(
                            Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFF6F8FB))
                                .border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)).padding(horizontal = 13.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = name,
                                onValueChange = { if (it.length <= 30) name = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = StarColors.TextPrimary, fontSize = 14.5.sp),
                                cursorBrush = SolidColor(StarColors.Violet400),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (name.isEmpty()) Text("默认：星幕录制 + 日期时间", color = StarColors.TextMuted, fontSize = 14.sp)
                                    inner()
                                },
                            )
                        }
                        Text(
                            "留空会自动命名为「星幕录制 + 日期时间」，之后也能在首页重命名。",
                            color = StarColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                        )

                        if (clickSupported) {
                            SectionLabel("触控观察（无障碍服务）")
                            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("用于记录点击位置", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            "仅用于在录制中记录「点按」的位置与时刻；不读取屏幕文字、不拦截触摸、数据只存本机。",
                                            color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Pill(
                                        if (accessibilityOn) "已开启" else "未开启",
                                        color = if (accessibilityOn) StarColors.Mint else StarColors.Amber,
                                        background = if (accessibilityOn) Color(0x1F0C7A48) else Color(0x1FB7791F),
                                        dot = true,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!accessibilityOn) {
                                        GhostButton(
                                            text = "去系统设置开启",
                                            onClick = { TouchAccessibilityService.openSettings(ctx) },
                                            modifier = Modifier.weight(1f),
                                            height = 42.dp,
                                            contentColor = StarColors.Violet300,
                                        )
                                    }
                                    GhostButton(
                                        text = if (accessibilityOn) "重新检查状态" else "我已开启，刷新",
                                        onClick = { refreshAccessibility() },
                                        modifier = Modifier.weight(1f),
                                        height = 42.dp,
                                    )
                                }
                            }
                        }

                        SectionLabel("录制须知")
                        GlassCard(
                            Modifier.fillMaxWidth(),
                            padding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                            color = Color(0xFFF6F8FB),
                        ) {
                            TipLine("星幕将录制整个屏幕（包括状态栏与通知），开始前建议打开勿扰模式并清理敏感通知。")
                            TipLine("录制中可以切到任意应用演示操作，星幕会在通知栏常驻计时；点通知即可返回结束录制。")
                            TipLine("点击「结束录制」后会自动生成工程并进入剪辑台；原始素材只保存在本机。")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TipLine(text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.padding(top = 6.dp).size(5.dp).clip(RoundedCornerShape(50)).background(StarColors.Violet400))
        Spacer(Modifier.width(8.dp))
        Text(text, color = StarColors.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

@Composable
fun RecordingScreen(onFinishedNavigate: () -> Unit) {
    val ctx = LocalContext.current
    val recording by RecorderController.recording.collectAsState()
    val paused by RecorderController.paused.collectAsState()
    val clickCount by RecorderController.clickCount.collectAsState()
    val markerCount by RecorderController.markerCount.collectAsState()
    var elapsed by remember { mutableLongStateOf(0L) }
    var confirmCancel by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(recording, paused) {
        while (recording) {
            elapsed = RecorderController.elapsedMs()
            delay(60)
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(1800); toast = null }
    }

    val pulse by rememberInfiniteTransition(label = "rec-pulse").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )

    StarVeilBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(26.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).alpha(if (paused) 0.35f else pulse).clip(RoundedCornerShape(50)).background(if (paused) StarColors.Amber else StarColors.Rose))
                Spacer(Modifier.width(8.dp))
                Text(if (paused) "已暂停" else "正在录制", color = if (paused) StarColors.Amber else StarColors.Star, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 2.sp)
            }
            Spacer(Modifier.height(26.dp))

            // 计时
            Text(
                formatClock(elapsed),
                fontFamily = MaterialTheme.typography.displaySmall.fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 74.sp,
                color = StarColors.Star,
            )
            Text(
                if (paused) "暂停期间不会写入画面与点击计时" else "可以切到任意应用开始演示，星幕在后台持续录制",
                color = StarColors.TextMuted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp),
            )

            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                StatCard(Modifier.weight(1f), "已记录点击", clickCount.toString(), GlyphKind.Sparkle)
                StatCard(Modifier.weight(1f), "标记点", markerCount.toString(), GlyphKind.Marker)
            }
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(14.dp), color = Color(0xFFF6F8FB)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandDot()
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if ((RecorderController.config?.clicks == true)) "每次点按都会成为剪辑时的自动运镜焦点；录制结束后统一生成。" else "本次未开启点击自动运镜，录制结束可在剪辑台手动调节缩放。",
                        color = StarColors.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(
                    text = if (paused) "继续录制" else "暂停",
                    onClick = {
                        ContextCompat.startForegroundService(ctx, ScreenRecordService.pauseResumeIntent(ctx, !paused))
                    },
                    modifier = Modifier.weight(1f),
                    height = 52.dp,
                    contentColor = StarColors.TextPrimary,
                    leading = { Glyph(if (paused) GlyphKind.Record else GlyphKind.Pause, tint = StarColors.Violet300, size = 16.dp) },
                )
                GhostButton(
                    text = "打一个标记",
                    onClick = {
                        RecorderController.addMarker()
                        toast = "已在当前时刻打上标记"
                    },
                    modifier = Modifier.weight(1f),
                    height = 52.dp,
                    contentColor = StarColors.TextPrimary,
                    leading = { Glyph(GlyphKind.Marker, tint = StarColors.Moon, size = 16.dp) },
                )
            }
            Spacer(Modifier.height(10.dp))
            GradientButton(
                text = "结束录制",
                onClick = {
                    ContextCompat.startForegroundService(ctx, ScreenRecordService.stopIntent(ctx, cancel = false))
                    onFinishedNavigate()
                },
                height = 56.dp,
                modifier = Modifier.fillMaxWidth(),
                leading = { Glyph(GlyphKind.Stop, tint = Color.White, size = 16.dp) },
            )
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { confirmCancel = true }) {
                Text("放弃本次录制", color = StarColors.TextMuted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
        }

        if (toast != null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp)) { ToastPill(toast!!) }
        }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            containerColor = StarColors.Elevated,
            title = { Text("放弃本次录制？", color = StarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("已录制的画面、点击和标记都会被丢弃，不会生成工程。", color = StarColors.TextSecondary, fontSize = 13.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    ContextCompat.startForegroundService(ctx, ScreenRecordService.stopIntent(ctx, cancel = true))
                }) { Text("放弃", color = StarColors.Rose, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("继续录制", color = StarColors.TextSecondary) } },
        )
    }
}

@Composable
private fun StatCard(modifier: Modifier, label: String, value: String, glyph: GlyphKind) {
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(StarColors.Panel.copy(alpha = 0.9f)).border(1.dp, StarColors.Line, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(StarColors.AccentSoft), contentAlignment = Alignment.Center) {
            Glyph(glyph, tint = StarColors.Violet300, size = 18.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(value, color = StarColors.Star, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, color = StarColors.TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun BrandDot() {
    Glyph(GlyphKind.Sparkle, tint = StarColors.Violet300, size = 16.dp, filled = true)
}

private fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}