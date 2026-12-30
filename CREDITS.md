# 致谢与灵感来源

## DogSC

星幕 StarVeil 的灵感来自 **DogSC** —— 一款面向 macOS 的开源录屏与自动运镜剪辑工具。

- 项目地址：<https://github.com/laogou717/dogsc>
- 作者：神烦老狗（laogou717）
- 许可证：MIT License，Copyright (c) 2026 神烦老狗

DogSC 用非常优雅的方式证明了「录屏之后，镜头应该跟着人走」这件事：把鼠标点击变成自动推近与回落，再配合场景化画布、字幕与时间线剪辑，让普通的屏幕录像变成有节奏的成片。StarVeil 学习了这套产品思路与功能特色（自动运镜、场景预设、双语字幕、时间线精剪等），但**不是** DogSC 的官方 Android 版本，也没有移植或包含 DogSC 的源代码、图标、截图或任何美术资源。

StarVeil Android 的界面、品牌（星幕 / StarVeil）、图标、Kotlin / Jetpack Compose 代码、录制服务、逐帧合成器与导出管线均为独立实现，采用 MIT No Attribution（MIT-0）发布。

## 开源依赖

- [Kotlin](https://kotlinlang.org/) · [Jetpack Compose](https://developer.android.com/jetpack/compose)（Material 3、Foundation、UI）
- [Kotlinx Serialization](https://github.com/Kotlin/kotlinx.serialization) — 工程文件 `project.json`
- [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines) — 异步导出与录制状态流
- [AndroidX Media3](https://github.com/androidx/media) — 规划用于视频预览播放器
- Android 平台能力：`MediaProjection`、`MediaRecorder`、`MediaCodec`、`MediaMuxer`、`MediaMetadataRetriever`、`AccessibilityService.onMotionEvent`

## 字体

- 品牌标题使用系统衬线字体（中文为思源宋体 / 系统宋体回退），界面文字使用系统无衬线字体，不额外打包字体文件。

## 姊妹项目

- [StarVeil · Windows](../starveil-desktop)（Tauri 2 + React + Rust）— 与本项目共享工程数据模型与合成几何规则。

## 特别感谢

谢谢 DogSC 作者把这样一个好点子开源，也同意大家在此基础上继续创作。
