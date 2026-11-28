# Lyric Providers

Lyric providers send lyrics, playback state, and translation data to Lyricon. The main
Lyricon app manages display configuration, but it does not guarantee lyrics for every player by
itself.

## Sources

Install lyric providers from the official source:

- [LyricProvider Releases](https://github.com/proify/LyricProvider/releases)

## Reuse a ColorOS Bridge provider

[ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge) and Lyricon can read lyrics from the same player session. No notification access or forwarding from the Bridge app is required.

1. Keep the compatible [Bridge provider](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers) and follow its scope instructions. Remove that player from the old Lyricon plugin’s scope, then restart the player. Other players can keep their native plugins.
2. In **Lyricon → Settings**, enable **Use ColorOS Bridge lyric sources**, leave the built-in core service enabled and restart System UI. The switch is off by default; turning it off also requires a System UI restart.
3. Play a song with lyrics, seek, then switch to a track without lyrics. Timing should follow the player and the previous lyrics should clear.

With the switch on, open **Lyric Providers → Built-in lyric sources → ColorOS Bridge lyrics**. The card reports the actual input state: **Restart System UI to apply** means the switch has not taken effect, **Waiting for lyrics** means the input is listening but no Bridge session with lyrics is selected, and **In use** means Lyricon has selected one. Full mode also shows the player and the timing and translation data available for this track.

**Tap the card to see installed Bridge lyric providers**, even when nothing is playing. The list checks known upstream package names. A new or repackaged plugin may be missing from the list, but Lyricon can still read compatible lyrics from its player session. This is an inventory, not a list of enabled or scoped LSPosed modules. If a provider is installed but the card stays on “Waiting for lyrics”, check the player scope and try a track with lyrics.

This input reads the [MediaSession `lyricInfo` contract](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge/blob/2a578c4/docs/PLAYER_INTEGRATION.md). Line timing, word timing and translations depend on the supplied data. Word timings are never synthesized; TTML and Readify sentence windows are not parsed. Installing Bridge alone does not add lyrics to a player that never publishes them.

## View Available Providers

Open Lyricon and enter **Lyric Providers**. Available and recognized providers are grouped by
category.

| Field   | Description                                                        |
|:--------|:-------------------------------------------------------------------|
| Name    | Provider or adapter name                                           |
| Author  | Provider author information                                        |
| Version | Installed provider version                                         |
| Tags    | Supported capabilities, such as word-by-word lyrics or translation |

## List Display Mode

The top-right menu can switch the provider list mode.

| Mode    | Description                                              |
|:--------|:---------------------------------------------------------|
| Compact | Shows essential information for daily use                |
| Full    | Shows more tags and provider details                    |

## Per-provider lyric controls

Tap the **gear icon** in the top-right corner of a provider card to open lyric controls. Settings belong to the plugin package, defaulting to all lyrics enabled and zero delay. A plugin serving multiple players shares its own settings. Options include disabling all lyrics, only the primary line, or subtitles (translation, romanization and additional text below the primary line).

Delay ranges from -30000 to 30000 milliseconds: positive values delay lyrics, negative values advance them, and zero preserves original synchronization. Changes take effect immediately for the current app; the top-right Miuix **Reset icon button** only restores the selected provider. Timed lyrics, word highlighting, seeking and retained paused lyrics share the same lyric offset. Player progress and listening history use actual playback time. Plain text can be delayed but cannot be shown before arrival; switching sources, seeking or pausing cancels pending old text. Controls are included in style backups. Restart System UI after first upgrading to a version with this feature.

## Capability Tags

| Tag                 | Meaning                                        |
|:--------------------|:-----------------------------------------------|
| Word-by-word lyrics | The provider can supply word-level timing data |
| Translation         | The provider can supply translated lyrics      |

If a tag is missing, Lyricon may still show plain lyrics, but that capability will not be available.

## Provider Installed But Not Working

Check in this order:

1. The provider APK was installed successfully.
2. The provider supports the current player version.
3. The player is playing a track with available lyrics.
4. For native plugins, the provider appears on the Lyricon provider page. For Bridge sources, check the compatibility switch and player scope instead.
5. The player was reopened after installing or updating the provider.

## No Available Providers

If the page shows that no lyric providers are available:

- Confirm that a provider is installed.
- Confirm that Lyricon has permission to query installed apps.
- Confirm that the provider package and version are compatible with Lyricon.
- Reopen Lyricon and the music player.
