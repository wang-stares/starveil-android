# 星幕 StarVeil · Android 架构

本文说明 Android 端的数据流、录制管线、合成器几何规则与导出管线。几何公式、数据模型与 Windows 端保持逐项一致（对应 `starveil-desktop/docs/architecture.md` 与 `src/lib/{zoom,scene,compose}.ts`）。

## 总览

```
┌─────────────────────────── 录制 ───────────────────────────┐
│ MediaProjection ─┐                                        │
│ 麦克风(可选) ────┴─ MediaRecorder ──▶ files/projects/<id>/source.mp4
│ AccessibilityService.onMotionEvent ─▶ RecorderController（计时 / 点击 / 标记）
│ 结束/放弃 ─▶ ScreenRecordService 生成 project.json ─▶ completedProject(Flow)
└────────────────────────────────────────────────────────────┘
                              │
┌─────────────────────────── 剪辑 ───────────────────────────┐
│ EditorState（project / t / playing / 撤销重做栈）
│   ├─ PreviewFrame：PreviewEngine（按素材懒加载 retriever、480px 预览帧）→ FrameRenderer → ImageBitmap
│   ├─ OriginalAudioPlayer：当前片段原声试听，跟随播放头 / 倍速 / 音量并周期性校正漂移
│   ├─ EditorTimeline：居中播放头时间线（多素材缩略图 + 原声波形 / 可拖拽字幕轨 / 标题轨 / 运镜事件轨）
│   ├─ EditorToolSheet：剪辑 / 音乐 / 运镜 / 调色 / 字幕 / 标题 / 画布 七个底部弹出面板
│   ├─ ColorPickerDialog / TextInputDialog：HSV 取色器、预设命名与工程重命名
│   ├─ UserPresets：filesDir/user_scene_presets.json（我的场景预设）
│   └─ 自动保存：project 变化后 550ms → ProjectStore.save
└────────────────────────────────────────────────────────────┘
                              │
┌─────────────────────────── 导出 ───────────────────────────┐
│ Exporter.export() ── withContext(Dispatchers.Default)
│   ├─ MP4：FrameRenderer.render → ARGB → YUV420 → MediaCodec(H.264) → MediaMuxer(+AAC)
│   └─ M4A：MediaExtractor 音轨 → MediaMuxer
│   publish() → MediaStore Movies/StarVeil（API 29+）
└────────────────────────────────────────────────────────────┘
```

## 数据模型（`model/Models.kt`）

与 Windows 端 `project.json` 相同的 camelCase 结构，`StarJson`（`encodeDefaults = true, ignoreUnknownKeys = true`）：

- `Project { id, name, createdAt, updatedAt, asset, assets[], clicks[], segments[], captions[], titles[], markers[], scene, zoom, audioMute, originalVolume, music? }`
- `Asset { file, width, height, duration, fps, hasAudio, name }` — `assets` 为空时等价于 `[asset]`（旧工程兼容）
- `ClickEvent { id, t, x, y, button, enabled, assetIndex }` — `x/y` 为相对所属素材宽高的 0..1 归一化坐标
- `Segment { id, start, end, speed, crop, rotation, enter, exit, transition, assetIndex }` — 源时间轴区间（秒）+ 所属素材下标
- `Caption { id, start, end, text, text2? }` — 成片时间轴上的双语字幕
- `TitleLayer { id, text, subtext, start, end, x, y, size, color, bgColor, bgOpacity, bold, align, enter, exit, animDuration }` — 成片时间轴上的独立文字标题（旧工程缺省为空）
- `Marker { id, t, label? }` — 成片时间轴上的标记
- `Scene { ratio, bgName, bgFrom, bgTo, bgAngle, padding, radius, shadow, showClicks, captionSize, captionBg, captionBottom, captionColor }`
- `ZoomStyle { enabled, mode, scale, dwell, easing }`

6 套场景预设定义在 `ScenePresets.all`：星幕默认（星夜蓝）、极夜影院、月白卡片、竖屏星语、方寸星河、素净教程。

