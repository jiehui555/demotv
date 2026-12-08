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
- 频道清单在运行时从设备上的 `channels.json` 读取，不打进 APK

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

## 配置频道

应用从设备上的应用外部私有目录读取频道清单：

```
/sdcard/Android/data/com.jiehui555.demotv/files/channels.json
```

该目录由应用首次启动时自动创建。文件为 JSON 数组，每项包含 `name` 和 `url`：

```json
[
  { "name": "频道名称", "url": "https://example.invalid/channel-1" },
  { "name": "另一个频道", "url": "https://example.invalid/channel-2" }
]
```

规则：

- 至少需要一个频道；任意一项不合法（名称为空、不是 https、地址含空白字符等），整份清单视为无效
- 无效或缺失时，应用提示「未找到有效的频道配置」，按遥控器确定键可重新读取
- 推送后无需重装，回到应用按确定键重试即可

<p align="center">
  <img src="docs/screenshots/config-missing.png" width="60%" alt="缺少频道配置提示">
</p>

推送示例（模拟器 / 可访问 `Android/data` 的设备）：

```bash
adb push channels.json /sdcard/Android/data/com.jiehui555.demotv/files/channels.json
```

部分 Android 11+ 电视盒子限制 adb 访问 `Android/data`，可改用文件管理器将文件拷入同一目录。

仓库自带 [channels.example.json](channels.example.json) 作为格式示例，其中的地址均为虚构占位（`example.invalid`）。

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
app/src/main/java/com/jiehui555/demotv/MainActivity.kt   # 播放、遮罩、抽屉、按键处理
app/src/main/res/layout/channel_drawer.xml               # 左侧频道抽屉
app/src/main/res/layout/channel_row.xml                  # 抽屉中的频道行
app/src/main/res/values/strings.xml                      # 界面文案
channels.example.json                                    # 频道清单示例（占位地址）
docs/screenshots/                                        # README 截图
```

## 隐私说明

- 本仓库的源码与示例配置不包含任何真实频道地址，示例使用虚构占位（`example.invalid`）
- 真实的 `channels.json` 已被 `.gitignore` 排除，仅保留在本地和设备上
- README 截图取自实际运行画面，可能包含电视台台标与水印
