<!--suppress ALL -->

<p align="center">
  <img src="resources/logo.svg" width="100" alt="Lyricon logo"/>
</p>

<h1 align="center">Lyricon•sjtt2 Fork</h1>

<p align="center">
  <b>An Xposed module that displays lyrics in the Android status bar</b>
</p>

<p align="center">
  <a href="https://github.com/sjtt2/lyricon/releases">Fork releases</a> ·
  <a href="https://github.com/sjtt2/lyricon/actions/workflows/android.yml">Build artifacts</a> ·
  <a href="https://github.com/Kifranei/lyricon">Upstream</a> ·
  <a href="README.md">简体中文</a>
</p>

<p align="center">
  <img src="resources/z.gif" alt="Lyricon status bar lyrics demo" width="539"/>
</p>

---

## ℹ️ About This Fork

This is a personal fork of [Kifranei/lyricon](https://github.com/Kifranei/lyricon), which is based on the original [Lyricon (词幕)](https://github.com/tomakino/Lyricon) project. It keeps the upstream features and adds a few things I wanted for everyday use. The focus is **status bar lyrics on ColorOS**, including support for [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers), Fluid Cloud integration, and better status bar gestures.

- This fork uses its own application ID, `io.github.sjtt2.lyricon.fork`, so it does not replace the original Lyricon app or Kifranei's version. Settings do not migrate automatically. [Back up your settings](docs/en/app/backup-restore.md) before switching, then enable the new module and set its scope in LSPosed. Avoid enabling both modules at the same time.

---

## ✨ Features

### What's New in This Fork (sjtt2/lyricon)

- **Support for ColorOS Live Lyrics Providers** — Lyricon reads lyrics that the [provider plugins](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) publish to the player's media session. No second lyrics plugin for the same player, forwarding from the Bridge app, or notification access is required. The **Lyric Providers** screen shows whether the source is in use and lists recognized plugins installed on the device.
- **Switch between lyrics and the clock** — Assign **Toggle lyrics / clock** to the tap gesture. Tap the lyrics to show the clock, then tap the clock to bring the lyrics back. Manual restore is the default; you can also set a 2-second, 5-second, or custom 1–60 second delay. Taps respect the haptic feedback setting.
- **Expand ColorOS Fluid Cloud with a lyric gesture** — Assign **Expand Fluid Cloud** to a gesture to open the currently visible Fluid Cloud capsule. This feature requires a compatible ROM.
- **Fix: pull down the notification shade from the lyrics area** — Swiping down from the lyrics area now opens the notification shade even when **Root window touch interception** is enabled. Horizontal swipes and long presses still follow your gesture settings.
- **Improved Restart System UI button** — On Android 14 and later, the button prefers to restart System UI through the loaded Lyricon module without asking for a separate root grant for the app. It clears the restart reminder only after confirming that a new System UI process has started. It does not reboot the device.

### Upstream Enhancements (Kifranei/lyricon)

- **Per-provider lyric controls** — Turn off all lyrics, the main line, or the secondary line for each plugin, and adjust its timing offset in milliseconds. See [provider settings](docs/en/app/providers.md).
- **Listening history and poster wall** — Off by default. When enabled, history is stored locally. Songs, artists, and albums are ranked by actual listening time, with filters and PNG poster export. See [listening history](docs/en/app/listening-history.md).
- **Xiaomi HyperOS Super Island integration** — Hide Super Island while lyrics are visible, or automatically narrow the lyrics when Super Island appears.
- **Rainbow lyrics, sustained-note glow, and HDR highlights** — Built-in light and dark rainbow gradients, an optional pulsing glow on sustained lyrics, and optional HDR highlights on supported devices.
- **Liquid-glass navigation bar and redesigned About page** — Choose between a docked and a floating bottom bar. The About page uses an animated shader background and frosted-glass cards.
- **libxposed API 101 / 102** — Works with compatible frameworks that provide either API version.

### Original Lyricon Features

- **Status bar lyrics** — Word-by-word lyrics, translations, and duet mode, depending on the data supplied by the lyrics source.
- **Modular lyrics sources** — Players can provide lyrics through native integration or a separate provider plugin.
- **Appearance controls** — Customize fonts, lyric icons, placement, spacing, and animations.

---

## 🚀 Getting Started

### Requirements

- **Android and architecture:** Android 10 (API 29) or later. This repository currently builds `arm64-v8a` APKs.
- **Module framework:** A rooted device running LSPosed or a compatible Xposed framework supporting **libxposed API 101 or 102**. Integration with vendor-specific capsules varies by ROM and system version.

### Installation and Setup

1. **Install the app.** Check [this fork's releases](https://github.com/sjtt2/lyricon/releases). If no APK is available, look for an [Android CI build artifact](https://github.com/sjtt2/lyricon/actions/workflows/android.yml) or build from source. Upstream APKs do not include the changes listed under “What's New in This Fork.”
2. **Enable the module.** In LSPosed, enable Lyricon and select **System UI (`com.android.systemui`)** in its scope. On Xiaomi devices, also select **`miui.systemui.plugin`** if you want Super Island integration.
3. **Restart System UI.** Open Lyricon afterward and check that the home screen says **Activated**. If the in-app restart button is unavailable after a first install or an upgrade, restart System UI manually or reboot the device.
4. **Choose a lyrics source.** Use your player's native integration, install the corresponding [LyricProvider plugin](https://github.com/tomakino/LyricProvider), or follow the ColorOS Live Lyrics Providers setup below. You generally only need one lyrics source per player.
5. **Play a song and adjust the layout.** Start with a track that has lyrics. Once they appear, adjust the anchor, width, and style as needed. See [ROM notes](docs/en/app/rom-notes.md) and [troubleshooting](docs/en/app/troubleshooting.md) for help.

### Set Up ColorOS Live Lyrics Providers

1. Install or keep the [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) plugin for your player and follow its scope instructions. If the same player is also in the scope of an older Lyricon plugin, remove it from that plugin's scope and restart the player.
2. In **Lyricon → Settings**, turn on **Use ColorOS Bridge lyric sources** (off by default), leave the built-in core service enabled, and restart System UI.
3. Play a song with lyrics and open **Lyric Providers → Built-in lyric sources → ColorOS Bridge lyrics**. **In use** means Lyricon has selected that source. Tap the card to see recognized provider plugins installed on the device.

> The app uses **ColorOS Bridge lyrics** as a short label. Installing the ColorOS Live Lyrics Bridge app alone does not make lyrics available: the player must publish compatible media-session data. Line timing, word timing, and translations depend on what the provider supplies. See [Lyric Providers](docs/en/app/providers.md#reuse-a-coloros-bridge-provider) for details.

---

## 🧩 Ecosystem and Support

| Category | Resource | What it's for |
| :--- | :--- | :--- |
| Lyricon plugins | [LyricProvider](https://github.com/tomakino/LyricProvider) | Native Lyricon lyrics plugins for individual players |
| ColorOS lyrics project | [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge) | The main Bridge project and documentation for the media-session lyrics protocol |
| Player plugins | [ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) | Player-specific plugins whose published lyrics this fork can read |
| Documentation | [User guide](docs/en/app/index.md) · [Developer guide](docs/en/developer/index.md) | Setup, configuration, and lyrics integration |
| Upstream community | [QQ group](https://qm.qq.com/q/IXif8Zi0Iq) · [Telegram](https://t.me/cslyric) | Community channels for the upstream project |

### Players with Native Lyricon Integration

This list comes from the upstream README. It lists players that integrate with Lyricon, not installed ColorOS Live Lyrics Providers plugins:

- [Cone Player](https://coneplayer.trantor.ink/), Flamingo, [BBPlayer](https://bbplayer.roitium.com/), MobiMusic
- [Kanade](https://github.com/rcmiku/Kanade), Sollin Player, [QZ Music](https://github.com/lqtmcstudio/QZMusic), [Pure Music](https://github.com/pure-music/PureMusic)
- Smart Music Next, [LunaBeat](https://github.com/2755337087/LunaBeat), [Halcyon](https://github.com/Kifranei/Halcyon), [NeriPlayer](https://github.com/cwuom/NeriPlayer), [Prism Music](https://github.com/Ryderwe/PrismMusic-Release)

---

## 🛠️ Building from Source

With JDK 17 and Android SDK Platform 37 installed, run this from the repository root:

```sh
./gradlew :lyricon:assembleDebug
```

On Windows, use `.\gradlew.bat :lyricon:assembleDebug`. If AIDL compilation fails in a path containing non-ASCII characters, build from an ASCII-only path. The APK is written to `lyricon/build/outputs/apk/debug/`.

---

## 🙏 Acknowledgments and License

Thanks to the contributors to the [original Lyricon project](https://github.com/tomakino/Lyricon) and [Kifranei/lyricon](https://github.com/Kifranei/lyricon), and to the developers behind [LyricProvider](https://github.com/tomakino/LyricProvider) and [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge). This repository is licensed under the [Apache License 2.0](LICENSE).

---

## 👥 Contributors

[![Contributors](https://contrib.rocks/image?repo=sjtt2/lyricon)](https://github.com/sjtt2/lyricon/graphs/contributors)

---

## 📊 Visitor Count

<p align="center">
  <img src="https://count.getloli.com/@sjtt2_lyricon?theme=booru-lewd&amp;padding=7&amp;offset=0&amp;align=top&amp;scale=1&amp;pixelated=1&amp;darkmode=auto" alt="Page visit count" />
</p>
