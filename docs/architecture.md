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
│   ├─ PreviewFrame：PreviewEngine → FrameRenderer(小尺寸) → ImageBitmap
│   ├─ EditorTimeline：居中播放头胶片时间线（缩略图 / 字幕轨 / 运镜事件轨）
│   ├─ EditorToolSheet：剪辑 / 运镜 / 字幕 / 画布 四个底部弹出面板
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

- `Project { id, name, createdAt, updatedAt, asset, clicks[], segments[], captions[], markers[], scene, zoom }`
- `Asset { file, width, height, duration, fps, hasAudio }`
- `ClickEvent { id, t, x, y, button, enabled }` — `x/y` 为相对录制区域宽高的 0..1 归一化坐标
- `Segment { id, start, end }` — 源时间轴区间（秒），成片时间 = 片段时长之和
- `Caption { id, start, end, text, text2? }` — 成片时间轴上的双语字幕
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

- `PreviewEngine`：持有一个 `MediaMetadataRetriever`、按 `(project, 宽, 高)` 缓存 `FrameRenderer` 与输出位图；`timelineToSource` 把成片时间映射到源时间，取最近帧（失败回退关键帧 / 上一帧）交给 `FrameRenderer`。
- `PreviewFrame`：以 72ms 间隔轮询最新的 `(project, t)`，有变化才在 `Dispatchers.Default` 上重新合成，避免播放时排队堆积。
- `EditorTimeline`（`ui/TimelineView.kt`）：剪映式时间线，播放头固定在正中，轨道以 `x = 中心 + (tt - t) × pps` 绘制。单指拖动 = 搓动播放头，双指捏合 = 调整 `pps`（14–280 dp/s）；轻点主轨选中片段并跳转，轻点字幕条选中字幕并打开字幕面板，轻点事件轨圆点跳到对应运镜；选中片段两端绘制白色手柄，`beginGestureEdit / gestureEdit / endGestureEdit` 连续修剪片头 / 片尾并合并成一步撤销。
- 胶片缩略图（`ui/Filmstrip.kt`）：`rememberFilmstrip` 按源时长均匀抽取 56 帧（`getScaledFrameAtTime` 优先，失败回退 `getFrameAtTime`），逐帧发布到 `SnapshotStateList`，时间线先出占位色块再逐步点亮；主轨按源时间桶裁剪绘制。`rememberVideoCover` 取首帧用于首页工程卡片。
- 底部工具面板（`ui/EditorTabs.kt`）：`EditSheetContent`（分割 / 删除 / 标记 / 聚焦点列表）、`MotionSheetContent`（自动运镜、风格、三档节奏、缓动、倍率、停留、手动聚焦、本片运镜）、`CaptionSheetContent`（字幕列表、对齐播放头、SRT、字幕样式）、`SceneSheetContent`（5 画幅、6 预设、6 背景 + 自定义渐变、布局滑杆、涟漪）。
- 全屏预览：`EditorScreen` 内全屏覆盖层，轻点切换播放、双击或按钮退出；「在预览上点选聚焦点」模式把点击坐标经 `visibleRect` 反算成源画面归一化坐标，调用 `addZoomPointAtPlayhead(x, y)`。
- 播放：`LaunchedEffect(playing)` 用 `withFrameNanos` 累加真实帧间隔推进 `t`，到末尾自动暂停。

## 编辑状态（`editor/EditorState.kt`）

- `project`（`mutableStateOf`）、`t`、`playing`、`selectedSegmentId`、`selectedCaptionId`、`saved`、`historyVersion`。
- `mutate {}`：入 undo 栈（上限 60）、清空 redo、暂停播放、写回 project、裁剪 `t`、标记未保存。
- 操作：`splitAtPlayhead`（两侧至少 0.12s）、`deleteSelectedSegment`（至少保留 1 段）、`trimSelected("left"|"right")`（至少 0.2s）、`addCaptionAtPlayhead`（默认 2.4s）、`updateCaption / deleteCaption / replaceCaptions`、`addMarker / deleteMarker`、`toggleClick / deleteClick`、`addZoomPointAtPlayhead(x, y)`（手动聚焦点）、`deleteZoomSession`（整次删除合并后的运镜）、`updateScene / applyPreset / updateZoom`、`rename`、`jumpTo / jumpToSource`。
- 拖动修剪用 `beginGestureEdit()` → `gestureEdit {}`（不压撤销栈的实时修改）→ `endGestureEdit()`（整段拖动只记一步撤销）；双指缩放或手势被打断时 `cancelGestureEdit()` 回滚。
- 自动保存：`LaunchedEffect(state.project)` 550ms 防抖，保存后若工程未再变则 `markSaved()`。

## 导出（`export/Exporter.kt`）

- **画幅**：`canvasSize(scene.ratio, options.height)`，宽高取偶数；H.264 编码器 `COLOR_FormatYUV420Flexible`，`BITRATE_MODE_VBR`，码率 `w×h×fps×0.16 × 画质系数`（CRF ≤16 → 2.2，≤18 → 1.7，≤20 → 1.35，≤23 → 1.0，否则 0.7），GOP = 1 秒。
- **逐帧循环**：对每个片段按成片帧序计算成片时间 → `timelineToSource` → `getFrameAtTime(OPTION_CLOSEST)`（失败回退 `OPTION_CLOSEST_SYNC` / 上一帧）→ `FrameRenderer.render` → `getPixels` → `fillYuv`（BT.601 limited，支持任意 `pixelStride` / 行填充）→ `queueInputBuffer(pts = frameIndex × 1e6 / fps)` → 排空编码器输出写入 `MediaMuxer`。
- **音轨**：视频完成后取消选择视频轨，保留音频轨：`MediaExtractor` 定位源文件，逐片段 `seekTo(PREVIOUS_SYNC)` 并重映射 PTS 写入 muxer，实现与剪辑片段一致的裁切拼接。源文件无音轨时自动跳过（无声成片）。
- **M4A**：直接复制裁剪后的音轨到 `.m4a`。
- **发布**：API 29+ 通过 `MediaStore` 写入 `Movies/StarVeil` 或 `Music/StarVeil`（`IS_PENDING` 占位，写完清除）；旧系统写入 `externalFilesDir`。
- **进度与取消**：`onProgress(percent, stage)` 回调（经主线程 `Handler` 更新 UI）；`isCancelled` 轮询时抛出 `ExportCancelled` 并清理临时文件。
- 命名：`<工程名>_<时间戳>.mp4 / .m4a`。

## 线程模型

| 线程 | 工作 |
| --- | --- |
| Main | Compose 重组、`withFrameNanos` 播放推进、MediaRecorder 控制、MediaProjection 回调 |
| `Dispatchers.Default` | 预览合成（`PreviewEngine.render`，内部 `@Synchronized`）、导出逐帧合成与编码（`Exporter.export`） |
| `Dispatchers.IO` | 工程读写、SAF 导入、SRT 文件读写、MediaStore 发布 |
| AccessibilityService 主线程 | `onMotionEvent` 仅写入内存列表（`@Volatile` 字段 + `synchronized`） |

## 已知边界

- 预览按需抽帧约 12–15 fps，与导出结果逐帧一致但实时播放不够丝滑（导出走完整逐帧合成）。
- 点击采集仅 Android 15+；其余版本 `clicks` 为空，界面会自动隐藏点击列表并给出说明。
- 导出过程依赖前台 Activity 存活（应用进程被杀会中断导出，临时文件残留在 `cacheDir`）。
- 横向 / 竖屏旋转：录制以开始录制时的显示尺寸为准；录制中旋转屏幕可能产生尺寸变化，建议锁定方向演示。