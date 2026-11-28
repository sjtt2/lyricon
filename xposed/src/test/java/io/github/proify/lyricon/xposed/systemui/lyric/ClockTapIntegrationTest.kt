package io.github.proify.lyricon.xposed.systemui.lyric

import android.app.Activity
import android.app.Application
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextClock
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.lyric.style.LyricStyle
import io.github.proify.lyricon.lyric.view.RichLyricLineView
import io.github.proify.lyricon.xposed.systemui.hook.StatusBarTouchHooker
import io.github.proify.lyricon.xposed.systemui.util.SystemUIMediaUtils
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockTapIntegrationTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup()
    private val haptics = mutableListOf<Int>()
    private val bar = object : FrameLayout(activity.get()) {
        override fun performHapticFeedback(feedbackConstant: Int): Boolean = haptics.add(feedbackConstant)
    }
    private val clock = TextClock(bar.context)
    private val controller = StatusBarViewController(bar, LyricStyle())

    @Before fun attach() {
        // A playing lyric requests a frame every vsync. Let test time, not vsync itself,
        // advance the clock so a Handler deadline can be checked to the millisecond.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        activity.get().setContentView(bar)
        bar.addView(clock, FrameLayout.LayoutParams(100, 48))
        bar.addView(controller.lyricView)
        StatusBarTouchHooker.registerTarget(controller)
        bar.layout(0, 0, 480, 48)
        clock.layout(12, 0, 112, 48)
    }

    @After fun detach() {
        controller.onDestroy()
        activity.pause().stop().destroy()
    }

    private fun tap(capture: Boolean, offset: Int = 10) {
        val loc = IntArray(2).also { clock.getLocationOnScreen(it) }
        val t = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(t, t + if (action == MotionEvent.ACTION_UP) 40 else 0,
                action, (loc[0] + offset).toFloat(), (loc[1] + 10).toFloat(), 0)
            try { StatusBarTouchHooker.dispatchTouch(bar, e, { capture }) { true } }
            finally { e.recycle() }
        }
    }

    @Test fun `tapping the clock restores the current lyric with interception on or off`() {
        controller.lyricView.setPlaying(true)
        controller.lyricView.setText("First line")
        for (enabled in listOf(true, false)) {
            controller.setUserShowClock(true)
            controller.lyricView.setText("Current line")
            tap(enabled, offset = 140)
            assertTrue(controller.lyricView.userHideLyric)
            tap(enabled)
            assertFalse(controller.lyricView.userHideLyric)
            assertEquals(View.VISIBLE, controller.lyricView.visibility)
            assertFalse(controller.lyricView.isTrackPreviewVisible)
        }
    }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun showClockWithLyrics() {
        controller.lyricView.setPlaying(true)
        controller.lyricView.setSong(Song(lyrics = listOf(RichLyricLine(begin = 0, end = 300_000, text = "Current line"))))
        controller.lyricView.seekTo(1000)
        assertEquals(View.VISIBLE, controller.lyricView.visibility)
        controller.setUserShowClock(true)
    }

    @Test fun `manual restore waits indefinitely and only a confirmed enabled tap vibrates`() {
        for (capture in listOf(true, false)) {
            for (enabled in listOf(false, true)) {
                haptics.clear()
                controller.lyricView.hapticEnabled = enabled
                showClockWithLyrics()
                advance(61_000)
                tap(capture, offset = 140)
                assertTrue(controller.lyricView.userHideLyric)
                assertTrue(haptics.isEmpty())
                tap(capture)
                assertFalse(controller.lyricView.userHideLyric)
                assertEquals(if (enabled) listOf(HapticFeedbackConstants.KEYBOARD_TAP) else emptyList<Int>(), haptics)
            }
        }
    }

    @Test fun `presets and custom durations restore lyrics at their deadline without a tap or vibration`() {
        for (seconds in listOf(2, 5, 7)) {
            controller.updateClockRestoreSeconds(seconds)
            showClockWithLyrics()
            advance(seconds * 1000L - 1)
            assertTrue(controller.lyricView.userHideLyric)
            advance(1)
            assertFalse(controller.lyricView.userHideLyric)
            val lyric = controller.lyricView
            assertEquals("${seconds}s: locked=${lyric.isHideOnLockScreen()}, disabled=${lyric.isDisabledVisible}, " +
                "hasLine=${lyric.textView.shouldShow()}, children=${lyric.textView.childCount}, previewable=${lyric.canPreviewTrack}",
                View.VISIBLE, lyric.visibility)
        }
        assertTrue(haptics.isEmpty())
    }

    @Test fun `automatic restore shows the latest plain text even when it changes behind the clock`() {
        val view = controller.lyricView
        controller.updateClockRestoreSeconds(2)
        view.setPlaying(true)
        view.setText("First line")
        controller.setUserShowClock(true)
        advance(1000)
        view.setText("Latest line")
        advance(1000)
        assertEquals("Latest line", (view.textView.getChildAt(0) as RichLyricLineView).main.model.text)
        assertTrue(view.textView.shouldShow())
        assertEquals(View.VISIBLE, view.visibility)
    }

    @Test fun `tapping early cancels the old deadline even if the clock is shown again`() {
        controller.updateClockRestoreSeconds(2)
        showClockWithLyrics()
        advance(1000)
        tap(true)
        controller.setUserShowClock(true)
        advance(1000)
        assertTrue(controller.lyricView.userHideLyric)
        advance(1000)
        assertFalse(controller.lyricView.userHideLyric)
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), haptics)
    }

    @Test fun `changing delay counts from clock entry and switching to manual cancels restore`() {
        controller.updateClockRestoreSeconds(5)
        showClockWithLyrics()
        advance(1500)
        controller.updateClockRestoreSeconds(2)
        advance(500)
        assertFalse(controller.lyricView.userHideLyric)
        controller.setUserShowClock(true)
        controller.updateClockRestoreSeconds(0)
        advance(5000)
        assertTrue(controller.lyricView.userHideLyric)
    }

    @Test fun `destroying the controller cancels a pending restore`() {
        controller.updateClockRestoreSeconds(2)
        showClockWithLyrics()
        controller.onDestroy()
        advance(2000)
        assertTrue(controller.lyricView.userHideLyric)
    }

    @Test fun `clock previews a playing session even when central has never had a song`() {
        val app = bar.context.applicationContext
        val session = MediaSession(app, "instrumental")
        val manager = shadowOf(requireNotNull(app.getSystemService(MediaSessionManager::class.java)))
        val media = shadowOf(session.controller)
        try {
            media.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Instrumental").build())
            media.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            manager.addController(session.controller)
            SystemUIMediaUtils.init(app)
            tap(false)
            assertTrue(controller.lyricView.isTrackPreviewVisible)
            assertTrue(controller.computeShouldApplyPlayingRules())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            assertFalse(controller.computeShouldApplyPlayingRules())
            assertEquals(View.GONE, controller.lyricView.visibility)
            media.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, 0, 0f).build())
            tap(true)
            assertFalse(controller.lyricView.isTrackPreviewVisible)
        } finally {
            manager.clearControllers()
            session.release()
        }
    }
}
