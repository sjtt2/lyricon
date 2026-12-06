<!--suppress ALL -->

<p align="center">
  <img src="resources/logo.svg" width="100" alt="词幕 Logo"/>
</p>

<h1 align="center">词幕•sjtt2 Fork</h1>

<p align="center">
  <b>基于 Xposed 框架的 Android 状态栏歌词增强工具</b>
</p>

<p align="center">
  <a href="https://github.com/sjtt2/lyricon/releases">本 Fork 发布页</a> ·
  <a href="https://github.com/sjtt2/lyricon/actions/workflows/android.yml">构建产物</a> ·
  <a href="https://github.com/Kifranei/lyricon">直接上游</a> ·
  <a href="README-EN.md">English</a>
</p>

<p align="center">
  <img src="resources/z.gif" alt="词幕状态栏歌词演示" width="539"/>
</p>

---

## ℹ️ 关于本 Fork

本仓库是 [Kifranei/lyricon](https://github.com/Kifranei/lyricon) 的个人分支，原始项目为 [Lyricon（词幕）](https://github.com/tomakino/Lyricon)。这个分支保留了上游功能，也加了一些我日常想用的功能。开发上主要专注于 **ColorOS 上的状态栏歌词体验**，包括适配 [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers)、联动流体云，以及改进状态栏手势。

- 本 Fork 使用独立包名 `io.github.sjtt2.lyricon.fork`，不会覆盖词幕原版或 Kifranei 版。更换包名后不会自动迁移配置；切换前可先[备份配置](docs/zh-cn/app/backup-restore.md)，安装后在 LSPosed 里启用新模块并重新配置作用域，避免同时启用两版。

---

## ✨ 功能特性

### 本 Fork 增强（sjtt2/lyricon）

- **适配 ColorOS Live Lyrics Providers** — 直接读取播放器媒体会话里由 [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) 插件发布的歌词，无需为同一个播放器再装一套歌词插件，也不依赖 Bridge 主体转发或通知使用权。在「提供者」页可查看歌词源的使用状态及本机已安装的可识别 provider。
- **歌词与时钟切换** — 将歌词单击设为「切换歌词与时钟」。点歌词显示时钟，再点时钟恢复歌词；默认手动恢复，也可设为 2 秒、5 秒或自定义 1–60 秒后自动恢复。单击反馈遵循震动开关。
- **歌词手势展开 ColorOS 流体云** — 将手势设为「展开流体云」，即可打开当前可见的流体云胶囊。仅适用于兼容的 ROM。
- **修复：开启「根窗口触摸拦截」后无法从歌词区域下拉通知中心** — 修复后可从歌词区域下拉展开通知中心，横滑切歌和长按仍按设置生效。
- **改进「重启系统界面」按钮** — Android 14 及以上优先通过已加载的词幕模块重启 SystemUI，无需单独给词幕 App 授予 Root 权限；确认新进程已启动后才清除「待重启」提示，不会重启整台设备。

### 上游增强（Kifranei/lyricon）

- **提供者独立歌词控制** — 各插件可分别禁用全部、主行或副行歌词，并单独调整毫秒级同步偏移。详见[提供者设置](docs/zh-cn/app/providers.md)。
- **听歌历史与海报墙** — 默认关闭；开启后在本机记录收听历史，按实际收听时长统计歌曲、歌手和专辑，支持筛选及导出 PNG 海报。详见[听歌历史说明](docs/zh-cn/app/listening-history.md)。
- **小米 HyperOS 超级岛联动** — 歌词显示时可暂时隐藏超级岛，或在岛出现时自动缩短歌词宽度。
- **彩虹歌词、拉长音发光与 HDR 高亮** — 内置亮、暗两套彩虹渐变；长音节可呼吸发光，支持 HDR 的设备可选用 HDR 高亮。
- **液态玻璃底栏与新版关于页** — 支持停靠或悬浮底栏，关于页采用着色器动态背景和磨砂玻璃卡片。
- **libxposed API 101 / 102** — 支持以这两个 API 版本为基础的兼容框架。

### 词幕原本功能

- **状态栏歌词** — 支持逐字歌词、翻译显示和对唱模式，实际效果取决于歌词源提供的数据。
- **模块化歌词源** — 通过原生接入或独立歌词插件支持不同播放器。
- **视觉自定义** — 可调整字体、歌词图标、位置、边距及动画。

---

## 🚀 快速上手

### 环境要求

- **系统和架构**：Android 10（API 29）及以上，本仓库当前构建 `arm64-v8a` APK。
- **模块框架**：设备已 Root，并安装支持 **libxposed API 101 / 102** 的 LSPosed 或兼容 Xposed 框架。厂商胶囊联动的兼容性随 ROM 和系统版本而异。

### 安装与配置

1. **下载主体应用**：查看[本 Fork 的 Releases](https://github.com/sjtt2/lyricon/releases)。若没有可用 APK，可查看 [Android CI 构建产物](https://github.com/sjtt2/lyricon/actions/workflows/android.yml)或从源码构建。上游 APK 不包含「本 Fork 增强」一节的改动。
2. **激活模块**：在 LSPosed 中启用词幕模块，勾选**系统界面（`com.android.systemui`）**。小米设备若要使用超级岛联动，再勾选 **`miui.systemui.plugin`**。
3. **重启生效**：重启系统界面后，打开词幕确认首页显示「已激活」。首次安装或从旧版升级时，如果词幕内的重启按钮不可用，请先手动重启系统界面或重启手机。
4. **选择歌词源**：使用播放器的原生接入、安装对应的 [LyricProvider 插件](https://github.com/tomakino/LyricProvider)，或按下文适配 ColorOS Live Lyrics Providers。对同一个播放器通常只需一套歌词源。
5. **播放并调整样式**：先播放一首有歌词的歌曲验证显示，再按需要调整锚点、宽度和样式。遇到问题可查看 [ROM 适配说明](docs/zh-cn/app/rom-notes.md)和[故障排查](docs/zh-cn/app/troubleshooting.md)。

### 适配 ColorOS Live Lyrics Providers

1. 安装或保留适配当前播放器的 [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) 插件，按插件说明设置作用域。如果同一播放器也启用了旧词幕插件，取消旧插件对该播放器的作用域，再重启播放器。
2. 在 **词幕 → 设置** 打开「兼容 ColorOS Bridge 歌词源」（默认关闭），保持内置核心服务启用，然后重启系统界面。
3. 播放一首有歌词的歌曲，在 **提供者 → 内置歌词源 → ColorOS Bridge 歌词源** 查看状态。显示「使用中」表示词幕已选中该歌词源；点卡片可查看已安装的可识别 provider 插件。

> 应用内的开关和卡片名称仍是「ColorOS Bridge 歌词源」，指的是这里说的 ColorOS Live Lyrics Bridge 歌词源。
> 仅安装 ColorOS Live Lyrics Bridge 主体不等于有歌词。播放器必须实际发布兼容的媒体会话歌词；逐行、逐字和翻译以 provider 提供的数据为准。详见[歌词提供服务](docs/zh-cn/app/providers.md#复用-coloros-bridge-歌词源)。

---

## 🧩 生态与支持

| 类别 | 资源 | 说明 |
| :--- | :--- | :--- |
| 词幕插件库 | [LyricProvider](https://github.com/tomakino/LyricProvider) | 为各音乐播放器提供词幕原生歌词插件 |
| ColorOS 歌词源 | [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge) | 媒体会话歌词协议与 Bridge 主项目 |
| 适配 ColorOS Live Lyrics Providers | [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) | 按播放器下载 provider 插件，本 Fork 直接适配其发布的歌词 |
| 文档 | [使用文档](docs/zh-cn/app/index.md) · [开发者文档](docs/zh-cn/developer/index.md) | 安装配置及歌词源接入说明 |
| 上游社区 | [QQ 交流群](https://qm.qq.com/q/IXif8Zi0Iq) · [Telegram](https://t.me/cslyric) | 词幕上游的交流渠道 |

### 已原生适配的应用

以下名单沿用上游 README，指已接入词幕的播放器，不是 ColorOS Live Lyrics Providers 的安装列表：

- [光锥音乐](https://coneplayer.trantor.ink/)、Flamingo、[BBPlayer](https://bbplayer.roitium.com/)、MobiMusic
- [Kanade](https://github.com/rcmiku/Kanade)、Sollin Player、[QZ Music](https://github.com/lqtmcstudio/QZMusic)、[棉花音乐](https://github.com/pure-music/PureMusic)
- Smart Music Next、[LunaBeat](https://github.com/2755337087/LunaBeat)、[Halcyon](https://github.com/Kifranei/Halcyon)、[NeriPlayer](https://github.com/cwuom/NeriPlayer)、[棱镜音乐](https://github.com/Ryderwe/PrismMusic-Release)

---

## 🛠️ 从源码构建

准备 JDK 17 和 Android SDK Platform 37，在仓库根目录运行：

```sh
./gradlew :lyricon:assembleDebug
```

Windows 使用 `.\gradlew.bat :lyricon:assembleDebug`。如果在含中文的路径下遇到 AIDL 编译错误，请改用纯英文路径。APK 输出至 `lyricon/build/outputs/apk/debug/`。

---

## 🙏 致谢与许可证

感谢 [Lyricon 原项目](https://github.com/tomakino/Lyricon)、[Kifranei/lyricon](https://github.com/Kifranei/lyricon) 的贡献者，以及 [LyricProvider](https://github.com/tomakino/LyricProvider) 和 [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge) 生态的开发者。本仓库按 [Apache License 2.0](LICENSE) 开源。

---

## 👥 贡献者

[![Contributors](https://contrib.rocks/image?repo=sjtt2/lyricon)](https://github.com/sjtt2/lyricon/graphs/contributors)

---

## 📊 访问统计

<p align="center">
  <img src="https://count.getloli.com/@sjtt2_lyricon?theme=booru-lewd&padding=7&offset=0&align=top&scale=1&pixelated=1&darkmode=auto" alt="访问次数" />
</p>