## 存储（`core/ProjectStore.kt`）

- 位置：`filesDir/projects/<id>/`，内含 `source.<ext>` 与 `project.json`。
- `importFromUri(uri)`：通过 SAF 复制到工程目录 → `MediaMetadataRetriever` 探测（宽高按旋转修正、时长、帧率、是否有音轨）→ 建工程（`segments = [0, duration]`）。
- `list()` 按 `updatedAt` 倒序；`save()` 自动刷新 `updatedAt` 返回新对象；`delete()` 删除整个工程目录。

## 录制（`record/`）

- **`ScreenRecordService`**：`mediaProjection` 类型前台服务，通知常驻计时并提供「结束录制」动作。
  - `ACTION_START`：`startForeground` → 建工程目录 → `MediaProjection` + `registerCallback` → `MediaRecorder`（API 31+ 使用 `MediaRecorder(Context)` 构造，`VIDEO_SOURCE = SURFACE`，`AUDIO_SOURCE = MIC`，MPEG_4 / H.264 / AAC 48kHz）→ `createVirtualDisplay(..., AUTO_MIRROR, recorder.surface)` → `startSession`。
  - `ACTION_PAUSE / ACTION_RESUME`：`MediaRecorder.pause()/resume()` + `RecorderController.setPaused`（计时与点击同时冻结）。
  - `ACTION_STOP`：停录 → 校验文件尺寸与时长（< 0.15s 或 < 1KB 丢弃并报错）→ 写 `project.json`（含 `clicks`、`markers`）→ `completedProject` → 停止前台服务。
  - `ACTION_CANCEL`：停录并删除工程目录。
- **`RecorderController`**：录制态单例（`StateFlow`：`recording / paused / clickCount / markerCount / completedProject / errorMessage`）；`elapsedMs()` = 当前时刻 − 开始时刻 − 累计暂停时长；`addClick(rawX, rawY)` 归一化后记录 `t = activeT()`。
- **`TouchAccessibilityService`**：仅 Android 15+（`Build.VERSION.SDK_INT >= 35`）启用 `serviceInfo.motionEventSources = InputDevice.SOURCE_TOUCHSCREEN`，在 `onMotionEvent` 的 `ACTION_DOWN` 记录点击；不消费事件、不读取节点文字。`accessibility_service_config.xml` 声明 `canRetrieveWindowContent="false"`，只用于接收触控观察回调，不读取界面节点内容。

## 合成器（`render/FrameRenderer.kt`）

`FrameRenderer(project, width, height)` 预计算：

1. `StageLayout = computeLayout(width, height, scene, srcAspect)`：`pad = padding% × min(w,h)`，内容框按源宽高比居中适配；圆角 `radius% × min(框宽, 框高)`；阴影强度映射到 `shadowBlur / shadowOffsetY / shadowAlpha`。
2. 背景位图 `buildBackground(w, h, scene)`：逐像素线性渐变（`bgAngle`）+ 右上星幕蓝光晕 + 左下月白余辉。

`render(canvas, srcT, timelineT, sourceBitmap)` 顺序：

1. 背景 → 阴影（14 层由外向内叠加的圆角矩形，模拟软阴影）
2. `zoomAt(srcT, clicks, zoom)` → `visibleRect(sample)`，按可见区域裁剪源帧并用 `Matrix.setRectToRect` 缩放绘制进内容框
3. 玻璃描边（1px 白色 10% 透明度）
4. 点击涟漪（裁剪在圆角内）：0.72s 生命周期，内圈柔光 + 外环（`1-(1-p)^3` 展开）+ 中心星点
5. 双语字幕（成片时间）：主行加粗 + 副行 0.68 字号，进入 / 退出 0.18s 淡入淡出与 1.2% 高度上浮，底框浓度、底距、颜色、超宽自动缩字号
6. 独立标题图层（成片时间，叠在字幕之后）：位置 `(x%, y%)` 为标题框中心；`fs = max(10, H·size/100)` 超宽按 `0.86W` 等比缩小，行高 `1.18fs`、副行 `0.46fs` 与 `1.35` 行高，内边距 `(0.62fs, 0.34fs)`，圆角 `min(0.34·boxH, 0.42fs)`；入场 `easeOutCubic`（淡入线性 / 上浮 +0.55em / 缩放 0.86→1），出场剩余比例做 `easeInCubic`（淡出 / 上浮 −0.35em / 缩放 1→0.86），与桌面 `titles.ts` / Rust `title_anim_state` 公式一致

