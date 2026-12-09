# demotv

![Build APK](https://github.com/jiehui555/demotv/actions/workflows/build.yml/badge.svg)

一个用 GeckoView（Firefox 内核）包装网页直播的 Android TV 应用：打开即全屏播放，按遥控器上下键打开频道列表预选相邻频道，再按确定键切换。

<p align="center">
  <img src="docs/screenshots/playback.png" width="32%" alt="播放中">
  <img src="docs/screenshots/channel-drawer.png" width="32%" alt="频道抽屉">
  <img src="docs/screenshots/loading.png" width="32%" alt="加载中">
</p>

## 特性

- 启动即全屏播放，进入系统沉浸模式，加载期间显示黑色遮罩，避免先露出网页再切全屏的闪烁
- 使用桌面版 UA 加载直播页；内置的 WebExtension 把播放器铺满屏幕，隐藏页面其余内容，并自动开始播放
- 检测到真实首帧（视频已播放且铺满可视区域）后才移除遮罩
- 播放时按 ↑ / ↓ 打开左侧频道列表，并预选上一台 / 下一台（首尾循环）
- 列表打开时上下浏览只移动焦点，确定才切换，返回则继续看原台；正常播放时按确定键不做任何操作，也不会传到网页
- ← / → 调节系统媒体音量，并显示系统音量条
- 手机上同样可用：自动横屏；上下滑动屏幕调音量，从屏幕左缘向右滑打开频道列表，点按频道即可切换
- 加载失败或超过 30 秒显示重试按钮，按确定键重试；失败页停留期间按 5/15/30 秒自动重试最多 3 次，网络恢复时立即重试
- 频道列表直接写在代码里（内置 3 个频道），修改后重新构建安装即可

## 环境要求

- Android Studio（AGP 9.5.0，Kotlin 2.2.10）
- 四种 APK 最低都支持 Android 7.0（minSdk 24），targetSdk 37
- TV 模拟器或电视盒子（应用声明了 `LEANBACK_LAUNCHER`，同时保留普通桌面入口）
- 四种架构都使用 GeckoView 144，不依赖系统 WebView；x86 使用 Mozilla 的 x86 专用构件，其余三种从官方 omni 构件中只打包对应架构的原生库

## 选择 APK

按**电视系统支持的架构**选包，不按 Android 版本选。即使电视芯片是 64 位，装的也可能是 32 位系统。连接设备后运行 `adb shell getprop ro.product.cpu.abilist`，按输出中第一个能在下表找到的架构选择：

| 系统架构（ABI） | 常见设备 | Actions 下载项 | Android Studio 构建变体 |
| --- | --- | --- | --- |
| `armeabi-v7a` | 32 位 ARM 电视 / 盒子 | `demotv-armeabi-v7a-debug` | `armv7Debug` |
| `arm64-v8a` | 64 位 ARM 电视 / 盒子 | `demotv-arm64-v8a-debug` | `arm64Debug` |
| `x86` | 32 位 Intel 设备 / 模拟器 | `demotv-x86-debug` | `x86Debug` |
| `x86_64` | 64 位 Intel / AMD 设备或模拟器 | `demotv-x86_64-debug` | `x86_64Debug` |

## 自动构建

每次推送到 GitHub，或在 Actions 手动运行 [Build APK](.github/workflows/build.yml)，都会构建四个 Debug APK。在对应运行记录的 **Artifacts** 中只下载上表匹配的一项，解压后即可安装其中的 APK。

## 本地构建与安装

```bash
./gradlew :app:assembleDebug
```

四个 APK 分别位于 `app/build/outputs/apk/<flavor>/debug/`。例如只构建并安装 32 位 ARM 电视版：

```bash
./gradlew :app:assembleArmv7Debug
adb install -r app/build/outputs/apk/armv7/debug/app-armv7-debug.apk
```

在 Android Studio 中运行时，先在 **Build → Select Build Variant** 选择上表对应的构建变体。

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
| ↑ / ↓ | 打开频道列表，预选上一台 / 下一台 | 循环移动焦点，不换台 | 打开频道列表，预选上一台 / 下一台 |
| ← / → | 调节系统音量 | 调节系统音量 | 调节系统音量 |
| 确定 / OK | 无操作，按键不传给网页 | 播放选中频道；选当前频道只关列表 | 失败时重试；加载中无操作 |
| 返回 | 退出应用 | 关闭抽屉，直播继续 | 退出应用 |

音量调节针对系统媒体音量（`STREAM_MUSIC`），与网页内播放器的音量无关。

触屏设备（手机/平板）自动横屏，手势如下：上下滑动画面 = 调音量，从屏幕左缘向右滑 = 打开频道列表，点按频道 = 换台，返回手势 = 关闭列表。触摸事件由应用接管，不会传给网页播放器，避免误触暂停。

## 实现说明

核心逻辑在 [MainActivity.kt](app/src/main/java/com/jiehui555/demotv/MainActivity.kt)，网页内的辅助逻辑在内置扩展 [player.js](app/src/main/assets/extensions/demotv/player.js)：

- 授予网页自动播放权限，让直播页直接开始播放
- 内置 WebExtension 在页面加载时注入：把播放器容器固定为可视区域大小、隐藏页面其余内容，检测到视频正在播放且已铺满后，通过原生消息通知应用移除遮罩
- 页面有缩放时以 `visualViewport` 的实际尺寸修正播放器大小，避免底部露出页面背景
- 主文档加载错误或超过 30 秒未就绪，显示重试按钮
- 监听网络状态：失败页显示期间按 5/15/30 秒自动重试最多 3 次，网络恢复时立即重试；手动重试会重置计数
- 每次加载递增 `loadId`，旧页面的回调不会覆盖新状态
- 切台或离开应用时把页面置为 `about:blank`，回到前台重新加载，避免后台继续占用资源
- 根布局接管上下键和播放时的确定键，避免网页滚动或暂停；播放中确定键不触发任何操作，列表选台和失败重试的确定键由对应的原生控件处理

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
