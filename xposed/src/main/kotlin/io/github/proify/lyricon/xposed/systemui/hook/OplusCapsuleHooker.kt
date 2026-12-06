/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("unused")

package io.github.proify.lyricon.xposed.systemui.hook

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.core.view.isVisible
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.proify.lyricon.xposed.BuildConfig
import io.github.proify.lyricon.xposed.logger.YLog
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * colorOS监听流体云显示
 *
 * ColorOS 流体云在多应用同时使用时，会创建多个 CapsuleView 实例，
 * 通过轮流切换它们的可见性来展示不同应用的胶囊。切换时序为：
 *   旧 CapsuleView -> INVISIBLE，新 CapsuleView -> VISIBLE
 * 两者可能在同一毫秒内发生，但调用顺序不固定。
 *
 * 修复策略：
 * 1. 用 WeakReference 列表追踪所有 CapsuleView/CapsuleContainer 实例，
 *    只要任意一个可见就认为流体云在显示。
 * 2. 对「隐藏」事件做 debounce（延迟 80ms），避免切换间隙的瞬态 false。
 *    「显示」事件立即生效并取消待执行的隐藏。
 */
object OplusCapsuleHooker {
    private val listeners = CopyOnWriteArrayList<CapsuleStateChangeListener>()

    var isShowing: Boolean = false
        private set

    private const val TAG = "OplusCapsuleHooker"
    private const val SEEDLING_CAPSULE_ROOT =
        "com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleContainerRoot"
    private const val TAP_DURATION_MS = 48L

    /** 胶囊上可能存在的展开入口方法名（无参）。 */
    private val EXPAND_METHOD_NAMES = setOf("expand", "expandCapsule", "showExpanded", "onClick")

    private var lastIsShowing: Boolean? = null
    private var unhookHandle: XposedInterface.HookHandle? = null
    private var currentHook: SetVisibilityMethodHook? = null

    /** 追踪到的胶囊视图与容器（弱引用），用于手势触发展开。 */
    private val capsuleViews = mutableListOf<WeakReference<View>>()
    private val capsuleContainers = mutableListOf<WeakReference<View>>()

    /**
     * 展开当前可见的流体云胶囊。
     *
     * 优先走 ColorOS 胶囊根布局的原生点击处理；不认识该布局的版本保留旧兼容路径。
     * 返回 true 只表示调用完成或触摸被消费，不代表系统已展开胶囊。
     */
    fun expandVisibleCapsule(): Boolean {
        val trackedCapsules = capsuleViews.mapNotNull { it.get() }
        val trackedContainers = capsuleContainers.mapNotNull { it.get() }
        val capsules = trackedCapsules.filter { it.isVisible && it.isShown && it.width > 0 && it.height > 0 }
        val containers = trackedContainers.filter { it.isVisible && it.isShown }
        if (BuildConfig.DEBUG) {
            logExpand("requested: capsule candidates=${capsules.size}/${trackedCapsules.size}, " +
                    "container candidates=${containers.size}/${trackedContainers.size}")
        }
        if (capsules.isEmpty()) {
            logExpand("no visible capsule")
            return false
        }
        for (capsule in capsules) {
            val root = findSeedlingCapsuleRoot(capsule) ?: continue
            val handled = tapThroughRoot(capsule, root)
            logExpand("native ${root.javaClass.simpleName} tap handled=$handled")
            // Don't bypass the native touch/state checks by trying the legacy fallbacks.
            return handled
        }
        for (target in capsules + containers) {
            val name = "${target.javaClass.simpleName}@${System.identityHashCode(target)}"
            if (invokeExpandMethod(target)) {
                logExpand("$name expand method returned")
                return true
            }
            val clickable = findClickListener(target)
            if (clickable != null && clickable.performClick()) {
                logExpand("$name clicked ${clickable.javaClass.simpleName}")
                return true
            }
            if (tapView(target)) {
                logExpand("$name consumed direct tap")
                return true
            }
            if (tapThroughRoot(target)) {
                logExpand("$name consumed tap via window root")
                return true
            }
            logExpand("$name has no expand entry")
        }
        return false
    }

    private fun logExpand(message: String) {
        val line = "expandVisibleCapsule: $message"
        // LSPosed may filter its own INFO logs. Use a dedicated Logcat tag in debug builds.
        if (BuildConfig.DEBUG) Log.i(TAG, line)
        YLog.info(TAG, line)
    }