预览与导出使用同一个类：预览用约 480px 宽的小位图、按需抽帧；导出按目标分辨率逐帧合成。

## 运镜公式（`core/Geometry.kt`）

与桌面端一致：

- 相邻点击间隔 ≤ `dwell + easing.zoomOut × 0.55` 合并为一次运镜会话
- `zoomIn = smootherstep(start, start + easing.zoomIn, t)`；`zoomOut = 1 - smootherstep(holdEnd, end, t)`
- `z = 1 + (scale - 1) × zoomIn × zoomOut`；`flow` 模式取 `min(scale + 0.08, z)`
- 焦点在会话内多次点击间按 `smootherstep(c.t - pan×0.35, c.t + pan×0.65, t)` 插值
- `visibleRect`：`w = h = 1/z`，左上角 `clamp(focus - w/2, 0, 1-w)`

缓动参数：`silky(0.46, 0.62, 0.58)`、`snappy(0.27, 0.36, 0.36)`、`gentle(0.62, 0.82, 0.72)`。

## 预览（`ui/PreviewView.kt`、`ui/TimelineView.kt`）

- `PreviewEngine`：`ui/PreviewView.kt` 按 `asset.file` 懒建各自的 `MediaMetadataRetriever` 与两路帧缓存（转场 prev/next 各一路），按 `(project, 宽, 高)` 缓存 `FrameRenderer` 与输出位图；`timelineHits` 把成片时间映射到源时间，优先 `getScaledFrameAtTime` 抽取长边不超过 480px 的小帧，失败回退 `getFrameAtTime`。同一素材同一源时间（±1ms）直接复用上一帧；只有输出尺寸变化才丢弃源帧。
- `PreviewFrame`：以约 33ms 间隔轮询最新的 `(project, t)`，有变化才在 `Dispatchers.Default` 上重新合成，避免播放时排队堆积。
- `OriginalAudioPlayer`：`ui/OriginalAudioPlayer.kt` 用 `MediaPlayer` 播放当前活动片段素材的原声，支持音量 / 倍速，450ms 校正一次漂移（偏差 > 550ms 才 seek）；静音、无音轨或切换素材时重新绑定或释放。
- `EditorTimeline`（`ui/TimelineView.kt`）：剪映式时间线，播放头固定在正中，轨道以 `x = 中心 + (tt - t) × pps` 绘制。单指拖动 = 搓动播放头，双指捏合 = 调整 `pps`（14–280 dp/s）；主轨按片段所属素材显示各自的胶片条与可开关原声波形（`rememberWaveforms` / `WaveformExtractor`，按素材分桶缓存 `waveforms/asset-<index>.json`）；下方为字幕轨、独立标题轨与事件轨。轻点主轨选中片段并跳转，轻点字幕 / 标题条选中并打开对应面板；选中片段、字幕、标题均可拖两端手柄或整体平移，开启吸附时吸附播放头、首尾及其他边界（`core/Snap.kt`）；动态缩略图按 `asset.file` 复用。
- **字幕条手势**：按下时先命中已选中字幕的左右手柄（±20dp，取靠近的一侧），否则命中字幕本体进入「平移」模式；移动超过 6dp 开始用 `gestureEdit` 实时改 `start/end`（最短 0.2s，整体平移保持时长并夹在 `0..duration` 内），距播放头 8dp 以内自动吸附；拖动时 `selectedCaptionId` 跟随目标字幕，顶部 `Pill` 显示 `字幕 mm:ss.d → mm:ss.d` / `字幕起点` / `字幕终点`，并触发 `HapticFeedbackType.TextHandleMove`；松手 `endGestureEdit()` 合并为一步撤销，未移动则交给轻点逻辑打开字幕面板。片尾手柄同样会吸附到播放头对应的成片时间。
- **字幕条绘制**：未选中为 62% 透明度琥珀条；选中为星幕蓝底 + 内嵌琥珀条 + 按宽度裁剪的深色正文预览（`clipPath` + `nativeCanvas.drawText`）+ 两端 5dp 宽白色手柄（带蓝色描边与中线，高 `CAP_H + 8dp`，略超出轨道方便抓取）。
- **取色与预设**：`ColorPickerDialog`（`ui/ColorPicker.kt`）用 Compose Canvas 画 HSV 方块与色相条，`awaitEachGesture` 支持点按 + 拖动；`#RRGGBB` 输入由 `ColorMath.normalizeHex/hexToHsv/hsvToHex`（`core/ColorMath.kt`，纯 Kotlin）驱动。「画布」面板的「＋ 存为预设」把当前 `Scene` 经 `TextInputDialog` 命名后写入 `UserPresets`（`filesDir/user_scene_presets.json`，上限 12 套，重名自动加序号），与内置预设共用 `PresetTile`，右上角小 × 删除。
- 胶片缩略图（`ui/Filmstrip.kt`）：`rememberFilmstrip` 按源时长均匀抽取 56 帧（`getScaledFrameAtTime` 优先，失败回退 `getFrameAtTime`），逐帧发布到 `SnapshotStateList`，时间线先出占位色块再逐步点亮；主轨按源时间桶裁剪绘制。`rememberVideoCover` 取首帧用于首页工程卡片。
- 底部工具面板（`ui/EditorTabs.kt`）：`EditSheetContent`（分割 / 删除 / 标记 / 聚焦点列表）、`MotionSheetContent`（自动运镜、风格、三档节奏、缓动、倍率、停留、手动聚焦、本片运镜）、`CaptionSheetContent`（字幕列表、对齐播放头、SRT、字幕样式 + 字幕取色）、`TitleSheetContent`（标题预设、主副标题、九宫格定位、样式颜色、入出场动画）、`SceneSheetContent`（5 画幅、6 内置预设 + 我的预设、6 背景 + 自定义渐变与起止色取色器、布局滑杆、涟漪）。
- 全屏预览：`EditorScreen` 内全屏覆盖层，轻点切换播放、双击或按钮退出；「在预览上点选聚焦点」模式把点击坐标经 `visibleRect` 反算成源画面归一化坐标，调用 `addZoomPointAtPlayhead(x, y)`。
- 播放：`LaunchedEffect(playing)` 用 `withFrameNanos` 累加真实帧间隔推进 `t`，到末尾自动暂停。

