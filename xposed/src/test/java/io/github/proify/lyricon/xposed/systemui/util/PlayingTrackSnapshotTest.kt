package io.github.proify.lyricon.xposed.systemui.util

import android.app.Application
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class PlayingTrackSnapshotTest {
    private data class Session(val pkg: String, val state: Int?)
    private fun pick(preferred: String?, vararg sessions: Session) =
        selectPlayingSession(sessions.asSequence(), preferred, Session::pkg, Session::state)

    @Test fun prefersMatchingPlayingSessionThenSystemOrder() {
        val paused = Session("player", PlaybackState.STATE_PAUSED)
        val first = Session("other", PlaybackState.STATE_PLAYING)
        val match = Session("player", PlaybackState.STATE_PLAYING)
        assertEquals(match, pick("player", paused, first, match))
        assertEquals(first, pick("player", paused, first))
        assertEquals(first, pick(null, paused, first, match))
        assertEquals(first, pick("missing", paused, first, match))
    }

    @Test fun doesNotSelectPausedBufferingStoppedOrUnknownPlayback() {
        for (state in listOf(PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE, null)) {
            assertNull(pick("player", Session("player", state)))
        }
        assertNull(pick(null))
    }

    @Test fun rereadsCurrentTrackWithoutLyricOrPlaybackCallbacks() {
        val app: Application = RuntimeEnvironment.getApplication()
        val manager = shadowOf(requireNotNull(app.getSystemService(MediaSessionManager::class.java)))
        val session = MediaSession(app, "clock-preview")
        val controller = session.controller
        val shadow = shadowOf(controller)
        val player = requireNotNull(controller.packageName)
        fun state(value: Int) = PlaybackState.Builder().setState(value, 0L, 1f).build()
        fun read() = SystemUIMediaUtils.currentPlayingTrack(player)
        try {
            assertNull(read()) // Deferred initialization has not run yet.
            shadow.setPlaybackState(state(PlaybackState.STATE_PLAYING))
            val first = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "First")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Singer")
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "a")
                .build()
            shadow.setMetadata(first) // This session has never supplied lyrics.
            manager.addController(controller)
            SystemUIMediaUtils.init(app)
            val click = SystemUIMediaUtils.PlayingTrackSnapshot(
                session.sessionToken, player, "a", "First", "Singer"
            )
            assertEquals(click, read())

            shadow.setMetadata(MediaMetadata.Builder(first)
                .putString("lyricInfo", """{"lyric":"[00:01.00]First line"}""").build())
            assertEquals(click, read()) // Republishing unrelated fields is not a track change.
            val second = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "  ")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, " ")
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, "Second")
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "b")
                .build()
            shadow.setMetadata(second) // Same token, new track, no lyricInfo.
            val next = click.copy(mediaId = "b", title = "Second", artist = null)
            assertEquals(next, read())
            shadow.setMetadata(MediaMetadata.Builder(second)
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "another recording").build())
            assertEquals(next.copy(mediaId = "another recording"), read()) // Same display text, different track.

            shadow.setPlaybackState(state(PlaybackState.STATE_PAUSED))
            assertNull(read())
            shadow.setPlaybackState(state(PlaybackState.STATE_PLAYING))
            shadow.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "\t")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Singer without title").build())
            assertNull(read())
            shadow.setMetadata(null)
            assertNull(read())
            shadow.setMetadata(second)
            manager.clearControllers()
            assertNull(read())
        } finally {
            manager.clearControllers()
            session.release()
        }
    }
}