    /**
     * 直接调用胶囊上的展开入口（若存在）。
     *
     * ColorOS 的胶囊在点按时通常走实例方法展开，比合成触摸事件更可靠：
     * 合成触摸可能被视图的门控条件忽略，而展开方法不依赖输入通路。
     */
    private fun invokeExpandMethod(view: View): Boolean = runCatching {
        var type: Class<*>? = view.javaClass
        while (type != null && type != View::class.java) {
            val method = type.declaredMethods.firstOrNull {
                it.parameterCount == 0 && it.name in EXPAND_METHOD_NAMES
            }
            if (method != null) {
                method.isAccessible = true
                method.invoke(view)
                logExpand("invoked ${view.javaClass.name}.${method.name}()")
                return true
            }
            type = type.superclass
        }
        false
    }.onFailure { error ->
        if (BuildConfig.DEBUG) {
            logExpand("reflection failed on ${view.javaClass.name}: ${(error.cause ?: error).javaClass.name}")
        }
    }.getOrDefault(false)

    private fun findSeedlingCapsuleRoot(capsule: View): View? {
        var parent = capsule.parent as? View
        while (parent != null) {
            if (parent.javaClass.name == SEEDLING_CAPSULE_ROOT) return parent
            parent = parent.parent as? View
        }
        return null
    }

    /** 以胶囊中心为落点，保留原生点击处理同时读取的局部和屏幕坐标。 */
    internal fun tapThroughRoot(capsule: View, root: View = capsule.rootView): Boolean {
        if (root === capsule) return false
        val capsuleLocation = IntArray(2).also { capsule.getLocationOnScreen(it) }
        val rootLocation = IntArray(2).also { root.getLocationOnScreen(it) }
        val screenX = capsuleLocation[0] + capsule.width / 2f
        val screenY = capsuleLocation[1] + capsule.height / 2f
        val localX = screenX - rootLocation[0]
        val localY = screenY - rootLocation[1]
        if (localX < 0f || localY < 0f || localX >= root.width || localY >= root.height) return false
        val downTime = SystemClock.uptimeMillis()
        val down = touch(downTime, downTime, MotionEvent.ACTION_DOWN, screenX, screenY)
        down.offsetLocation(-rootLocation[0].toFloat(), -rootLocation[1].toFloat())
        return try {
            if (!root.dispatchTouchEvent(down)) return false
            val up = touch(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, screenX, screenY)
            try {
                up.offsetLocation(-rootLocation[0].toFloat(), -rootLocation[1].toFloat())
                root.dispatchTouchEvent(up)
            } finally {
                up.recycle()
            }
        } finally {
            down.recycle()
        }
    }

