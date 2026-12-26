# Ayato Notes

Ayato Notes 是一款离线优先的原生 Android 纯文本笔记应用，使用 Kotlin、Jetpack Compose Material 3 Expressive 与 Room。

[下载最新 Debug APK](https://github.com/boxuanyang6-ux/ayato-notes/releases/download/v0.1.0/ayato-notes-debug.apk)

## 功能

- 按最近修改时间排序的笔记列表，支持创建、编辑与标题/正文搜索。
- 使用 Room 在设备本地保存笔记；编辑内容自动保存，并在离开页面时立即写入。
- 新建笔记首次输入时创建；未修改的空白草稿不会保存。
- 支持保存状态提示、失败重试、删除撤销，以及搜索结果与编辑页面间的返回状态保留。
- 列表滚动时 FAB 会收窄/展开；支持 Android 动态色、浅色/深色主题、TalkBack 标签、系统字体缩放和减少动画设置。

## 构建

需要 JDK 17 和 Android SDK Platform 37.1。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 指向已安装的 Android SDK，然后在项目根目录运行：

```bash
./gradlew clean assembleDebug testDebugUnitTest
```

Windows 可运行 `gradlew.bat clean assembleDebug testDebugUnitTest`。Debug APK 生成于 `app/build/outputs/apk/debug/app-debug.apk`。

## 测试与发布说明

当前版本的构建记录显示 clean build 成功，20 项 JVM 单元测试全部通过。测试覆盖 SQL 字面搜索、编辑器保存与恢复、返回来源状态、删除撤销和列表行为。

本 APK 是 Debug 构建，不是面向生产分发的签名版本。当前尚未完成真机或模拟器安装及设备级交互、无障碍和系统栏行为验证。

APK SHA-256：

```text
fa6d397c039d19da282db7839d8887b2d8c5f4f215ab17dcd876e3784a4616ee
```

## 技术栈

- Kotlin 2.4.21、Android Gradle Plugin 9.3.1、Gradle 9.5.0
- Jetpack Compose、Material 3、Room 3.0.3、KSP
- minSdk 26、targetSdk 36、compileSdk API 37 minor API 1

数据流为 Room DAO → Repository → ViewModel / StateFlow → Compose。应用目前不包含账号、网络服务或云同步。
