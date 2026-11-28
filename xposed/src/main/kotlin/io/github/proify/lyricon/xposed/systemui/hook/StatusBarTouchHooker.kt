/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 */

package io.github.proify.lyricon.xposed.systemui.hook

import android.annotation.SuppressLint
import android.graphics.Point
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.proify.lyricon.xposed.logger.YLog
import io.github.proify.lyricon.xposed.systemui.lyric.LyricPrefs
import java.util.concurrent.CopyOnWriteArraySet

/**
 * ColorOS 的流体云胶囊可能盖在歌词之上。只接管从歌词区域开始的手势，避免点一次
 * 同时触发歌词和胶囊。竖向拖动时取消歌词、补齐系统缺少的 DOWN，然后退出派发路径，
 * 由原生状态栏处理 MOVE 到 UP（包括 SystemUI 自己的跨窗口路由）。
 */
object StatusBarTouchHooker {
    private const val TAG = "StatusBarTouchHooker"
    private val CANDIDATE_CLASS_NAMES = listOf(
        "com.android.systemui.statusbar.window.StatusBarWindowView",
        "com.android.systemui.statusbar.phone.StatusBarWindowView",
    )
    private const val HIT_TOLERANCE_PX = 8
    private var unhookHandle: XposedInterface.HookHandle? = null
    private val targets = CopyOnWriteArraySet<Target>()
    private var activeGesture: GestureSession? = null
    private var replaying = false

    interface Target {
        val gestureEnabled: Boolean
        val swipeLeftEnabled: Boolean
        val swipeRightEnabled: Boolean
        val longPressHandled: Boolean

        /** 命中则返回相对于歌词视图的落点；不要求与状态栏窗口位于同一视图树。 */
        fun touchPoint(event: MotionEvent, hitTolerance: Int): Point?
        fun dispatchTouchToLyric(event: MotionEvent): Boolean
        fun withSystemTouchDispatch(dispatch: () -> Unit)
    }

    private class GestureSession(
        val window: ViewGroup, val target: Target, val down: MotionEvent,
        val offsetX: Float, val offsetY: Float, val slop: Int
    ) {
        var lyricClaimed = false
        var cancelled = false

        fun toLyric(event: MotionEvent, action: Int = event.action): Boolean {
            val copy = MotionEvent.obtain(event)
            try {
                copy.action = action
                copy.offsetLocation(offsetX, offsetY)
                return target.dispatchTouchToLyric(copy)
            } finally {
                copy.recycle()
            }
        }
    }