## 编辑状态（`editor/EditorState.kt`）

- `project`（`mutableStateOf`）、`t`、`playing`、`selectedSegmentId`、`selectedCaptionId`、`selectedTitleId`、`saved`、`historyVersion`。
- `mutate {}`：入 undo 栈（上限 60）、清空 redo、暂停播放、写回 project、裁剪 `t`、标记未保存。
- 操作：`splitAtPlayhead`（两侧至少 0.12s）、`deleteSelectedSegment`（至少保留 1 段）、`trimSelected("left"|"right")`（至少 0.2s）、`addCaptionAtPlayhead`（默认 2.4s）、`updateCaption / deleteCaption / replaceCaptions`、`addTitleAtPlayhead / selectTitle / updateTitle / deleteTitle`、`addMarker / deleteMarker`、`toggleClick / deleteClick`、`addZoomPointAtPlayhead(x, y)`（手动聚焦点）、`deleteZoomSession`（整次删除合并后的运镜）、`updateScene / applyPreset / updateZoom`、`rename`、`jumpTo / jumpToSource`。
- 拖动修剪用 `beginGestureEdit()` → `gestureEdit {}`（不压撤销栈的实时修改）→ `endGestureEdit()`（整段拖动只记一步撤销，工程没变时不入栈）；双指缩放或手势被打断时 `cancelGestureEdit()` 回滚。片段手柄与字幕条共用同一套手势事务。
- `undo()/redo()` 后会调用 `sanitizeSelection()`：选中片段已不存在则回退到第一段，选中字幕已不存在则清空；`addCaptionAtPlayhead()` 的默认 2.4s 不会越过成片结尾（最短保底 0.2s）。
- 自动保存：`LaunchedEffect(state.project)` 550ms 防抖，保存后若工程未再变则 `markSaved()`。

