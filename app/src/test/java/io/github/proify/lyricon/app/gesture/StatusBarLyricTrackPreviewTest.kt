package io.github.proify.lyricon.app.gesture

import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.children
import io.github.proify.lyricon.lyric.style.LyricStyle
import io.github.proify.lyricon.statusbarlyric.StatusBarLyric
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusBarLyricTrackPreviewTest {
    private val view = StatusBarLyric(RuntimeEnvironment.getApplication(), LyricStyle(), null)
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun title() = view.children.filterIsInstance<TextView>().single().text.toString()

    @Test fun `without a lyric source show title and artist for three seconds`() {
        view.showTrackPreview("First", "Artist")
        assertTrue(view.isTrackPreviewVisible)
        assertEquals("First - Artist", title())
        advance(2999)
        assertTrue(view.isTrackPreviewVisible)
        advance(1)
        assertFalse(view.isTrackPreviewVisible)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun `new preview without artist replaces the old one and gets its own timeout`() {
        view.showTrackPreview("First", "Artist")
        advance(2000)
        view.showTrackPreview("Second", " ")
        advance(1000)
        assertEquals("Second", title())
        advance(2000)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun `new lyrics invalidate the preview and its timeout cannot hide them`() {
        view.showTrackPreview("First", null)
        view.setPlaying(true)
        view.setText("Actual lyric")
        advance(3000)
        assertFalse(view.isTrackPreviewVisible)
        assertTrue(view.textView.shouldShow())
        assertEquals(View.VISIBLE, view.visibility)
    }

    @Test fun `pause or clock selection clears preview even without central playback`() {
        view.showTrackPreview("Track", null)
        view.setPlaying(false)
        assertEquals(View.GONE, view.visibility)
        view.showTrackPreview("Track", null)
        view.userHideLyric = true
        view.userHideLyric = false
        assertFalse(view.isTrackPreviewVisible)
        assertEquals(View.GONE, view.visibility)
    }
}
