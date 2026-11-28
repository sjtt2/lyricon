package io.github.proify.lyricon.xposed.systemui.lyric.media

import android.app.Application
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import io.github.proify.lyricon.central.BridgeCentral
import io.github.proify.lyricon.central.LocalLyricPlayer
import io.github.proify.lyricon.central.LocalLyricPlayer.ActiveLyrics
import io.github.proify.lyricon.central.provider.player.ActivePlayerCenter
import io.github.proify.lyricon.central.provider.player.ActivePlayerListener
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.ProviderInfo
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class MediaSessionLyricsTest {
    @Test fun `only sessions with lyrics publish and paused seeks do not republish the song`() {
        val session = MediaSession(RuntimeEnvironment.getApplication(), "bridge-provider")
        val source = MediaSessionLyrics(Dispatchers.Unconfined)
        val recorder = Recorder()
        val controller = session.controller
        ActivePlayerCenter.addListener(recorder)
        try {
            val empty = MediaMetadata.Builder().build()
            source.onMediaChanged(controller, empty)
            assertNull(recorder.provider)

            val withLyrics = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Test song")
                .putString("lyricInfo", """{"lyric":"[00:01.000]First line"}""")
                .build()
            source.onMediaChanged(controller, withLyrics)
            assertEquals(controller.packageName, recorder.provider?.playerPackageName)
            assertEquals("First line", recorder.songs.single()?.lyrics?.single()?.text)
            source.onPlaybackStateChanged(controller, PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 1234, 0f).build())
            source.onMediaChanged(controller, withLyrics)
            assertEquals(1234L, recorder.position)
            assertEquals(1, recorder.songs.size)
            assertEquals(ActiveLyrics(requireNotNull(controller.packageName), false, false), LocalLyricPlayer.activeLyrics())

            // A metadata republish without lyricInfo keeps the source (no view rebuild between
            // tracks) but must clear the previous track's lyrics.
            source.onMediaChanged(controller, empty)
            assertEquals(controller.packageName, recorder.provider?.playerPackageName)
            assertNull(recorder.songs.last())
            assertNull(LocalLyricPlayer.activeLyrics())
            source.onMediaChanged(controller, withLyrics)
            assertEquals(controller.packageName, recorder.provider?.playerPackageName)
            assertEquals("First line", recorder.songs.last()?.lyrics?.single()?.text)
            source.onSessionDestroyed(controller)
            assertNull(recorder.provider)
            assertNull(recorder.songs.last())
            assertNull(LocalLyricPlayer.activeLyrics())
        } finally {
            source.onSessionDestroyed(controller)
            ActivePlayerCenter.removeListener(recorder)
            session.release()
        }
    }

    @Test fun `replaced tokens cannot publish a queued song or clear the new token`() {
        val app: Application = RuntimeEnvironment.getApplication()
        val old = MediaSession(app, "old")
        val new = MediaSession(app, "new")
        val queue = ArrayDeque<Runnable>()
        val source = MediaSessionLyrics(object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        })
        val recorder = Recorder()
        fun drain() { while (queue.isNotEmpty()) queue.removeFirst().run() }
        fun lyrics(text: String) = MediaMetadata.Builder()
            .putString("lyricInfo", """{"lyric":"[00:01.000]$text"}""").build()
        ActivePlayerCenter.addListener(recorder)
        try {
            source.onMediaChanged(old.controller, lyrics("old"))
            source.onSessionDestroyed(old.controller)
            source.onMediaChanged(new.controller, lyrics("superseded"))
            source.onMediaChanged(new.controller, lyrics("new"))
            assertNull(LocalLyricPlayer.activeLyrics()) // Neither token has published yet.
            drain()
            source.onSessionDestroyed(old.controller)
            drain()
            assertEquals("new", recorder.songs.single()?.lyrics?.single()?.text)
            assertEquals(new.controller.packageName, recorder.provider?.playerPackageName)
            assertEquals(ActiveLyrics(requireNotNull(new.controller.packageName), false, false), LocalLyricPlayer.activeLyrics())
        } finally {
            source.onSessionDestroyed(new.controller)
            drain()
            ActivePlayerCenter.removeListener(recorder)
            old.release()
            new.release()
        }
    }

    @Test fun `word and translation flags follow only valid lines of the current song`() {
        val info = ProviderInfo("source", "player")
        LocalLyricPlayer(info).use { local ->
            val plain = RichLyricLine(begin = 0, end = 1000, text = "line")
            val timed = plain.copy(words = listOf(LyricWord(begin = 0, end = 1000, text = "line")))
            val translated = plain.copy(begin = 1000, end = 2000, translation = "译文")
            val invalid = timed.copy(begin = -1, translation = "filtered out")
            fun publish(vararg lines: RichLyricLine) = local.setSong(Song(lyrics = lines.toList()))
            publish(timed, translated)
            assertEquals(ActiveLyrics("player", true, true), LocalLyricPlayer.activeLyrics())
            publish(timed)
            assertEquals(ActiveLyrics("player", true, false), LocalLyricPlayer.activeLyrics())
            publish(translated)
            assertEquals(ActiveLyrics("player", false, true), LocalLyricPlayer.activeLyrics())
            publish(plain, invalid)
            assertEquals(ActiveLyrics("player", false, false), LocalLyricPlayer.activeLyrics())
            publish(invalid)
            assertNull(LocalLyricPlayer.activeLyrics())
        }
    }

    @Test fun `native takeover and disconnect use the selected session not its reported identity`() {
        val app: Application = RuntimeEnvironment.getApplication()
        BridgeCentral.initialize(app)
        val info = ProviderInfo("source", "player", processName = "media-session:1")
        val native = LyriconFactory.createProvider(app, info, centralPackageName = app.packageName)
        native.autoSync = false
        val local = LocalLyricPlayer(info)
        try {
            val song = Song(lyrics = listOf(RichLyricLine(begin = 0, end = 1000, text = "line")))
            local.setSong(song)
            val expected = ActiveLyrics("player", false, false)
            assertEquals(expected, LocalLyricPlayer.activeLyrics())
            assertTrue(native.register())
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(native.player.setPlaybackState(true))
            local.setSong(song)
            assertNull(LocalLyricPlayer.activeLyrics()) // Local has lyrics, but native is selected.

            assertTrue(native.player.setPlaybackState(false))
            local.setPlayback(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0L, 1f).build())
            assertEquals(expected, LocalLyricPlayer.activeLyrics())
            assertTrue(native.unregister()) // Same ProviderInfo as local; cannot release its session.
            assertEquals(expected, LocalLyricPlayer.activeLyrics())
        } finally {
            native.destroy()
            local.close()
        }
        assertNull(LocalLyricPlayer.activeLyrics())
    }

    @Test fun `a track without lyrics keeps the source but never looks like it is playing`() {
        val session = MediaSession(RuntimeEnvironment.getApplication(), "bridge-playlist")
        val source = MediaSessionLyrics(Dispatchers.Unconfined)
        val recorder = Recorder()
        val controller = session.controller
        fun metadata(title: String, text: String?) = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .apply { if (text != null) putString("lyricInfo", """{"lyric":"[00:01.000]$text"}""") }
            .build()
        ActivePlayerCenter.addListener(recorder)
        try {
            source.onMediaChanged(controller, metadata("First", "First line"))
            val provider = recorder.provider
            val playing = PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 5000, 1f).build()
            source.onPlaybackStateChanged(controller, playing)
            assertTrue(recorder.playing)

            // The player publishes the next track before Bridge adds lyricInfo.
            source.onMediaChanged(controller, metadata("Second", null))
            source.onPlaybackStateChanged(controller, playing)
            assertEquals(provider, recorder.provider)
            assertNull(recorder.songs.last())
            assertTrue("a lyric-less source must not hold the active slot", !recorder.playing)

            source.onMediaChanged(controller, metadata("Second", "Second line"))
            assertEquals(provider, recorder.provider)
            assertEquals("Second line", recorder.songs.last()?.lyrics?.single()?.text)
            assertTrue(recorder.playing)

            // Clearing metadata is not session destruction either. No new playback event is needed.
            source.onMediaCleared(controller)
            assertNull(recorder.songs.last())
            assertEquals(provider, recorder.provider)
            assertTrue(!recorder.playing)
            source.onMediaChanged(controller, metadata("Third", "Third line"))
            assertTrue(recorder.playing)
            assertEquals("Third line", recorder.songs.last()?.lyrics?.single()?.text)
        } finally {
            source.onSessionDestroyed(controller)
            ActivePlayerCenter.removeListener(recorder)
            session.release()
        }
    }

    private class Recorder : ActivePlayerListener {
        var provider: ProviderInfo? = null
        val songs = mutableListOf<Song?>()
        var position = -1L
        var playing = false
        override fun onActiveProviderChanged(providerInfo: ProviderInfo?) { provider = providerInfo }
        override fun onSongChanged(song: Song?) { songs.add(song) }
        override fun onSeekTo(position: Long) { this.position = position }
        override fun onPlaybackStateChanged(isPlaying: Boolean) { playing = isPlaying }
        override fun onPositionChanged(position: Long) = Unit
        override fun onSendText(text: String?) = Unit
        override fun onDisplayTranslationChanged(isDisplayTranslation: Boolean) = Unit
        override fun onDisplayRomaChanged(isDisplayRoma: Boolean) = Unit
    }
}