## 导出（`export/Exporter.kt`）

- **画幅**：`canvasSize(scene.ratio, options.height)` 以 1080p 基准尺寸等比缩放（16:9 → 1920×1080、9:16 → 1080×1920、4:3 → 1440×1080、21:9 → 2520×1080，720p / 2160p 按比例缩放），宽高取偶数；H.264 编码器 `COLOR_FormatYUV420Flexible`，`BITRATE_MODE_VBR`，码率 `w×h×fps×0.16 × 画质系数`（CRF ≤16 → 2.2，≤18 → 1.7，≤20 → 1.35，≤23 → 1.0，否则 0.7），GOP = 1 秒。
- **逐帧循环**：对每个片段按成片帧序计算成片时间 → `timelineToSource` → `getFrameAtTime(OPTION_CLOSEST)`（失败回退 `OPTION_CLOSEST_SYNC` / 上一帧）→ `FrameRenderer.render` → `getPixels` → `fillYuv`（BT.601 limited，支持任意 `pixelStride` / 行填充）→ `queueInputBuffer(pts = frameIndex × 1e6 / fps)` → 排空编码器输出写入 `MediaMuxer`。
  - **成片时间 vs 源时间（v0.4 修复）**：`srcT = seg.start + localT` 用于取帧与涟漪，`timelineT = frameIndex / outFps`（输出帧序号换算的成片时间，与 PTS 严格一致）用于字幕；旧实现误用 `seg.start + localT`，剪掉片头或分割后字幕在成片里的出现时刻会整体错位。
  - **排空**：写入 EOS 后 `dequeueOutputBuffer` 最多等待 60 × 50ms 再判超时，避免慢编码器偶发失败。
- **音轨**：视频编码完成后，同一个已选中音轨的 `MediaExtractor` 按片段 `seekTo(PREVIOUS_SYNC)` 重映射 PTS 写入 muxer（`outAccumUs + (pts - startUs)`），实现与剪辑片段一致的裁切拼接；**不再 `unselectTrack`**（旧实现在读取采样前取消了音轨选择，`readSampleData` 读不到数据，成片会整条丢音轨）。源文件无音轨时自动跳过（无声成片）；音频采样 `flags = 0`。
- **YUV 写入（v0.4 兼容性修复）**：`COLOR_FormatYUV420Flexible` 的输入 `Image` 在部分机型上是 **NV12 两平面**格式（`planes.size == 2`，UV 交错、`pixelStride = 2`），旧实现直接取 `planes[2]` 会越界崩溃；现在按 `planes.size >= 3` 走 I420 平面写入，否则按 UV 交错写入 `planes[1]`。Y 平面按 `rowStride / pixelStride` 写入，兼容行填充。
- **保持常亮**：`ExportDialog` 在 `exporting` 期间为主 Activity 加 `FLAG_KEEP_SCREEN_ON`，结束时清除。
- **M4A**：直接复制裁剪后的音轨到 `.m4a`。
- **发布**：API 29+ 通过 `MediaStore` 写入 `Movies/StarVeil` 或 `Music/StarVeil`（`IS_PENDING` 占位，写完清除）；旧系统写入 `externalFilesDir`。
- **进度与取消**：`onProgress(percent, stage)` 回调（经主线程 `Handler` 更新 UI）；`isCancelled` 轮询时抛出 `ExportCancelled` 并清理临时文件。
- 命名：`<工程名>_<时间戳>.mp4 / .m4a`。

## 校验与测试

