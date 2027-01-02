package cn.wangstares.starveil

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.model.Project
import cn.wangstares.starveil.record.RecorderController
import cn.wangstares.starveil.ui.AnnouncementDialog
import cn.wangstares.starveil.ui.EditorScreen
import cn.wangstares.starveil.ui.HomeScreen
import cn.wangstares.starveil.ui.loadReleaseNotes
import cn.wangstares.starveil.ui.RecordSetupScreen
import cn.wangstares.starveil.ui.RecordingScreen
import cn.wangstares.starveil.ui.theme.StarVeilTheme
import cn.wangstares.starveil.updater.ReleaseNote
import cn.wangstares.starveil.updater.UpdateManager
import cn.wangstares.starveil.updater.findRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as StarVeilApplication
        val store = app.store
        val updates = app.updates
        setContent {
            StarVeilTheme {
                StarVeilApp(store, updates)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as StarVeilApplication).updates.resumePendingInstallIfNeeded(this)
    }
}

sealed interface Screen {
    data object Home : Screen
    data object RecordSetup : Screen
    data object Recording : Screen
    data class Editor(val projectId: String) : Screen
}

@Composable
fun StarVeilApp(store: ProjectStore, updates: UpdateManager) {
    // 保持 context 引用，供后续扩展使用（如权限状态监听）
    @Suppress("UNUSED_VARIABLE") val ctx = LocalContext.current
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var startupAnnouncement by remember { mutableStateOf<ReleaseNote?>(null) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            projects = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        updates.autoCheckOnLaunch()
        // 新版本首次启动弹出更新公告；关闭时记录 last_seen_version，与桌面端一致。
        val prefs = ctx.applicationContext.getSharedPreferences("starveil.app", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("last_seen_version", "") != BuildConfig.VERSION_NAME) {
            val note = findRelease(BuildConfig.VERSION_NAME, loadReleaseNotes(ctx.applicationContext))
            if (note != null) startupAnnouncement = note
        }
    }

    val recording by RecorderController.recording.collectAsState()
    val completed by RecorderController.completedProject.collectAsState()

    // 录制结束 → 自动进入剪辑台（消费一次性事件）
    LaunchedEffect(completed) {
        val id = completed
        if (id != null) {
            RecorderController.completedProject.value = null
            refresh()
            screen = Screen.Editor(id)
        }
    }

    // 录制状态联动：开始 → 录制页；取消/失败 → 回到对应页面
    LaunchedEffect(recording) {
        if (recording && screen == Screen.RecordSetup) {
            screen = Screen.Recording
        }
        if (!recording && screen == Screen.Recording) {
            delay(600)
            if (screen == Screen.Recording) {
                screen = if (RecorderController.errorMessage.value != null) Screen.RecordSetup else Screen.Home
                refresh()
            }
        }
    }

    BackHandler(enabled = screen == Screen.RecordSetup) {
        screen = Screen.Home
    }

    when (val s = screen) {
        Screen.Home -> HomeScreen(
            store = store,
            projects = projects,
            onRefresh = { refresh() },
            onOpen = { screen = Screen.Editor(it.id) },
            onRecord = { screen = Screen.RecordSetup },
            updates = updates,
        )
        Screen.RecordSetup -> RecordSetupScreen(
            onBack = { screen = Screen.Home },
            onEnterRecording = { screen = Screen.Recording },
        )
        Screen.Recording -> RecordingScreen(onFinishedNavigate = {})
        is Screen.Editor -> EditorScreen(
            projectId = s.projectId,
            onBack = {
                refresh()
                screen = Screen.Home
            },
        )
    }

    startupAnnouncement?.let { note ->
        AnnouncementDialog(
            release = note,
            onClose = {
                ctx.applicationContext.getSharedPreferences("starveil.app", android.content.Context.MODE_PRIVATE)
                    .edit().putString("last_seen_version", BuildConfig.VERSION_NAME).apply()
                startupAnnouncement = null
            },
        )
    }
}