    /**
     * 对视图派发一次轻触（DOWN + UP）。
     * 部分胶囊把展开逻辑放在触摸回调而不是点击回调里，因此优先走真实的触摸派发；
     * 视图明确不消费时才退化为 [View.performClick]。
     */
    internal fun tapView(view: View): Boolean {
        if (!view.isShown || view.width <= 0 || view.height <= 0) return false
        val downTime = SystemClock.uptimeMillis()
        val x = view.width / 2f
        val y = view.height / 2f
        val down = touch(downTime, downTime, MotionEvent.ACTION_DOWN, x, y)
        val up = touch(downTime, downTime + TAP_DURATION_MS, MotionEvent.ACTION_UP, x, y)
        return try {
            if (view.dispatchTouchEvent(down)) {
                view.dispatchTouchEvent(up)
                true
            } else {
                view.performClick()
            }
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    /** 在胶囊及其子视图里找第一个挂了点击监听的视图。 */
    private fun findClickListener(root: View): View? {
        val queue = ArrayDeque<View>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 64) {
            val view = queue.removeFirst()
            visited++
            if (view.isShown && hasClickListener(view)) return view
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) queue.add(view.getChildAt(index))
            }
        }
        return null
    }

    private fun hasClickListener(view: View): Boolean = runCatching {
        val info = View::class.java
            .getDeclaredMethod("getListenerInfo")
            .apply { isAccessible = true }
            .invoke(view) ?: return false
        var type: Class<*>? = info.javaClass
        while (type != null) {
            type.declaredFields.firstOrNull { it.name == "mOnClickListener" }?.let { field ->
                field.isAccessible = true
                return field.get(info) != null
            }
            type = type.superclass
        }
        false
    }.getOrDefault(false)

    private fun touch(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }

    /** 记录一个胶囊视图，供 [expandVisibleCapsule] 在手势触发时派发轻触。 */
    internal fun trackCapsuleView(view: View) = trackView(capsuleViews, view)

    private fun trackView(list: MutableList<WeakReference<View>>, view: View) {
        val iterator = list.iterator()
        var found = false
        while (iterator.hasNext()) {
            val ref = iterator.next().get()
            if (ref == null) {
                iterator.remove()
            } else if (ref === view) {
                found = true
            }
        }
        if (!found) list.add(WeakReference(view))
    }

    private fun anyVisible(list: MutableList<WeakReference<View>>): Boolean {
        val iterator = list.iterator()
        var visibleFound = false
        while (iterator.hasNext()) {
            val ref = iterator.next().get()
            if (ref == null) {
                iterator.remove()
            } else if (ref.isVisible) {
                visibleFound = true
            }
        }
        return visibleFound
    }

    internal fun resetCapsuleTracking() {
        capsuleViews.clear()
        capsuleContainers.clear()
    }

    @SuppressLint("PrivateApi")
    fun isSupportCapsule(classLoader: ClassLoader): Boolean = try {
        classLoader.loadClass("com.android.systemui.plugins.statusbar.CapsulePlugin") != null
    } catch (_: Exception) {
        false
    }

    fun initialize(module: XposedModule, classLoader: ClassLoader) {
        unhookHandle?.unhook()
        currentHook?.cleanup()
        if (!isSupportCapsule(classLoader)) return

        val hook = SetVisibilityMethodHook()
        currentHook = hook

        val setVisibilityMethod = View::class.java.getDeclaredMethod(
            "setVisibility",
            Int::class.javaPrimitiveType
        )

        @Suppress("ObjectLiteralToLambda")
        unhookHandle =
            module.hook(setVisibilityMethod)
                .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    chain.proceed()
                    val view = chain.thisObject as View
                    hook.afterSetVisibility(view)
                    return null
                }
            })
    }

    fun registerListener(listener: CapsuleStateChangeListener): Boolean = listeners.add(listener)
    fun unregisterListener(listener: CapsuleStateChangeListener): Boolean =
        listeners.remove(listener)

    private fun triggerEvent() {
        if (lastIsShowing != null && lastIsShowing == isShowing) return

        lastIsShowing = isShowing
        listeners.forEach { it.onColorOsCapsuleVisibilityChanged(isShowing) }
    }

    private class SetVisibilityMethodHook {
        companion object {
            /** 隐藏事件的 debounce 延迟，用于吸收胶囊切换时的瞬态 INVISIBLE */
            private const val HIDE_DEBOUNCE_MS = 80L
        }

        private val handler = Handler(Looper.getMainLooper())
        private var pendingHideRunnable: Runnable? = null

        /**
         * 清理所有状态：取消待执行的隐藏回调并清空追踪列表。
         * 在 re-initialize / unhook 时调用，防止旧回调基于过期状态运行。
         */
        fun cleanup() {
            pendingHideRunnable?.let { handler.removeCallbacks(it) }
            pendingHideRunnable = null
            OplusCapsuleHooker.resetCapsuleTracking()
        }

        fun afterSetVisibility(view: View) {
            val name = view.javaClass.getSimpleName()

            when (name) {
                "CapsuleContainer" -> {
                    OplusCapsuleHooker.trackView(OplusCapsuleHooker.capsuleContainers, view)
                }

                "CapsuleView" -> {
                    OplusCapsuleHooker.trackCapsuleView(view)
                }

                else -> {
                    return
                }
            }

            val newShowing = OplusCapsuleHooker.anyVisible(OplusCapsuleHooker.capsuleContainers) &&
                    OplusCapsuleHooker.anyVisible(OplusCapsuleHooker.capsuleViews)

            if (newShowing) {
                // 流体云可见：立即生效，取消待执行的隐藏
                pendingHideRunnable?.let { handler.removeCallbacks(it) }
                pendingHideRunnable = null
                isShowing = true
                triggerEvent()
            } else if (isShowing) {
                // CapsuleContainer 变为不可见说明流体云真正消失（用户展开或关闭），
                // 应该立即响应，不需要 debounce。
                // 只有 CapsuleView 之间切换（Container 仍可见）才需要 debounce。
                val containerStillVisible = OplusCapsuleHooker.anyVisible(OplusCapsuleHooker.capsuleContainers)
                if (!containerStillVisible) {
                    // Container 已隐藏，立即生效
                    pendingHideRunnable?.let { handler.removeCallbacks(it) }
                    pendingHideRunnable = null
                    isShowing = false
                    triggerEvent()
                } else if (pendingHideRunnable == null) {
                    // Container 可见但所有 CapsuleView 不可见，说明正在切换胶囊，延迟执行
                    val runnable = Runnable {
                        pendingHideRunnable = null
                        // 再次确认，防止在延迟期间又有新胶囊变为可见
                        val stillShowing = OplusCapsuleHooker.anyVisible(OplusCapsuleHooker.capsuleContainers) &&
                                OplusCapsuleHooker.anyVisible(OplusCapsuleHooker.capsuleViews)
                        isShowing = stillShowing
                        triggerEvent()
                    }
                    pendingHideRunnable = runnable
                    handler.postDelayed(runnable, HIDE_DEBOUNCE_MS)
                }
            }
        }
    }

    interface CapsuleStateChangeListener {
        fun onColorOsCapsuleVisibilityChanged(isShowing: Boolean)
    }
}
