package io.github.proify.lyricon.xposed.systemui.hook

import android.app.Application
import android.graphics.Point
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_UP
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class StatusBarTouchHookerTest {
    private val lyric = mutableListOf<Int>()
    private val system = mutableListOf<Int>()
    private var bypass = false
    private var enabled = true
    private var hit = true
    private val target = object : StatusBarTouchHooker.Target {
        override val gestureEnabled = true
        override val swipeLeftEnabled = true
        override val swipeRightEnabled = true
        override var longPressHandled = false
        override fun touchPoint(event: MotionEvent, hitTolerance: Int) = if (hit) Point(4, 3) else null
        override fun dispatchTouchToLyric(event: MotionEvent): Boolean {
            lyric += event.actionMasked
            if (event.actionMasked == ACTION_DOWN) assertEquals(4f, event.x, 0f)
            return true
        }
        override fun withSystemTouchDispatch(dispatch: () -> Unit) {
            bypass = true
            try { dispatch() } finally { bypass = false }
        }
    }
    private var clockEnabled = false
    private var clockTaps = 0
    private val clockTarget = object : StatusBarTouchHooker.Target {
        override val gestureEnabled = false
        override val swipeLeftEnabled = false
        override val swipeRightEnabled = false
        override var longPressHandled = false
        override fun touchPoint(event: MotionEvent, hitTolerance: Int): Point? = null
        override fun dispatchTouchToLyric(event: MotionEvent) = false
        override fun withSystemTouchDispatch(dispatch: () -> Unit) {
            bypass = true
            try { dispatch() } finally { bypass = false }
        }
        override fun canTapClock(event: MotionEvent) = clockEnabled
        override fun onClockTap() { clockTaps++ }
    }
    private val downTime = 1000L
    private var systemResult = true
    private val window = object : FrameLayout(RuntimeEnvironment.getApplication()) {
        // Replayed events re-enter the same hook, just as they would in SystemUI.
        override fun dispatchTouchEvent(event: MotionEvent) = StatusBarTouchHooker.dispatchTouch(this, event, { enabled }) {
            // These checks represent a shade that only accepts a touchscreen stream starting
            // in the local status-bar hot zone. Screen and window origins deliberately differ.
            if (event.actionMasked == ACTION_DOWN) {
                assertEquals(InputDevice.SOURCE_TOUCHSCREEN, event.source)
                assertEquals(5, event.getPointerId(0))
                assertEquals(MotionEvent.TOOL_TYPE_FINGER, event.getToolType(0))
                assertEquals(downTime, event.eventTime)
                assertEquals(7f, event.y, 0f)
                assertEquals(47f, event.rawY, 0f)
                if (lyric.isNotEmpty()) assertTrue("replayed DOWN must bypass the lyric child", bypass)
            }
            system += event.actionMasked
            systemResult
        }
    }

    @Before fun register() {
        StatusBarTouchHooker.registerTarget(target)
        StatusBarTouchHooker.registerTarget(clockTarget)
    }
    @After fun unregister() {
        StatusBarTouchHooker.unregisterTarget(target)
        StatusBarTouchHooker.unregisterTarget(clockTarget)
    }

    private fun send(action: Int, dx: Int = 0, dy: Int = 0, elapsed: Long = 0): Boolean {
        val pointer = MotionEvent.PointerProperties().apply { id = 5; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords = MotionEvent.PointerCoords().apply { x = 110f + dx; y = 47f + dy }
        val event = MotionEvent.obtain(downTime, downTime + elapsed, action, 1, arrayOf(pointer),
            arrayOf(coords), 0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        return try {
            event.offsetLocation(-100f, -40f)
            window.dispatchTouchEvent(event)
        } finally { event.recycle() }
    }

    private fun pull(delay: Long) {
        send(ACTION_DOWN)
        send(ACTION_MOVE, dy = 2, elapsed = 10)
        send(ACTION_MOVE, dy = 120, elapsed = delay)
        send(ACTION_MOVE, dy = 240, elapsed = delay + 20)
        send(ACTION_UP, dy = 240, elapsed = delay + 30)
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_CANCEL), lyric)
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_MOVE, ACTION_UP), system)
    }

    @Test fun `fast downward drag reaches the shade as one touchscreen stream`() = pull(40)
    @Test fun `slow downward drag still reaches the shade`() = pull(1200)

    @Test fun `displacement first seen on up still gives the shade a move`() {
        send(ACTION_DOWN)
        send(ACTION_UP, dy = 120, elapsed = 60)
        assertEquals(listOf(ACTION_DOWN, ACTION_CANCEL), lyric)
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_UP), system)
    }

    @Test fun `tap and committed horizontal swipe never reach the shade`() {
        send(ACTION_DOWN)
        send(ACTION_UP)
        send(ACTION_DOWN)
        send(ACTION_MOVE, dx = 200, elapsed = 100)
        send(ACTION_UP, dx = 200, dy = 350, elapsed = 800)
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_MOVE, ACTION_UP), lyric)
        assertTrue(system.isEmpty())
    }

    @Test fun `a long press already acted on cannot also open the shade`() {
        send(ACTION_DOWN)
        target.longPressHandled = true
        send(ACTION_MOVE, dy = 200, elapsed = 800)
        send(ACTION_UP, dy = 200, elapsed = 900)
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_UP), lyric)
        assertTrue(system.isEmpty())
    }

    @Test fun `handoff preserves an unhandled system result without retrying`() {
        systemResult = false
        assertTrue(send(ACTION_DOWN))
        assertEquals(false, send(ACTION_MOVE, dy = 120, elapsed = 80))
        assertEquals(false, send(ACTION_CANCEL, dy = 120, elapsed = 90))
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_CANCEL), system)
        assertEquals(listOf(ACTION_DOWN, ACTION_CANCEL), lyric)
    }

    @Test fun `off or outside lyrics leaves the original stream alone`() {
        enabled = false
        send(ACTION_DOWN)
        send(ACTION_UP)
        enabled = true
        hit = false
        send(ACTION_DOWN)
        send(ACTION_UP)
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_UP), system)
        assertTrue(lyric.isEmpty())
    }

    @Test fun `a tap on the clock is consumed and reported once`() {
        hit = false
        clockEnabled = true
        assertTrue(send(ACTION_DOWN))
        assertTrue(send(ACTION_MOVE, dy = 3, elapsed = 40))
        assertTrue(send(ACTION_UP, dy = 3, elapsed = 60))
        assertEquals(1, clockTaps)
        assertTrue(lyric.isEmpty())
        assertTrue(system.isEmpty())
    }

    @Test fun `a pull that starts on the clock still reaches the shade`() {
        hit = false
        clockEnabled = true
        assertTrue(send(ACTION_DOWN))
        send(ACTION_MOVE, dy = 2, elapsed = 10)
        send(ACTION_MOVE, dy = 120, elapsed = 60)
        send(ACTION_MOVE, dy = 240, elapsed = 80)
        send(ACTION_UP, dy = 240, elapsed = 90)
        assertEquals(0, clockTaps)
        assertTrue(lyric.isEmpty())
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_MOVE, ACTION_UP), system)
    }

    @Test fun `with interception off a clock tap is observed and a drag is left alone`() {
        hit = false
        enabled = false
        clockEnabled = true
        send(ACTION_DOWN)
        send(ACTION_UP, elapsed = 60)
        send(ACTION_DOWN)
        send(ACTION_MOVE, dy = 120, elapsed = 50)
        send(ACTION_UP, elapsed = 100)
        assertEquals(1, clockTaps)
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_MOVE, ACTION_UP), system)
    }

    @Test fun `a clock gesture cancelled before the tap never reports`() {
        hit = false
        clockEnabled = true
        assertTrue(send(ACTION_DOWN))
        assertTrue(send(ACTION_CANCEL, elapsed = 50))
        assertEquals(0, clockTaps)
        assertTrue(system.isEmpty())
    }
}
