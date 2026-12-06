package io.github.proify.lyricon.xposed.systemui.hook

import android.app.Activity
import android.app.Application
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleContainerRoot
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OplusCapsuleHookerTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup()
    private val root = FrameLayout(activity.get())
    private val events = mutableListOf<Int>()
    private var clicks = 0

    private val capsule = object : FrameLayout(activity.get()) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            events += event.actionMasked
            return true
        }
    }

    @Before fun attach() {
        OplusCapsuleHooker.resetCapsuleTracking()
        activity.get().setContentView(root)
        root.addView(capsule, FrameLayout.LayoutParams(200, 48))
        root.layout(0, 0, 480, 48)
        capsule.layout(10, 0, 210, 48)
    }

    @After fun detach() {
        OplusCapsuleHooker.resetCapsuleTracking()
        activity.pause().stop().destroy()
    }

    @Test fun `expand dispatches one complete tap to the visible capsule`() {
        OplusCapsuleHooker.trackCapsuleView(capsule)
        assertTrue(OplusCapsuleHooker.expandVisibleCapsule())
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), events)
        assertTrue(ShadowLog.getLogsForTag("OplusCapsuleHooker").any {
            it.msg.contains("consumed direct tap")
        })
    }

    private fun attachCapsuleToNativeRoot(): CapsuleContainerRoot {
        root.removeView(capsule)
        val nativeRoot = CapsuleContainerRoot(activity.get())
        root.addView(nativeRoot, FrameLayout.LayoutParams(300, 60))
        nativeRoot.addView(capsule, FrameLayout.LayoutParams(200, 48))
        nativeRoot.layout(40, 10, 340, 70)
        capsule.layout(10, 4, 210, 52)
        OplusCapsuleHooker.trackCapsuleView(capsule)
        return nativeRoot
    }

    @Test fun `native root receives the tap before its consuming child`() {
        val nativeRoot = attachCapsuleToNativeRoot()
        val location = IntArray(2).also { nativeRoot.getLocationOnScreen(it) }

        assertTrue(OplusCapsuleHooker.expandVisibleCapsule())
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), nativeRoot.actions)
        val expected = listOf(110f, 28f, location[0] + 110f, location[1] + 28f)
        assertEquals(listOf(expected, expected), nativeRoot.coordinates)
        assertTrue(events.isEmpty())
    }

    @Test fun `native root rejection does not retry on its child`() {
        val nativeRoot = attachCapsuleToNativeRoot()
        nativeRoot.acceptsTap = false

        assertFalse(OplusCapsuleHooker.expandVisibleCapsule())
        assertEquals(listOf(MotionEvent.ACTION_DOWN), nativeRoot.actions)
        assertTrue(events.isEmpty())
    }

    @Test fun `tap through the window root lands on the capsule`() {
        assertTrue(OplusCapsuleHooker.tapThroughRoot(capsule, root))
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), events)
    }

    @Test fun `hidden or missing capsule is never tapped`() {
        assertFalse(OplusCapsuleHooker.expandVisibleCapsule())

        capsule.visibility = View.GONE
        OplusCapsuleHooker.trackCapsuleView(capsule)
        assertFalse(OplusCapsuleHooker.expandVisibleCapsule())
        assertTrue(events.isEmpty())
        val messages = ShadowLog.getLogsForTag("OplusCapsuleHooker").map { it.msg }
        assertTrue(messages.any { it.contains("capsule candidates=0/0") })
        assertTrue(messages.any { it.contains("capsule candidates=0/1") })
        assertTrue(messages.any { it.contains("no visible capsule") })
    }

    @Test fun `a capsule that declines touch falls back to a click`() {
        val plain = object : FrameLayout(activity.get()) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
        }
        plain.setOnClickListener { clicks++ }
        root.addView(plain, FrameLayout.LayoutParams(200, 48))
        root.layout(0, 0, 480, 48)
        plain.layout(10, 48, 210, 96)

        assertTrue(OplusCapsuleHooker.tapView(plain))
        assertEquals(1, clicks)
    }

    @Test fun `zero sized view cannot be tapped`() {
        val unmeasured = FrameLayout(activity.get())
        root.addView(unmeasured, FrameLayout.LayoutParams(0, 0))
        assertFalse(OplusCapsuleHooker.tapView(unmeasured))
        assertTrue(events.isEmpty())
    }
}
