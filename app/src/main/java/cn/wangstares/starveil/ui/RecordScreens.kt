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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import cn.wangstares.starveil.ui.components.Segmented
import cn.wangstares.starveil.ui.components.StarSwitch
import cn.wangstares.starveil.ui.components.StarVeilBackground
import cn.wangstares.starveil.ui.components.SwitchRow
import cn.wangstares.starveil.ui.components.ToastPill
import cn.wangstares.starveil.ui.theme.StarColors
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun RecordSetupScreen(onBack: () -> Unit, onEnterRecording: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var fps by remember { mutableIntStateOf(30) }
    var mic by remember { mutableStateOf(true) }
    var clicks by remember { mutableStateOf(TouchAccessibilityService.isSupported()) }
    var accessibilityOn by remember { mutableStateOf(TouchAccessibilityService.isEnabled(ctx)) }
    var toast by remember { mutableStateOf<String?>(null) }

    val recording by RecorderController.recording.collectAsState()
    val errorMsg by RecorderController.errorMessage.collectAsState()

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
                putExtra(ScreenRecordService.EXTRA_CLICKS, clicks && TouchAccessibilityService.isSupported())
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

    StarVeilBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconCircleButton(onClick = onBack) { Glyph(GlyphKind.Back, tint = StarColors.TextPrimary, size = 20.dp) }
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text("新建录制", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("选好参数，星幕会在录屏时同步记录点击位置", color = StarColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.height(18.dp))

            // ---------------- 录制设置 ----------------
            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                SectionLabel("录制设置")
                Spacer(Modifier.height(12.dp))
                Text("工程名称", color = StarColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC0B0913)).border(1.dp, StarColors.Line, RoundedCornerShape(12.dp)).padding(horizontal = 13.dp),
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
                Spacer(Modifier.height(16.dp))
                Text("帧率", color = StarColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("30" to "30 fps · 推荐", "60" to "60 fps · 高刷屏"), fps.toString(), { fps = it.toInt() }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    title = "麦克风讲解",
                    subtitle = "收录你的口播声音，与画面同步写入视频",
                    checked = mic,
                    onChange = { mic = it },
                )
                SwitchRow(
                    title = "点击自动运镜",
                    subtitle = if (TouchAccessibilityService.isSupported()) "记录每次点按的位置，剪辑时自动推近与回落" else "触控观察需要 Android 15 及以上；当前系统仅记录画面",
                    checked = clicks && TouchAccessibilityService.isSupported(),
                    onChange = { clicks = it },
                    enabled = TouchAccessibilityService.isSupported(),
                    trailing = if (TouchAccessibilityService.isSupported()) null else ({ Pill("需 Android 15+", color = StarColors.Amber, background = Color(0x24FFB86B)) }),
                )
            }

            // ---------------- 触控观察 ----------------
            if (clicks && TouchAccessibilityService.isSupported()) {
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("触控观察（无障碍服务）", color = StarColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "仅用于在录制中记录「点按」的位置与时刻；不读取屏幕文字、不拦截触摸、数据只存本机。",
                                color = StarColors.TextMuted, fontSize = 11.5.sp, lineHeight = 17.sp,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Pill(if (accessibilityOn) "已开启" else "未开启", color = if (accessibilityOn) StarColors.Mint else StarColors.Amber, background = if (accessibilityOn) Color(0x248FE3CF) else Color(0x24FFB86B), dot = true)
                    }
                    Spacer(Modifier.height(12.dp))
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
                            onClick = {
                                accessibilityOn = TouchAccessibilityService.isEnabled(ctx)
                                toast = if (accessibilityOn) "触控观察已开启，录制时会自动记录点击" else "还没有检测到开启，请在「已下载的服务」里打开星幕"
                            },
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                    }
                }
            }

            // ---------------- 须知 ----------------
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp), color = Color(0x99120E20)) {
                SectionLabel("录制须知", color = StarColors.TextMuted)
                Spacer(Modifier.height(8.dp))
                TipLine("星幕将录制整个屏幕（包括状态栏与通知），开始前建议打开勿扰模式并清理敏感通知。")
                TipLine("录制中可以切到任意应用演示操作，星幕会在通知栏常驻计时；点通知即可返回结束录制。")
                TipLine("点击「结束录制」后会自动生成工程并进入剪辑台；原始素材只保存在本机。")
            }

            Spacer(Modifier.height(22.dp))
            GradientButton(
                text = "开始录制",
                onClick = { start() },
                enabled = !recording,
                height = 54.dp,
                modifier = Modifier.fillMaxWidth(),
                leading = { Glyph(GlyphKind.Record, tint = Color(0xFF140D2B), size = 16.dp) },
            )
            Spacer(Modifier.height(8.dp))
            Text("接下来系统会弹出录屏授权确认，请选择「立即开始」", color = StarColors.TextMuted, fontSize = 11.5.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(26.dp))
        }

        if (toast != null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp, start = 24.dp, end = 24.dp)) {
                ToastPill(toast!!)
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
            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(14.dp), color = Color(0x99120E20)) {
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
                leading = { Glyph(GlyphKind.Stop, tint = Color(0xFF140D2B), size = 16.dp) },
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
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x269B7BFF)), contentAlignment = Alignment.Center) {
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