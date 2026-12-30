# 星幕 StarVeil · Android

![StarVeil Android](docs/banner.png)

**把屏幕，录成一块星幕。**

星幕 StarVeil 是 **Windows 端 StarVeil** 的 Android 姊妹篇：用系统录屏 + 麦克风讲解录下操作，录制时默默记下每一次点按；回到剪辑台，点按会变成推近、平移与回落的自动运镜，再配上星夜蓝的场景画布与双语字幕，手机录屏也能有发布级的节奏。

> 灵感来自开源项目 [DogSC](https://github.com/laogou717/dogsc)（MIT，© 2026 神烦老狗）。StarVeil 是独立的 Android 实现，不是官方移植，也不包含 DogSC 的代码或美术资源。详见 [CREDITS.md](CREDITS.md)。

[![License: MIT](https://img.shields.io/badge/license-MIT-2e6bff.svg)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B%20%28API%2026%29-6f8cff)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7f52ff)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202024.12-3ddc84)

---

## 界面一览

![首页与剪辑台 · 界面设计示意](docs/screenshots/design-preview.png)

> 上图为按 Compose 代码（配色 token、间距、文案与布局）还原的**界面设计示意**，用于预览视觉风格；真机截图将在完成真机回归后补充到 `docs/screenshots/`。

---

## 它能做什么

### 录制（屏幕 + 讲解 + 点击）

- **整屏录制**：`MediaProjection` + `MediaRecorder` 直录 H.264/AAC，30 / 60 fps 可选，前台服务常驻通知栏，可切到任意 App 演示，点通知即可返回结束。
- **麦克风讲解**：与画面同步写入视频；也可以关闭，只录画面。
- **暂停 / 继续**：暂停期间 `MediaRecorder` 停止写入，计时同步停住，不会在成片里留下空档。
- **打标记**：录制中一键打点，稍后在时间线上显示为琥珀小旗。
- **点击自动运镜**：基于 Android 15（API 35）新增的无障碍「触控观察」（`onMotionEvent`）记录每次点按的位置与时刻，归一化后写入工程。**不读取屏幕内容、不拦截触摸、数据只存本机**；低版本系统自动降级为仅录屏，剪辑与导出不受影响。
- **自动建工程**：结束录制后自动生成 `project.json` 并跳进剪辑台；放弃录制会清理半成品。

### 剪辑（无损、可撤销）

- **合成预览**：预览与导出共用同一套 `FrameRenderer`（背景渐变 + 双光晕、软阴影、圆角裁剪、玻璃描边、点击涟漪三层星环、双语字幕），预览按需抽帧约 12–15 fps。
- **时间线**：拖动定位、点按跳转；显示片段、字幕条、点击星点、标记与播放头；播放头会随真实时间推进自动播放。
- **精剪**：在播放头分割、删除选中片段、把片段左 / 右边缘修剪到播放头；全部非破坏性，最多 60 步撤销 / 重做。
- **自动运镜**：两种风格（经典推近 / 流动跟随）、三档缓动（丝滑 / 迅捷 / 柔和）、放大倍率 1.2–3.0×、停留时长 0.6–5.0 秒；每个点击可单独开关或删除。运镜公式与 Windows 端逐项一致（`core/Geometry.kt` ↔ `src/lib/zoom.ts`）。
- **场景画布**：4 种画幅（16:9 / 9:16 / 1:1 / 4:3）、6 套主题预设（星幕默认 · 星夜蓝、极夜影院、月白卡片、竖屏星语、方寸星河、素净教程），可细调留白、圆角、阴影、背景角度，以及字幕字号 / 底距 / 底框浓度 / 颜色。
- **双语字幕**：主行 + 副行，起止点可对齐播放头；支持导入 / 导出 SRT。
- **自动保存**：任何修改 0.55 秒后写回本机 `project.json`。

### 导出（全本机）

- **MP4（H.264）**：720P / 1080P / 2160P，30 / 60 fps，四档画质（原画 / 精致 / 标准 / 轻量）。`MediaCodec` 硬编 H.264，`MediaMuxer` 封装画面与音轨；画面由 `FrameRenderer` 逐帧合成，音轨按片段裁剪拼接。
- **M4A 纯音频**：只导出原声与讲解，按剪辑片段裁切。
- **保存与分享**：Android 10+ 写入相册 `Movies/StarVeil`（音频为 `Music/StarVeil`），支持进度显示、取消与系统分享。
- **不联网**：没有网络权限申请，画面与声音全部在本机处理。

---

## 当前版本（v0.2.0）

| 项目 | 状态 |
| --- | --- |
| 本地 `./gradlew assembleDebug` 编译 | ✅ 通过 |
| GitHub Actions 构建 APK | ✅ 已通过（Actions 产物 `starveil-android-debug`，见 `.github/workflows/build.yml`） |
| 真机录制 / 导出回归 | ⏳ 待真机验证（开发机无 Android 设备与模拟器，仅做编译验证） |

> 录制（MediaProjection / MediaRecorder）、无障碍触控观察、MediaCodec 导出等系统级能力只能在真机上完整验证。v0.2.0 的代码已按官方 API 写好并通过编译，首次真机使用若遇到问题欢迎提 Issue 一起完善。

---

## 安装

1. 从 GitHub Releases 下载最新 APK，或在 Actions 的构建产物（Artifacts）里下载 `starveil-android-debug`。
2. 安装时允许「安装未知来源应用」。
3. 首次打开无需注册、无需联网。

### 权限说明

| 权限 | 用途 |
| --- | --- |
| 屏幕录制（系统弹窗授权） | 录屏，每次开始录制时询问 |
| `RECORD_AUDIO` | 麦克风讲解（可关闭） |
| `POST_NOTIFICATIONS`（Android 13+） | 录制前台服务常驻通知 |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | 后台持续录屏 |
| 无障碍服务（可选，Android 15+） | 仅记录点按位置用于自动运镜 |

---

## 从源码构建

环境：JDK 17、Android SDK（Platform 35、Build-Tools 35.0.0），Gradle 8.9（仓库自带 wrapper）。

```bash
# 首次可执行：生成 wrapper（仓库已包含 gradlew）
gradle wrapper --gradle-version 8.9

./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 安装到已连接设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

如果 SDK 不在默认位置，可设置 `ANDROID_HOME` 或在项目根目录创建 `local.properties`：

```properties
sdk.dir=/path/to/android-sdk
```

---

## 三分钟上手

1. **开始录制**：首页点「开始录制」→ 选帧率、麦克风与点击自动运镜（可选开无障碍「触控观察」）→ 点「开始录制」→ 在系统弹窗选择「立即开始」。
2. **演示操作**：切到任意 App 演示，点按会被记录；可暂停、打标记；结束后点通知或返回星幕点「结束录制」。
3. **剪辑**：在剪辑台拖动时间线或点播放键预览；下方「剪辑 / 字幕 / 画布 / 运镜」四页分别处理片段、字幕、场景与镜头参数。
4. **导出**：右上角「导出」→ 选格式与画质 → 开始导出，完成后可分享或到相册查看。

---

## 与 DogSC 的功能对照

| 能力 | DogSC（macOS） | StarVeil Windows | StarVeil Android |
| --- | --- | --- | --- |
| 自动运镜（点击 → 推近 / 平移 / 回落） | ✅ | ✅ | ✅（Android 15+ 采集点击） |
| 场景画布与主题预设 | ✅ | ✅（5 画幅 · 6 预设） | ✅（4 画幅 · 6 预设） |
| 双语字幕 + SRT | ✅ | ✅ | ✅ |
| 时间线精剪（分割 / 删除 / 修剪 / 撤销） | ✅ | ✅ | ✅（轻量版：无缩略图与拖拽裁剪手柄） |
| 屏幕 / 窗口录制 | 显示器 / 窗口 | 显示器 / 窗口 | 整屏录制（系统限制） |
| 麦克风 + 系统声音 | ✅ | ✅ | 麦克风（系统内录需应用自行允许） |
| MP4 / M4A 导出 | ✅ | ✅（FFmpeg） | ✅（MediaCodec 硬件编码） |
| 手动添加缩放点 | ✅ | ✅ | ⏳ 规划中 |
| 键盘提示 / 打字声 | ✅ | ⏳ 规划中 | — |
| 提词器 | ✅ | ⏳ 规划中 | ⏳ 规划中 |
| AI 语音识别字幕 | ✅ | ⏳ 规划中 | ⏳ 规划中 |
| 摄像头画中画 / 设备录制 | ✅ | ⏳ 规划中 | ⏳ 规划中 |
| AI CLI / MCP 剪辑 | ✅ | ⏳ 规划中 | — |
| 质感滤镜 | ✅ | ⏳ 规划中 | ⏳ 规划中 |

> Windows 端仓库：`starveil-desktop`。两端共享同一份工程数据模型（`project.json`，camelCase）与同一套合成几何规则。

---

## 项目结构

```
starveil-android/
├── app/src/main/java/cn/wangstares/starveil/
│   ├── MainActivity.kt            # 入口、页面路由（Home / RecordSetup / Recording / Editor）
│   ├── StarVeilApplication.kt     # 全局 ProjectStore
│   ├── model/Models.kt            # project.json 数据模型、6 套场景预设
│   ├── core/
│   │   ├── Geometry.kt            # 运镜 / 画布 / 时间线换算（与桌面端逐项对齐）
│   │   ├── Srt.kt                 # SRT 解析与生成
│   │   └── ProjectStore.kt        # 本机工程文件夹、SAF 导入、素材探测
│   ├── render/FrameRenderer.kt    # 离线合成器：背景 / 阴影 / 裁剪 / 涟漪 / 字幕
│   ├── export/Exporter.kt         # MediaCodec + MediaMuxer 导出 MP4 / M4A
│   ├── record/
│   │   ├── ScreenRecordService.kt # 前台录屏服务
│   │   ├── RecorderController.kt  # 录制态（计时 / 点击 / 标记）
│   │   └── TouchAccessibilityService.kt  # 触控观察（Android 15+）
│   ├── editor/EditorState.kt      # 剪辑状态、撤销重做、全部编辑操作
│   └── ui/                        # 首页 / 录制 / 剪辑台 / 预览 / 时间线 / 导出 / 组件
├── docs/                          # banner、图标、架构说明
└── .github/workflows/build.yml    # CI：assembleDebug + 上传 APK
```

详细管线见 [docs/architecture.md](docs/architecture.md)；设计系统与 Windows 端共用 [starveil-desktop/docs/design-system.md](../starveil-desktop/docs/design-system.md)（Miuix 浅色 · 星幕蓝、四芒星轨道图标）。

---

## 已知限制

- **点击采集需要 Android 15+**：依赖 `AccessibilityService.onMotionEvent`。低版本仍可录屏、剪辑、加字幕与导出，只是没有自动运镜的点击数据。
- **导出是软件合成**：画面由 Java/Kotlin Canvas 逐帧合成再交给 `MediaCodec` 硬编，4K 或长视频耗时较长，导出时请保持星幕在前台；不支持锁屏后台导出。
- **仅整屏录制**：Android 系统不允许应用直接录制单个窗口（除非应用自身支持），所以录屏会包含状态栏与通知，开始前建议开勿扰。
- **没有系统内录**：只录麦克风；录制其他应用的声音受限于系统与目标应用的允许策略。
- **字幕不支持拖拽改时长**：选中后用「起点 / 终点 = 播放头」对齐。

### 真机回归清单（v0.2.x 目标）

- [ ] 首次录屏授权 → 前台服务通知 → 结束生成工程
- [ ] 暂停 / 继续后成片无空档、计时一致
- [ ] Android 15 设备开启触控观察后点击记录是否准确（横竖屏、系统栏区域）
- [ ] 1080P 30fps 导出 1 分钟视频的耗时与音画同步
- [ ] 相册写入（Android 10+）与旧系统目录回退
- [ ] SRT 导入 / 导出
- [ ] 9:16 竖屏画幅下的预览与导出布局

---

## Roadmap

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| v0.1 | 录制 → 自动运镜 → 剪辑 → 导出全链路；双语字幕与 SRT；6 套场景预设 | ✅ |
| v0.2 | 界面重设计：Miuix 浅色 · 星幕蓝，重绘图标、横幅与场景预设，导出光晕与涟漪改为蓝色 | ✅ |
| v0.3 | 手动添加缩放点；片段缩略图；字幕拖拽；导出后台保活 | 规划中 |
| v0.4 | 提词器；摄像头画中画（录讲解）；录音单独导出 | 规划中 |
| v0.5 | 本地语音识别自动字幕；质感滤镜 | 规划中 |

---

## 贡献

欢迎提 Issue 与 PR。提交前请先跑一次 `./gradlew assembleDebug`，保持代码风格与现有模块划分一致；涉及品牌与文案时请沿用 Miuix 浅色 · 星幕蓝与星幕语气。

## 更新记录

- **v0.2.0 · 星幕蓝界面重设计**：整体换成 Miuix 浅色语言——暖白画布 `#F3F4F6`、白色大圆角卡片、细描边、黑体粗标题与星幕蓝 `#2E6BFF`；重绘品牌图标、自适应启动图标与横幅；场景预设换成「星夜蓝 / 极光青 / 月白 / 靛紫雾」蓝色家族，导出画面的光晕与点击涟漪同步改为蓝色；状态栏 / 导航栏切换为浅色模式。功能与工程数据格式不变。
- **v0.1.0**：首个可用版本——Android 录屏 + 麦克风、点击自动运镜、场景画布、双语字幕、时间线精剪与 MP4 / M4A 导出。

---

## 致谢

感谢 [DogSC](https://github.com/laogou717/dogsc) 作者神烦老狗把这样好的产品思路开源，也同意大家在此基础上继续创作。详见 [CREDITS.md](CREDITS.md)。

## License

[MIT](LICENSE) © 2026 wang-stares