    @SuppressLint("PrivateApi")
    fun initialize(module: XposedModule, classLoader: ClassLoader) {
        if (unhookHandle != null) return
        var lastError: Throwable? = null
        for (className in CANDIDATE_CLASS_NAMES) {
            try {
                val windowViewClass = Class.forName(className, false, classLoader)
                val method = findDispatchTouchEvent(windowViewClass)
                    ?: throw NoSuchMethodException("$className 未定义 dispatchTouchEvent")
                method.isAccessible = true

                @Suppress("ObjectLiteralToLambda")
                unhookHandle = module.hook(method).intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val view = chain.thisObject as? ViewGroup ?: return chain.proceed()
                        // The method can be inherited from ViewGroup: never intercept unrelated views.
                        if (!windowViewClass.isInstance(view)) return chain.proceed()
                        val event = chain.args.getOrNull(0) as? MotionEvent ?: return chain.proceed()
                        return dispatchTouch(view, event, { LyricPrefs.rootTouchHookEnabled }) {
                            chain.proceed() as Boolean
                        }
                    }
                })
                YLog.info(TAG, "Hooked ${windowViewClass.name}.dispatchTouchEvent")
                return
            } catch (t: Throwable) {
                lastError = t
                YLog.info(TAG, "Candidate $className unavailable: ${t.message}")
            }
        }
        YLog.error(TAG, "Failed to hook StatusBarWindowView.dispatchTouchEvent", lastError)
    }

    private fun findDispatchTouchEvent(clazz: Class<*>): java.lang.reflect.Method? {
        var current: Class<*>? = clazz
        while (current != null && current != View::class.java) {
            current.declaredMethods.firstOrNull {
                it.name == "dispatchTouchEvent" &&
                        it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == MotionEvent::class.java
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    fun unhook() {
        unhookHandle?.unhook()
        unhookHandle = null
        clearGesture(cancel = true)
    }

    fun registerTarget(target: Target) { targets.add(target) }

    fun unregisterTarget(target: Target) {
        targets.remove(target)
        if (activeGesture?.target === target) clearGesture(cancel = true)
    }

    internal fun dispatchTouch(view: ViewGroup, event: MotionEvent, enabled: () -> Boolean, proceed: () -> Boolean): Boolean {
        if (replaying) return proceed()
        val consumed = try {
            routeTouch(view, event, enabled)
        } catch (t: Throwable) {
            YLog.error(TAG, "Intercept failed, fallback to system", t)
            false
        }
        // Continue live events exactly once, including when the system returns false.
        return consumed || proceed()
    }

    private fun routeTouch(view: ViewGroup, event: MotionEvent, enabled: () -> Boolean): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            clearGesture(cancel = true)
            if (!enabled()) return false
            for (target in targets) {
                val point = target.touchPoint(event, HIT_TOLERANCE_PX) ?: continue
                val session = GestureSession(view, target, MotionEvent.obtain(event),
                    point.x - event.x, point.y - event.y, ViewConfiguration.get(view.context).scaledTouchSlop)
                activeGesture = session
                val handled = session.toLyric(event)
                if (!handled && activeGesture === session) clearGesture(cancel = false)
                return handled
            }
            return false
        }

        val session = activeGesture ?: return false
        if (session.window !== view) return false
        val ending = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        try {
            if (session.cancelled) return true
            if (session.target.longPressHandled) session.lyricClaimed = true
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (!session.lyricClaimed) return yieldToSystem(session, event)
                // A lyric action already won. Don't give SystemUI half of a multi-touch sequence.
                session.cancelled = true
                session.toLyric(event, MotionEvent.ACTION_CANCEL)
                return true
            }
            if (!session.lyricClaimed && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
                val dx = event.rawX - session.down.rawX
                val dy = event.rawY - session.down.rawY
                val left = session.target.swipeLeftEnabled
                val right = session.target.swipeRightEnabled
                if (GestureArbitration.shouldYieldToSystem(dx, dy, session.slop, left, right)) {
                    return yieldToSystem(session, event)
                }
                session.lyricClaimed = GestureArbitration.shouldKeepToLyric(dx, dy, session.slop, left, right)
            }
            session.toLyric(event)
            return true
        } finally {
            if (ending && activeGesture === session) clearGesture(cancel = false)
        }
    }

    private fun yieldToSystem(session: GestureSession, event: MotionEvent): Boolean {
        activeGesture = null
        try {
            session.toLyric(event, MotionEvent.ACTION_CANCEL)
            replaying = true
            session.target.withSystemTouchDispatch {
                // Preserve source, pointer IDs/tool types, times and window-local vs raw coordinates.
                // A DOWN rebuilt from rawX/rawY and "now" is not the touchscreen event SystemUI saw.
                session.window.dispatchTouchEvent(session.down)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // Some streams have no MOVE until the final displacement arrives with UP.
                    val move = MotionEvent.obtain(event)
                    try {
                        move.action = MotionEvent.ACTION_MOVE
                        session.window.dispatchTouchEvent(move)
                    } finally { move.recycle() }
                }
            }
        } finally {
            replaying = false
            session.down.recycle()
        }
        return false
    }

    private fun clearGesture(cancel: Boolean) {
        val session = activeGesture ?: return
        activeGesture = null
        try {
            if (cancel && !session.cancelled) session.toLyric(session.down, MotionEvent.ACTION_CANCEL)
        } finally { session.down.recycle() }
    }
}
