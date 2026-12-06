package com.oplus.systemui.plugins.seedling.capsule.ui.view

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout

/** Test double for the ColorOS layout that owns capsule gestures. */
internal class CapsuleContainerRoot(context: Context) : FrameLayout(context) {
    var acceptsTap = true
    val actions = mutableListOf<Int>()
    val coordinates = mutableListOf<List<Float>>()

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        actions += event.actionMasked
        coordinates += listOf(event.x, event.y, event.rawX, event.rawY)
        return acceptsTap
    }
}