- **JVM 单元测试**（`app/src/test/java/cn/wangstares/starveil/`，54 项）：`GeometryTest`（clamp/smoothstep/画布尺寸/布局/运镜会话合并与峰值/flow 额外推进/可见矩形/时间线映射）、`ColorMathTest`（HSV ↔ HEX 往返、规范色值、亮度）、`SrtTest`（时间格式、解析容错、往返）、`FpsTest`（15–240 夹取、连续整数、素材默认帧率、120 / 165 / 185 / 240 预设、硬件帧率上限夹取）、`ModelsTest`（project.json 往返、忽略未知字段、默认值、预设结构）、`UserPresetsTest`（编解码、重名去重、长度限制）、`UpdateLogicTest`（SemVer 比较、Release JSON 解析、速率限制错误、APK 资产选择、digest 解析、URL 白名单、API 兜底地址、Content-Range 解析、HTML 类型识别、发布说明清理与单位格式化）。纯 Kotlin 逻辑不依赖 Android 运行时。
- **Android Lint**：`./gradlew lintDebug` 0 error（`windowLightNavigationBar` 标明 `tools:targetApi="27"`；`rememberVideoCover` 不再用 `produceState`）。
- **构建校验**：`./gradlew assembleDebug` + `aapt dump badging` 核对 `versionCode/versionName`。

## 线程模型

| 线程 | 工作 |
| --- | --- |
| Main | Compose 重组、`withFrameNanos` 播放推进、MediaRecorder 控制、MediaProjection 回调 |
| `Dispatchers.Default` | 预览合成（`PreviewEngine.render`，内部 `@Synchronized`）、导出逐帧合成与编码（`Exporter.export`） |
| `Dispatchers.IO` | 工程读写、SAF 导入、SRT 文件读写、MediaStore 发布 |
| AccessibilityService 主线程 | `onMotionEvent` 仅写入内存列表（`@Volatile` 字段 + `synchronized`） |

## 已知边界

- 预览按需抽帧约 12–15 fps，与导出结果逐帧一致但实时播放不够丝滑（导出走完整逐帧合成）；暂停状态下改场景 / 字幕会复用同一源帧。
- 「我的预设」只存本机 `filesDir/user_scene_presets.json`，不随 `project.json` 同步到桌面端；内置模型字段未改动，与桌面端保持兼容。
- 点击采集仅 Android 15+；其余版本 `clicks` 为空，界面会自动隐藏点击列表并给出说明。
- 导出过程依赖前台 Activity 存活（应用进程被杀会中断导出，临时文件残留在 `cacheDir`）。
- 横向 / 竖屏旋转：录制以开始录制时的显示尺寸为准；录制中旋转屏幕可能产生尺寸变化，建议锁定方向演示。
## 版本更新（v0.11.1 重写下载链路）

- **`updater/UpdateLogic.kt`**：纯 Kotlin 逻辑（SemVer 解析比较、GitHub Release JSON 解析、4 个下载源构造与 URL 白名单、API 兜底地址、Content-Range 解析、HTML Content-Type 识别、SHA-256 digest 解析、发布说明清洗），全部可 JVM 单测。
- **`updater/UpdateManager.kt`**：`StateFlow<UpdateUiState>` 状态机；SharedPreferences 保存自动检查 / 自动下载开关、最近自动检查时间、已下载版本与路径；检查更新在 GitHub API 直连失败后依次走 `gh-proxy.com` / `gh-proxy.org`；下载协程使用 `HttpURLConnection` 按 1 MiB 分块 Range 请求（连接 5s / 读取 8s），6 秒内不足 128 KiB 判过慢，拒绝 HTML、校验 `Content-Range` 起点/总大小，每条线路最多失败 2 次后自动换源；`.part` 失败或取消时保留，继续下载从断点续传；完整后校验大小、SHA-256 与 APK Zip（含 `AndroidManifest.xml`）并重命名为 `filesDir/updates/StarVeil-v<version>.apk`。
- **`ui/UpdateDialog.kt`**：全屏居中更新弹窗（版本对比 hero、自动更新开关、更新内容、单条进度条与当前线路、断点续传提示、错误提示、按阶段切换的「继续下载 / 立即安装 / 用浏览器打开发布页」按钮）；首页设置按钮与「设置 → 关于与更新」可触发安装；`ui/components/Glyphs.kt` 新增 Download / Refresh 图标。
- **安装**：`FileProvider`（`${applicationId}.fileprovider`，路径 `res/xml/file_paths.xml` 指向 `filesDir/updates/`）+ `ACTION_VIEW`（`application/vnd.android.package-archive`），首次无「安装未知应用」权限时跳系统授权页，`MainActivity.onResume` 中自动续接安装。
- **签名**：`app/build.gradle.kts` 的 `signingConfigs.stable` 引用仓库内 `keystore/starveil-dev.jks`（可用 `STARVEIL_STORE_PASSWORD` / `STARVEIL_KEY_ALIAS` / `STARVEIL_KEY_PASSWORD` 覆盖），debug / release 都使用该签名；这是自分发签名，正式上架商店前应替换为自己的发布密钥。

