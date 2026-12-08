# demotv

![Build APK](https://github.com/jiehui555/demotv/actions/workflows/build.yml/badge.svg)

一个用 GeckoView（Firefox 内核）包装网页直播的 Android TV 应用：打开即全屏播放直播，遥控器上下键弹出左侧频道抽屉，确认后才切换频道。

<p align="center">
  <img src="docs/screenshots/playback.png" width="32%" alt="播放中">
  <img src="docs/screenshots/channel-drawer.png" width="32%" alt="频道抽屉">
  <img src="docs/screenshots/loading.png" width="32%" alt="加载中">
</p>

## 特性

- 启动即全屏播放，进入系统沉浸模式，加载期间显示黑色遮罩，避免先露出网页再切全屏的闪烁
- 使用桌面版 UA 加载直播页；内置的 WebExtension 把播放器铺满屏幕，隐藏页面其余内容，并自动开始播放
- 检测到真实首帧（视频已播放且铺满可视区域）后才移除遮罩
- 遥控器 ↑ / ↓ 在画面左侧弹出频道抽屉，循环浏览；确定键换台；返回键关闭抽屉，直播不中断
- 播放画面中按确定键不做任何操作，避免误触网页播放器暂停
- ← / → 调节系统媒体音量，并显示系统音量条
- 加载失败或超过 30 秒显示重试按钮，按确定键重试
- 频道列表直接写在代码里（内置 3 个频道），修改后重新构建安装即可

## 环境要求

- Android Studio（AGP 9.5.0，Kotlin 2.2.10）
- minSdk 24，targetSdk 37
- TV 模拟器或电视盒子（应用声明了 `LEANBACK_LAUNCHER`，同时保留普通桌面入口）
- 浏览器内核使用 GeckoView 144（Mozilla 官方 maven 仓库），不依赖系统 WebView，因此 Android 7 等老系统上也能正常解码 H.264
- 官方 omni 构件只含 armv7 / arm64 / x86_64，x86 由另一个构件单独打包，两者不能混用，所以按 flavor 分别出包

## 构建与安装

```bash
./gradlew :app:assembleDebug
```

会生成两个 APK，按设备 CPU 架构选择：

| 设备 | APK | 体积 |
| --- | --- | --- |
| arm64 / armv7 电视盒子，x86_64 设备 | `app/build/outputs/apk/omni/debug/app-omni-debug.apk` | 约 510MB |
| x86 模拟器 / x86 设备 | `app/build/outputs/apk/x86/debug/app-x86-debug.apk` | 约 227MB |

```bash
adb install -r app/build/outputs/apk/x86/debug/app-x86-debug.apk
```

分成两个包是因为官方 omni 构件只含 armv7 / arm64 / x86_64 的原生库，x86 要换成单独构件；把 x86 原生库混进 omni 包会在启动时崩溃，所以两者各自出包。

也可以直接在 Android Studio 中选择模拟器或设备运行 `app`。注意先在 **Build → Select Build Variant** 里选对 flavor：x86 模拟器选 `x86Debug`，真机（arm 盒子）选 `omniDebug`，否则会提示 APK 与设备架构不匹配。

## 自动构建

推送到 GitHub 后，GitHub Actions 会自动构建 Debug APK（工作流见 [.github/workflows/build.yml](.github/workflows/build.yml)）。进入仓库的 Actions 页面，打开对应的运行记录，在 Artifacts 中下载 `demotv-debug-apk`，里面有上面两个 APK。也可以在 Actions 页面手动触发一次构建。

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

核心逻辑在 [MainActivity.kt](app/src/main/java/com/jiehui555/demotv/MainActivity.kt)，网页内的辅助逻辑在内置扩展 [player.js](app/src/main/assets/extensions/demotv/player.js)：

- 授予网页自动播放权限，让直播页直接开始播放
- 内置 WebExtension 在页面加载时注入：把播放器容器固定为可视区域大小、隐藏页面其余内容，检测到视频正在播放且已铺满后，通过原生消息通知应用移除遮罩
- 页面有缩放时以 `visualViewport` 的实际尺寸修正播放器大小，避免底部露出页面背景
- 主文档加载错误或超过 30 秒未就绪，显示重试按钮
- 每次加载递增 `loadId`，旧页面的回调不会覆盖新状态
- 切台或离开应用时把页面置为 `about:blank`，回到前台重新加载，避免后台继续占用资源
- 遥控器按键在 Activity 根布局上统一处理；未处理的上键（↑ / ↓）不再交给系统默认焦点逻辑，避免穿透到网页

## 项目结构

```
app/src/main/java/com/jiehui555/demotv/MainActivity.kt   # 播放、遮罩、抽屉、频道列表、按键处理
app/src/main/assets/extensions/demotv/                   # 内置 WebExtension（全屏样式、自动播放、就绪通知）
app/src/main/res/layout/channel_drawer.xml               # 左侧频道抽屉
app/src/main/res/layout/channel_row.xml                  # 抽屉中的频道行
app/src/main/res/values/strings.xml                      # 界面文案
docs/screenshots/                                        # README 截图
```

## 说明

- 这是一个个人使用的小项目，频道地址直接写在源码中，随源码和 APK 一起公开
- README 截图取自实际运行画面，可能包含电视台台标与水印
