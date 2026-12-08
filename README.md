# demotv

![Build APK](https://github.com/jiehui555/demotv/actions/workflows/build.yml/badge.svg)

一个用 WebView 包装网页直播的 Android TV 应用：打开即全屏播放直播，遥控器上下键弹出左侧频道抽屉，确认后才切换频道。

<p align="center">
  <img src="docs/screenshots/playback.png" width="32%" alt="播放中">
  <img src="docs/screenshots/channel-drawer.png" width="32%" alt="频道抽屉">
  <img src="docs/screenshots/loading.png" width="32%" alt="加载中">
</p>

## 特性

- 启动即全屏播放，进入系统沉浸模式，加载期间显示黑色遮罩，避免先露出网页再切全屏的闪烁
- 使用桌面版 UA 加载直播页，并注入样式让播放器铺满整个屏幕
- 检测到真实首帧（视频已播放且铺满视口）后才移除遮罩
- 遥控器 ↑ / ↓ 在画面左侧弹出频道抽屉，循环浏览；确定键换台；返回键关闭抽屉，直播不中断
- 播放画面中按确定键不做任何操作，避免误触网页播放器暂停
- ← / → 调节系统媒体音量，并显示系统音量条
- 加载失败或超过 30 秒显示重试按钮，按确定键重试
- 频道列表直接写在代码里（内置 3 个频道），修改后重新构建安装即可

## 环境要求

- Android Studio（AGP 9.5.0，Kotlin 2.2.10）
- minSdk 24，targetSdk 37
- TV 模拟器或电视盒子（应用声明了 `LEANBACK_LAUNCHER`，同时保留普通桌面入口）

## 构建与安装

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

也可以直接在 Android Studio 中选择模拟器或设备运行 `app`。

## 自动构建

推送到 GitHub 后，GitHub Actions 会自动构建 Debug APK（工作流见 [.github/workflows/build.yml](.github/workflows/build.yml)）。进入仓库的 Actions 页面，打开对应的运行记录，在 Artifacts 中下载 `demotv-debug-apk`。也可以在 Actions 页面手动触发一次构建。

## 修改频道

频道列表直接写在 [MainActivity.kt](app/src/main/java/com/jiehui555/demotv/MainActivity.kt) 的 `channels` 中：

```kotlin
private val channels = listOf(
    Channel("广东卫视", "https://www.gdtv.cn/tvChannelDetail/43".toUri()),
    Channel("广东珠江", "https://www.gdtv.cn/tvChannelDetail/44".toUri()),
    Channel("大湾区卫视", "https://www.gdtv.cn/tvChannelDetail/51".toUri()),
)
```

- 地址需要是 https 的直播页面
- 修改后重新构建安装即可，设备上不需要放任何配置文件

## 遥控器按键

| 按键 | 播放中 | 频道抽屉打开时 | 加载中 / 出错时 |
| --- | --- | --- | --- |
| ↑ / ↓ | 打开频道抽屉 | 循环移动选择 | 打开频道抽屉 |
| ← / → | 调节系统音量 | 调节系统音量 | 调节系统音量 |
| 确定 / OK | 无操作 | 切换到选中频道 | 重试加载 |
| 返回 | 退出应用 | 关闭抽屉，直播继续 | 退出应用 |

音量调节针对系统媒体音量（`STREAM_MUSIC`），与网页内播放器的音量无关。

## 实现说明

核心逻辑在 [MainActivity.kt](app/src/main/java/com/jiehui555/demotv/MainActivity.kt)：

- 遮罩保持到首帧就绪：每 150ms 轮询页面，确认目标视频存在、正在播放、尺寸铺满视口，且 `requestVideoFrameCallback` 已回调一次，再配合 `WebView.postVisualStateCallback` 移除遮罩
- 主文档加载错误或超过 30 秒未就绪，显示重试按钮
- 每次加载递增 `loadId`，旧页面的回调不会覆盖新状态
- 切台或离开应用时把 WebView 置空并暂停，回到前台重新加载，避免后台继续占用资源
- 遥控器按键在 Activity 根布局上统一处理；未处理的上键（↑ / ↓）不再交给系统默认焦点逻辑，避免穿透到网页

## 项目结构

```
app/src/main/java/com/jiehui555/demotv/MainActivity.kt   # 播放、遮罩、抽屉、频道列表、按键处理
app/src/main/res/layout/channel_drawer.xml               # 左侧频道抽屉
app/src/main/res/layout/channel_row.xml                  # 抽屉中的频道行
app/src/main/res/values/strings.xml                      # 界面文案
docs/screenshots/                                        # README 截图
```

## 说明

- 这是一个个人使用的小项目，频道地址直接写在源码中，随源码和 APK 一起公开
- README 截图取自实际运行画面，可能包含电视台台标与水印