## 高帧率录制与导出（v0.12.0）

- **统一区间**：`core/Fps.kt` 的 `FPS_MIN` / `FPS_MAX` 为 15 / 240，`FPS_PRESETS` 扩充到 24 / 30 / 50 / 60 / 90 / 120 / 144 / 165 / 180 / 185 / 240；`clampFps` 同时服务录制、导出与 UI，`fpsFromAsset` 默认跟随素材帧率（300 fps 以上封顶 240）。
- **录制回退**：`ScreenRecordService` 按 `请求帧率 → 180 → 165 → 144 → 120 → 90 → 60 → 30` 逐级尝试 `MediaRecorder.prepare()`，无法达到所选高帧率时自动改用设备真正能录的最高档并 Toast 提示，工程 `RecordConfig.fps` 记录实际帧率，避免直接失败。
- **导出硬件上限**：`Exporter.resolveEncoderFps` 用 `MediaCodecInfo.VideoCapabilities.getSupportedFrameRatesFor(w, h)` 与 `areSizeAndRateSupported` 把 120 / 165 / 185 / 240 fps 收拢到当前 H.264 / HEVC 编码器在目标分辨率下真实支持的最高帧率；`ExportResult.fpsUsed` / `fpsLimited` 回传给完成页显示实际帧率与降档说明。
- **UI**：`FpsPicker` 的预设行使用 `horizontalScroll`，窄屏可横向滑动查看全部 11 个预设；滑杆仍为 1 fps 步进。


## 首页与设置家族式改版（v0.13.0）

- `ui/HomeScreen.kt`：一级页面保持一屏不纵向滚动。顶部品牌 + 设置圆钮；大号「我的项目」标题；两张 `HomeActionCard` 入口卡（录制 / 导入，窄高屏自动压缩）；有项目时显示「全部项目」横向卡片行，无项目时显示 `EmptyHomeState`（图标、说明与三步流程）。移除原营销渐变主卡与「更多」里的 `FeatureCard` 功能推广。
- `ui/SettingsSheet.kt`：复用 `StarBottomSheet`（新增固定 `header` / `footer` 插槽），顶部胶囊页签「通用 / 素材库 / 关于与更新」；通用含录制说明、保存位置与自动更新开关；素材库页内嵌 `LibraryContent`；关于页包含版本信息、检查更新、五步使用指南与外部链接。
- `ui/HomeScreen.kt` 导入流程：`ActivityResultContracts.OpenMultipleDocuments()` 逐个 `ProjectStore.importFromUri`，单个视频直接 `onOpen` 进入剪辑台，多个视频留在首页并 toast 汇总；`ProjectPosterCard` 底部固定显示「继续剪辑 → / 重命名 / 删除」。
- `ui/components/Glyphs.kt`：新增 `GlyphKind.Settings` 三组滑杆图标；`ui/StarBottomSheet.kt`：支持 `header`、`footer` 并保持底部导航栏安全区。
