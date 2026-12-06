/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.xposed.systemui.lyric

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import io.github.proify.android.extensions.crc32
import io.github.proify.android.extensions.dp
import io.github.proify.android.extensions.isLandScape
import io.github.proify.android.extensions.setColorAlpha
import io.github.proify.android.extensions.toBitmap
import io.github.proify.lyricon.app.bridge.AppBridge.LyricGesturePrefs
import io.github.proify.lyricon.colorextractor.palette.ColorExtractor
import io.github.proify.lyricon.colorextractor.palette.ColorPaletteResult
import io.github.proify.lyricon.common.util.ResourceMapper
import io.github.proify.lyricon.common.util.ScreenStateMonitor
import io.github.proify.lyricon.lyric.style.BasicStyle
import io.github.proify.lyricon.lyric.style.LyricStyle
import io.github.proify.lyricon.statusbarlyric.StatusBarLyric
import io.github.proify.lyricon.xposed.logger.YLog
import io.github.proify.lyricon.xposed.systemui.hook.ClockViewFinder
import io.github.proify.lyricon.xposed.systemui.hook.OplusCapsuleHooker
import io.github.proify.lyricon.xposed.systemui.hook.StatusBarColorMonitor
import io.github.proify.lyricon.xposed.systemui.hook.StatusBarTouchHooker
import io.github.proify.lyricon.xposed.systemui.lyric.LyricViewController.isPlaying
import io.github.proify.lyricon.xposed.systemui.lyric.control.LyricControlPopup
import io.github.proify.lyricon.xposed.systemui.util.OnColorChangeListener
import io.github.proify.lyricon.xposed.systemui.util.SystemUIMediaUtils
import io.github.proify.lyricon.xposed.systemui.util.ViewVisibilityController
import java.io.File
import java.util.Locale
import kotlin.math.min

/**
 * 状态栏歌词视图控制器：负责歌词视图的注入、位置锚定及显隐逻辑
 */
@SuppressLint("DiscouragedApi")
class StatusBarViewController(
    val statusBarView: ViewGroup,
    var currentLyricStyle: LyricStyle,
    // Keep gesture observation on the actual status-bar layout. Touch events do not bubble
    // from its children to the root view used for wide lyric layout injection.
    private val touchView: ViewGroup = statusBarView
) : ScreenStateMonitor.ScreenStateListener, StatusBarTouchHooker.Target {
    companion object {
        const val TAG = "StatusBarViewController"
    }

    val context: Context = statusBarView.context.applicationContext
    val visibilityController: ViewVisibilityController = ViewVisibilityController(statusBarView)
    val lyricView: StatusBarLyric by lazy { createLyricView(currentLyricStyle) }

    // --- 手势控制状态 (随偏好热更新) ---
    private var gestureEnabledValue: Boolean = LyricGesturePrefs.DEFAULT_ENABLED
    private var swipeLeftAction: Int = LyricGesturePrefs.DEFAULT_SWIPE_LEFT
    private var swipeRightAction: Int = LyricGesturePrefs.DEFAULT_SWIPE_RIGHT
    private var tapAction: Int = LyricGesturePrefs.DEFAULT_TAP
    private var longPressAction: Int = LyricGesturePrefs.DEFAULT_LONG_PRESS

    private var lastAnchor = ""
    private var lastInsertionOrder = -1
    private var internalRemoveLyricViewFlag = false
    private var lastHighlightView: View? = null
    private var colorMonitorView: View? = null
    private var coverColorPaletteResult: ColorPaletteResult? = null
    private var systemStatusBarColor: SystemStatusBarColor? = null
    private var lastStatusColorLogFingerprint: String? = null

    // --- 临时隐藏歌词（由 ACTION_TOGGLE_CLOCK 手势驱动）---
    private var clockShownAt: Long? = null
    private val userShowClock get() = clockShownAt != null
    private var clockRestoreSeconds = LyricGesturePrefs.DEFAULT_CLOCK_RESTORE_SECONDS
    private val mainHandler = Handler(Looper.getMainLooper())
    private val restoreLyrics = Runnable { setUserShowClock(false) }

    // 歌词隐藏期间的恢复通道：歌词视图为 GONE 收不到触摸，
    // 需要另挂监听在状态栏上，观察时钟区域的点击来恢复。
    private var restoreTouchObserver: View.OnTouchListener? = null
    private var wrappedOriginalTouchListener: View.OnTouchListener? = null
    private var listenerInfoField: java.lang.reflect.Field? = null
    private var onTouchListenerField: java.lang.reflect.Field? = null

    private val colorChangeListener = object : OnColorChangeListener {

        private var colorFingerprint: String? = null
        override fun onColorChanged(color: Int, darkIntensity: Float) {
            val colorFingerprint = color.toString() + darkIntensity
            if (colorFingerprint == this.colorFingerprint) return
            this.colorFingerprint = colorFingerprint

            updateStatusColor(SystemStatusBarColor(color, darkIntensity))
        }
    }

    private val onGlobalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        applyVisibilityRulesNow()
        healAfterHierarchyChange()
        StatusBarColorMonitor.refresh()
    }

    /**
     * 亮暗色切换等场景下 SystemUI 会重建部分状态栏子视图：
     * 时钟实例被替换会导致取色监听断流，歌词视图可能被移出父容器。
     * 在全局布局回调里做轻量自愈（均有同状态早退，开销可忽略）。
     */
    private fun healAfterHierarchyChange() {
        val clock = getClockView()
        if (clock != null && clock !== colorMonitorView) {
            colorMonitorView?.let { StatusBarColorMonitor.unbindClockView(it) }
            colorMonitorView = clock
            StatusBarColorMonitor.bindClockView(clock)
            StatusBarColorMonitor.refresh()
            YLog.info(TAG, "Clock view changed, color monitor re-registered")
        }

        if (!lyricView.isAttachedToWindow && statusBarView.isAttachedToWindow &&
            !currentLyricStyle.basicStyle.meizuTickerEnabled
        ) {
            checkLyricViewExists()
        }
    }

    // --- 生命周期与初始化 ---
    fun onCreate() {
        statusBarView.addOnAttachStateChangeListener(statusBarAttachListener)
        statusBarView.viewTreeObserver.addOnGlobalLayoutListener(onGlobalLayoutListener)
        lyricView.addOnAttachStateChangeListener(lyricAttachListener)
        ScreenStateMonitor.addListener(this)
        lyricView.onPlayingChanged = { playing ->
            // 双击隐藏只在本次播放内生效，停止播放即复位
            if (!playing) setUserShowClock(false)
        }

        // 手势控制:读取偏好并绑定回调,手势动作可配置
        refreshGestureConfig()
        lyricView.gestureListener = { gesture -> onLyricGesture(gesture) }

        // 根窗口触摸拦截：ColorOS 流体云胶囊覆盖状态栏后会截走全部触摸事件，
        // 注册为拦截目标后由 StatusBarWindowView.dispatchTouchEvent 在顶层直接分发。
        StatusBarTouchHooker.registerTarget(this)
        SystemUIMediaUtils.registerListener(previewMediaListener)

        StatusBarColorMonitor.bindStatusBar(statusBarView)
        colorMonitorView = getClockView()
        StatusBarColorMonitor.bindClockView(colorMonitorView)
        StatusBarColorMonitor.addListener(colorChangeListener)

        statusBarView.doOnAttach { checkLyricViewExists() }
        YLog.info(tag = TAG, "Lyric view created for $statusBarView")
    }

    fun onDestroy() {
        mainHandler.removeCallbacks(restoreLyrics)
        StatusBarTouchHooker.unregisterTarget(this)
        SystemUIMediaUtils.unregisterListener(previewMediaListener)
        statusBarView.removeOnAttachStateChangeListener(statusBarAttachListener)
        statusBarView.viewTreeObserver.removeOnGlobalLayoutListener(onGlobalLayoutListener)
        lyricView.removeOnAttachStateChangeListener(lyricAttachListener)
        ScreenStateMonitor.removeListener(this)
        lyricView.onPlayingChanged = null
        lyricView.gestureListener = null
        uninstallRestoreObserver()
        lyricView.setOnClickListener(null)
        lyricView.clearTrackPreview()
        LyricControlPopup.dismissIfOwnedBy(lyricView)
        StatusBarColorMonitor.removeListener(colorChangeListener)
        colorMonitorView?.let { StatusBarColorMonitor.unbindClockView(it) }
        colorMonitorView = null
        YLog.info(tag = TAG, "Lyric view destroyed for $statusBarView")
    }

    // --- 核心业务逻辑 ---

    /**
     * 更新状态栏颜色，内部决定最终颜色
     */
    internal fun updateStatusColor(systemStatusBarColor: SystemStatusBarColor) {
        this.systemStatusBarColor = systemStatusBarColor

        val textStyle = currentLyricStyle.packageStyle.text
        var colorSource = "system"
        val statusColor = lyricView.currentStatusColor.apply {
            darkIntensity = systemStatusBarColor.darkIntensity

            val coverPalette = coverColorPaletteResult
            when {
                coverPalette != null
                        && textStyle.enableExtractCoverTextColor
                        && textStyle.enableExtractCoverTextGradient -> {
                    val themeColors = coverPalette
                        .let { if (isLightMode) it.lightModeColors else it.darkModeColors }

                    val gradient = themeColors.swatches
                    colorSource = "cover-gradient"
                    color = gradient
                    translucentColor = gradient.map {
                        it.setColorAlpha(0.75f)
                    }.toIntArray()
                }

                coverPalette != null
                        && textStyle.enableExtractCoverTextColor -> {
                    val themeColors = coverPalette
                        .let { if (isLightMode) it.lightModeColors else it.darkModeColors }

                    val primary = themeColors.primary
                    colorSource = "cover"
                    color = intArrayOf(primary)
                    translucentColor = intArrayOf(primary.setColorAlpha(0.75f))
                }

                else -> {
                    color = intArrayOf(systemStatusBarColor.color)
                    translucentColor =
                        intArrayOf(systemStatusBarColor.color.setColorAlpha(0.5f))
                }
            }
        }
        lyricView.setStatusBarColor(statusColor)
        logStatusColorApplied(colorSource, statusColor, systemStatusBarColor, textStyle)
    }

    /**
     * 更新歌词样式及位置，若锚点或顺序变化则重新注入视图
     */
    fun updateLyricStyle(lyricStyle: LyricStyle) {
        this.currentLyricStyle = lyricStyle
        val basicStyle = lyricStyle.basicStyle

        // Flyme 原生 Ticker 与 Xposed 覆盖层互斥：开启时跳过/移除注入。
        if (basicStyle.meizuTickerEnabled) {
            if (lyricView.isAttachedToWindow) {
                internalRemoveLyricViewFlag = true
                (lyricView.parent as? ViewGroup)?.removeView(lyricView)
                internalRemoveLyricViewFlag = false
                YLog.info(TAG, "Meizu ticker enabled: StatusBarLyric overlay removed")
            }
            lastAnchor = ""
            lastInsertionOrder = -1
            lyricView.updateStyle(lyricStyle)
            refreshGestureConfig()
            return
        }

        val needUpdateLocation = lastAnchor != basicStyle.anchor
                || lastInsertionOrder != basicStyle.insertionOrder
                || !lyricView.isAttachedToWindow

        if (needUpdateLocation) {
            YLog.info(
                TAG,
                "Lyric location changed: ${basicStyle.anchor}, order ${basicStyle.insertionOrder}"
            )
            updateLocation(basicStyle)
        }
        lyricView.updateStyle(lyricStyle)
        logLyricWidthState("style-applied", basicStyle)
        lyricView.post { logLyricWidthState("post-style", basicStyle) }
        refreshGestureConfig()

        systemStatusBarColor?.let { updateStatusColor(it) }
    }

    fun updateCoverThemeColors(coverFile: File?) {
        coverColorPaletteResult = null
        try {
            val bitmap = coverFile?.toBitmap() ?: run {
                applyCurrentStatusColor()
                return
            }
            ColorExtractor.extractAsync(
                bitmap = bitmap,
                cacheKey = {
                    coverFile.crc32().toString()
                }) {
                coverColorPaletteResult = it
                YLog.info(
                    TAG,
                    "Cover palette extracted: result=${it != null} " +
                            "light=${it?.lightModeColors?.swatches.describeColors()} " +
                            "dark=${it?.darkModeColors?.swatches.describeColors()}"
                )
                applyCurrentStatusColor()
                bitmap.recycle()
            }
        } catch (e: Exception) {
            YLog.error(TAG, "Failed to extract cover theme colors", e)
        }
    }

    /**
     * 处理视图注入逻辑：根据 BasicStyle 寻找锚点并插入歌词视图
     */
    private fun updateLocation(baseStyle: BasicStyle) {
        val anchor = baseStyle.anchor
        val anchorId = context.resources.getIdentifier(anchor, "id", context.packageName)
        val anchorView = statusBarView.findViewById<View>(anchorId) ?: return run {
            YLog.error(TAG, "Lyric anchor view $anchor not found")
        }

        val anchorParent = anchorView.parent as? ViewGroup ?: return run {
            YLog.error(TAG, "Lyric anchor parent not found")
        }

        // 标记内部移除，避免触发冗余的 detach 逻辑
        internalRemoveLyricViewFlag = true

        (lyricView.parent as? ViewGroup)?.removeView(lyricView)

        val anchorIndex = anchorParent.indexOfChild(anchorView)

        val lp = createLyricLayoutParams(baseStyle)

        // 执行插入：在前或在后
        val targetIndex =
            if (baseStyle.insertionOrder == BasicStyle.INSERTION_ORDER_AFTER) anchorIndex + 1
            else anchorIndex
        anchorParent.addView(lyricView, targetIndex, lp)

        lyricView.updateVisibility()
        lastAnchor = anchor
        lastInsertionOrder = baseStyle.insertionOrder
        internalRemoveLyricViewFlag = false

        YLog.info(TAG, "Lyric injected: anchor $anchor, index $targetIndex")
        logAnchorContainer(anchorParent, anchor, targetIndex)
        logLyricWidthState("injected", baseStyle, anchorParent)
    }

    /**
     * 与 upstream 一致：复用歌词视图已有的 LayoutParams（由 [StatusBarLyric] 按样式维护宽度/边距），
     * 仅在首次注入且尚无 LayoutParams 时按自动宽度创建。
     *
     * 早期 fork 在此处强制改写宽度并向上关闭整条祖先链的 clipChildren/clipToPadding，
     * 会永久改变 SystemUI 容器的裁剪行为，使歌词越出锚点容器、与相邻图标重叠，
     * 表现为「锚点位置不对」，已移除。
     */
    private fun createLyricLayoutParams(baseStyle: BasicStyle): ViewGroup.LayoutParams {
        return lyricView.layoutParams ?: ViewGroup.LayoutParams(
            calculateRequestedLyricWidth(baseStyle),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun calculateRequestedLyricWidth(baseStyle: BasicStyle): Int {
        val requested = baseStyle.getAutoWidth(
            context.isLandScape(),
            isOplusCapsuleShowing = OplusCapsuleHooker.isShowing
        ).dp
        val screenWidth = statusBarView.resources.displayMetrics.widthPixels
        return if (screenWidth > 0 && requested > 0) min(requested, screenWidth) else requested
    }

    private fun logLyricWidthState(
        stage: String,
        baseStyle: BasicStyle,
        parent: ViewGroup? = lyricView.parent as? ViewGroup
    ) {
        val lp = lyricView.layoutParams
        YLog.info(
            TAG,
            "Lyric width $stage: requested=${calculateRequestedLyricWidth(baseStyle)} " +
                    "lpWidth=${lp?.width} lpHeight=${lp?.height} " +
                    "measured=${lyricView.measuredWidth} width=${lyricView.width} " +
                    "parent=${parent?.javaClass?.name} parentWidth=${parent?.width} " +
                    "statusWidth=${statusBarView.width} lpClass=${lp?.javaClass?.name}"
        )
    }

    fun checkLyricViewExists() {
        if (lyricView.isAttachedToWindow) return
        lastAnchor = ""
        lastInsertionOrder = -1
        updateLyricStyle(currentLyricStyle)
    }

    // --- 辅助方法 ---

    private fun getClockView(): View? = ClockViewFinder.find(statusBarView)

    private fun applyCurrentStatusColor() {
        updateStatusColor(
            systemStatusBarColor
                ?: colorMonitorView?.currentSystemStatusBarColor()
                ?: SystemStatusBarColor(color = Color.BLACK, darkIntensity = 0f)
        )
    }

    private fun View.currentSystemStatusBarColor(): SystemStatusBarColor {
        val color = (this as? TextView)?.currentTextColor ?: Color.BLACK
        return SystemStatusBarColor(
            color = color,
            darkIntensity = ColorUtils.calculateLuminance(color).toFloat()
        )
    }

    private fun logStatusColorApplied(
        colorSource: String,
        statusColor: io.github.proify.lyricon.statusbarlyric.StatusColor,
        systemStatusBarColor: SystemStatusBarColor,
        textStyle: io.github.proify.lyricon.lyric.style.TextStyle
    ) {
        val customColor = textStyle.color(statusColor.isLightMode)
        val visualSource = if (textStyle.enableCustomTextColor) "custom" else colorSource
        val fingerprint = listOf(
            visualSource,
            colorSource,
            statusColor.isLightMode,
            statusColor.color.contentHashCode(),
            statusColor.translucentColor.contentHashCode(),
            textStyle.enableCustomTextColor,
            customColor?.normal?.contentHashCode(),
            customColor?.background?.contentHashCode(),
            customColor?.highlight?.contentHashCode()
        ).joinToString("|")

        if (fingerprint == lastStatusColorLogFingerprint) return
        lastStatusColorLogFingerprint = fingerprint

        YLog.info(
            TAG,
            "Status color applied: visual=$visualSource statusSource=$colorSource " +
                    "lightMode=${statusColor.isLightMode} " +
                    "system=${systemStatusBarColor.color.toColorHex()} " +
                    "darkIntensity=${systemStatusBarColor.darkIntensity} " +
                    "status=${statusColor.color.describeColors()} " +
                    "translucent=${statusColor.translucentColor.describeColors()} " +
                    "customNormal=${customColor?.normal.describeColors()} " +
                    "customBg=${customColor?.background.describeColors()} " +
                    "customHighlight=${customColor?.highlight.describeColors()}"
        )
    }

    private fun IntArray?.describeColors(): String =
        this?.let { "size=${it.size} first=${it.firstOrNull()?.toColorHex() ?: "none"}" }
            ?: "null"

    private fun Int.toColorHex(): String =
        String.format(Locale.US, "#%08X", this)

    private var wasPlayingBeforeVisibilityUpdate: Boolean = false

    fun computeShouldApplyPlayingRules(): Boolean {
        if (userShowClock) return false
        // 无词曲目的临时预览占据了歌词位置，此时按「正在播放」处理，
        // 否则「播放时隐藏时钟」之类的规则不会生效，预览会和系统时钟叠在一起。
        if (lyricView.isTrackPreviewVisible) return true
        return (isPlaying || lyricView.keepLyricsOnPause) && when {
            lyricView.isDisabledVisible -> !lyricView.isHideOnLockScreen()
            lyricView.isVisible -> true
            else -> false
        }
    }

    private fun applyVisibilityRulesNow() {
        val isPlaying = computeShouldApplyPlayingRules()
        fun apply() {
            visibilityController.applyVisibilityRules(
                rules = currentLyricStyle.basicStyle.visibilityRules,
                isPlaying = isPlaying
            )
        }

        if (!isPlaying) {
            // 仅在之前是播放状态时才更新（避免重复更新非播放状态的隐藏逻辑）
            if (wasPlayingBeforeVisibilityUpdate) {
                apply()
                wasPlayingBeforeVisibilityUpdate = false
            }
        } else {
            apply()
            wasPlayingBeforeVisibilityUpdate = true
        }
    }

    private fun createLyricView(style: LyricStyle) =
        StatusBarLyric(context, style, getClockView() as? TextView)

    // --- 手势控制 ---

    /**
     * 从偏好刷新手势配置，并同步视图的手势开关与点击可用状态。
     */
    private fun refreshGestureConfig() {
        gestureEnabledValue = LyricPrefs.gestureEnabled
        swipeLeftAction = LyricPrefs.gestureAction(
            LyricGesturePrefs.KEY_SWIPE_LEFT,
            LyricGesturePrefs.DEFAULT_SWIPE_LEFT
        )
        swipeRightAction = LyricPrefs.gestureAction(
            LyricGesturePrefs.KEY_SWIPE_RIGHT,
            LyricGesturePrefs.DEFAULT_SWIPE_RIGHT
        )
        tapAction = LyricPrefs.gestureAction(
            LyricGesturePrefs.KEY_TAP,
            LyricGesturePrefs.DEFAULT_TAP
        )
        longPressAction = LyricPrefs.gestureAction(
            LyricGesturePrefs.KEY_LONG_PRESS,
            LyricGesturePrefs.DEFAULT_LONG_PRESS
        )

        lyricView.enabledGestures = StatusBarLyric.GestureType.entries.filterTo(mutableSetOf()) {
            gestureAction(it) != LyricGesturePrefs.ACTION_NONE
        }
        lyricView.gestureEnabled = gestureEnabledValue
        lyricView.hapticEnabled = LyricPrefs.gestureHapticEnabled
        updateClockRestoreSeconds(LyricPrefs.clockRestoreSeconds)
        // 只有手势控制开启时才接收点击，面板由用户配置的 TAP 动作显式打开。
        // 关闭后既不识别手势，也不保留历史单击监听器。
        lyricView.setOnClickListener(null)
        lyricView.isClickable = gestureEnabledValue && lyricView.enabledGestures.isNotEmpty()
        if (!StatusBarTouchHooker.isInstalled && (gestureEnabledValue || userShowClock)) {
            ensureRestoreObserverInstalled()
        } else {
            uninstallRestoreObserver()
        }
    }

    /**
     * 手势回调入口:根据当前配置将手势映射为动作并执行
     */
    private fun onLyricGesture(gesture: StatusBarLyric.GestureType) {
        if (!gestureEnabledValue) return

        val action = gestureAction(gesture)

        when (action) {
            LyricGesturePrefs.ACTION_NONE -> Unit
            LyricGesturePrefs.ACTION_TOGGLE_PLAY -> PlaybackControl.togglePlay(keepLyricsOnPause = true)
            LyricGesturePrefs.ACTION_PREVIOUS -> PlaybackControl.previous()
            LyricGesturePrefs.ACTION_NEXT -> PlaybackControl.next()
            LyricGesturePrefs.ACTION_OPEN_CONTROL -> LyricControlPopup.show(lyricView)
            LyricGesturePrefs.ACTION_TOGGLE_CLOCK -> setUserShowClock(!userShowClock)
            LyricGesturePrefs.ACTION_EXPAND_CAPSULE -> OplusCapsuleHooker.expandVisibleCapsule()
            else -> YLog.warning(TAG, "Unknown gesture action: $action")
        }
    }

    private fun gestureAction(gesture: StatusBarLyric.GestureType): Int = when (gesture) {
        StatusBarLyric.GestureType.SWIPE_LEFT -> swipeLeftAction
        StatusBarLyric.GestureType.SWIPE_RIGHT -> swipeRightAction
        StatusBarLyric.GestureType.TAP -> tapAction
        StatusBarLyric.GestureType.LONG_PRESS -> longPressAction
    }

    // --- 根窗口触摸拦截 (StatusBarTouchHooker.Target) ---

    /**
     * 是否允许根窗口拦截器把触摸交给歌词。
     *
     * 手势总开关关闭时保持 false：此时歌词与普通状态栏视图无异，
     * 不应由拦截器抢走胶囊容器的触摸。
     */
    override val gestureEnabled: Boolean
        get() = gestureEnabledValue && lyricView.enabledGestures.isNotEmpty()

    override val swipeLeftEnabled: Boolean
        get() = lyricView.canHandleGesture(StatusBarLyric.GestureType.SWIPE_LEFT)

    override val swipeRightEnabled: Boolean
        get() = lyricView.canHandleGesture(StatusBarLyric.GestureType.SWIPE_RIGHT)

    override val longPressHandled: Boolean
        get() = lyricView.gestureLongPressFired

    /**
     * 命中测试：仅在歌词真正可见时参与接管。
     *
     * 可见性以 [View.VISIBLE] 判定而不使用 [View.isShown]，
     * 避免状态栏父链上出现 GONE/INVISIBLE 标记时误判为不可见。
     */
    override fun touchPoint(event: MotionEvent, hitTolerance: Int): Point? {
        if (!gestureEnabled) return null
        if (lyricView.visibility != View.VISIBLE) return null
        if (!lyricView.isAttachedToWindow) return null
        if (lyricView.width <= 0 || lyricView.height <= 0) return null

        val location = IntArray(2)
        lyricView.getLocationOnScreen(location)

        val left = location[0] - hitTolerance
        val top = location[1] - hitTolerance
        val right = location[0] + lyricView.width + hitTolerance
        val bottom = location[1] + lyricView.height + hitTolerance

        if (event.rawX < left || event.rawX > right || event.rawY < top || event.rawY > bottom) {
            return null
        }

        return Point((event.rawX - location[0]).toInt(), (event.rawY - location[1]).toInt())
    }

    override fun canTapClock(event: MotionEvent): Boolean {
        if (!lyricView.isAttachedToWindow || lyricView.isVisible || !touchView.isShown) return false
        if (!userShowClock && !gestureEnabledValue) return false
        if (!isTouchInClockArea(event)) return false
        // 只在命中时钟时读取媒体会话；没有正在播放的曲目就保留原生点击行为。
        return userShowClock || (lyricView.canPreviewTrack && previewTrackOrNull() != null)
    }

    override fun onClockTap() {
        if (userShowClock) {
            lyricView.performTapHapticFeedback(touchView)
            setUserShowClock(false)
        }
        if (!gestureEnabledValue || !lyricView.canPreviewTrack) return
        val track = previewTrackOrNull() ?: return
        previewedTrack = track
        lyricView.showTrackPreview(track.title, track.artist)
        applyVisibilityRulesNow()
    }

    /**
     * 把拦截器修正过坐标的事件派发给歌词控件。
     *
     * 歌词手势只关心相对位移，坐标修正的目的仅在于让按压反馈与
     * [StatusBarLyric] 内部的滑动判定拿到正确的局部量。
     */
    override fun dispatchTouchToLyric(event: MotionEvent): Boolean = lyricView.dispatchTouchEvent(event)

    override fun withSystemTouchDispatch(dispatch: () -> Unit) = lyricView.withTouchPassThrough(dispatch)

    /**
     * 记录锚点容器类型与插入后的实际子视图顺序。
     *
     * 插入位置靠 [ViewGroup.addView] 的 index 决定，这只对按索引排布的容器
     * （LinearLayout 等）成立；若容器是 ConstraintLayout / 自定义排版容器，
     * 子视图顺序由约束或自定义 onLayout 决定，index 不影响视觉先后。
     * 出现"插入顺序设置无效"时，先看这条日志里的容器类型。
     */
    private fun logAnchorContainer(parent: ViewGroup, anchor: String, targetIndex: Int) {
        val order = (0 until parent.childCount).joinToString(", ") { i ->
            val child = parent.getChildAt(i)
            val name = runCatching {
                if (child.id != View.NO_ID) child.resources.getResourceEntryName(child.id) else null
            }.getOrNull() ?: child.javaClass.simpleName
            "$i:$name"
        }
        YLog.info(
            TAG,
            "Anchor container: ${parent.javaClass.name} anchor=$anchor " +
                    "insertedAt=$targetIndex children=[$order]"
        )
    }

    /**
     * 临时以时钟替代歌词显示。
     *
     * 由 [LyricGesturePrefs.ACTION_TOGGLE_CLOCK] 手势触发，只在本次播放内生效，
     * 停止播放时由 [lyricView].onPlayingChanged 复位。
     */
    internal fun setUserShowClock(show: Boolean) {
        if (userShowClock == show) return
        if (show && !StatusBarTouchHooker.isInstalled && !ensureRestoreObserverInstalled()) {
            YLog.warning(TAG, "Hide lyric aborted: no restore channel available")
            return
        }
        clockShownAt = if (show) SystemClock.uptimeMillis() else null
        scheduleClockRestore()
        lyricView.userHideLyric = show
        applyVisibilityRulesNow()
        if (!show) LyricViewController.refreshTranslationDisplay()
        YLog.info(TAG, "Gesture clock toggle: showClock=$show")
    }

    internal fun updateClockRestoreSeconds(seconds: Int) {
        val delay = seconds.takeIf { it in LyricGesturePrefs.CLOCK_RESTORE_SECONDS_RANGE }
            ?: LyricGesturePrefs.DEFAULT_CLOCK_RESTORE_SECONDS
        if (clockRestoreSeconds == delay) return
        clockRestoreSeconds = delay
        scheduleClockRestore()
    }

    private fun scheduleClockRestore() {
        mainHandler.removeCallbacks(restoreLyrics)
        val start = clockShownAt ?: return
        // 从本次手动切到时钟起算，而不是从最近一次样式或偏好刷新起算。
        if (clockRestoreSeconds > 0) mainHandler.postAtTime(restoreLyrics, start + clockRestoreSeconds * 1000L)
    }

    // --- 隐藏期间的恢复通道 ---
    //
    // 歌词被临时隐藏后视图为 GONE，挂在它上面的手势监听收不到任何事件，
    // 因此必须在状态栏本身上观察触摸。接入方式是包装 touchView 上已有的
    // OnTouchListener 并原样转发：部分 ROM（HyperOS 等）的状态栏下拉手势依赖
    // 挂在该视图上的监听，直接 setOnTouchListener 会把它顶掉导致状态栏拉不下来。
    // 观察者自身从不消费事件，且只在隐藏期间安装。

    private fun ensureRestoreObserverInstalled(): Boolean {
        val current = readStatusBarTouchListener().getOrElse {
            YLog.error(TAG, "Cannot inspect status bar touch listener, lyric restore unavailable", it)
            return false
        }
        val observer = restoreTouchObserver ?: createRestoreObserver().also {
            restoreTouchObserver = it
        }
        if (current === observer) return true

        wrappedOriginalTouchListener = current
        touchView.setOnTouchListener(observer)
        YLog.info(TAG, "Lyric restore observer installed, wrapped=${current?.javaClass?.name}")
        return true
    }

    private fun uninstallRestoreObserver() {
        val observer = restoreTouchObserver ?: return
        val current = readStatusBarTouchListener().getOrNull()
        if (current === observer) {
            touchView.setOnTouchListener(wrappedOriginalTouchListener)
            // 仅在确认还原后清空：观察者若仍在链上，被包装的原监听不能丢
            wrappedOriginalTouchListener = null
            YLog.info(TAG, "Lyric restore observer uninstalled")
        }
    }

    private fun readStatusBarTouchListener(): Result<View.OnTouchListener?> = runCatching {
        val infoField = listenerInfoField
            ?: View::class.java.getDeclaredField("mListenerInfo")
                .apply { isAccessible = true }
                .also { listenerInfoField = it }
        val listenerInfo = infoField.get(touchView) ?: return@runCatching null
        val touchField = onTouchListenerField
            ?: listenerInfo.javaClass.getDeclaredField("mOnTouchListener")
                .apply { isAccessible = true }
                .also { onTouchListenerField = it }
        touchField.get(listenerInfo) as? View.OnTouchListener
    }

    private fun createRestoreObserver(): View.OnTouchListener {
        var tracking = false
        val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (canTapClock(e)) onClockTap()
                return true
            }
        })
        return View.OnTouchListener { view, event ->
            val wrapped = wrappedOriginalTouchListener
            if (!StatusBarTouchHooker.isInstalled) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) tracking = canTapClock(event)
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) tracking = false
                if (tracking) detector.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) tracking = false
            }
            wrapped?.onTouch(view, event) ?: false
        }
    }

    private fun previewTrackOrNull() = SystemUIMediaUtils.currentPlayingTrack(LyricViewController.activePackage)

    private var previewedTrack: SystemUIMediaUtils.PlayingTrackSnapshot? = null
    // 无词曲目的切歌和暂停不一定经过歌词源。只在预览仍可见时核对当前媒体会话。
    private val previewMediaListener = object : SystemUIMediaUtils.MediaControllerCallback {
        private fun invalidateIfChanged() {
            if (lyricView.isTrackPreviewVisible && previewTrackOrNull() != previewedTrack) {
                lyricView.clearTrackPreview()
                previewedTrack = null
            }
        }
        override fun onMediaChanged(controller: MediaController, metadata: MediaMetadata) = invalidateIfChanged()
        override fun onMediaCleared(controller: MediaController) = invalidateIfChanged()
        override fun onSessionDestroyed(controller: MediaController) = invalidateIfChanged()
        override fun onPlaybackStateChanged(controller: MediaController, state: PlaybackState?) = invalidateIfChanged()
    }

    /**
     * 时钟区域的命中区域：优先取时钟视图（隐藏歌词后它占据原歌词位置），
     * 时钟不可用时退回歌词视图最后布局的位置，保证始终有恢复出口。
     */
    private fun isTouchInClockArea(event: MotionEvent): Boolean {
        val clock = colorMonitorView?.takeIf { it.isShown } ?: ClockViewFinder.find(touchView)
        val target = clock?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
            ?: lyricView.takeIf { userShowClock && it.width > 0 && it.height > 0 } ?: return false
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val x = event.rawX - location[0]
        val y = event.rawY - location[1]
        return x >= 0 && x < target.width && y >= 0 && y < target.height
    }

    fun highlightView(idName: String?) {
        YLog.info(TAG, "Highlighting view id:$idName")

        lastHighlightView?.background = null
        if (idName.isNullOrBlank()) return

        val id = ResourceMapper.getIdByName(context, idName)
        statusBarView.findViewById<View>(id)?.let { view ->
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor("#FF3582FF".toColorInt())
                cornerRadius = 20.dp.toFloat()
            }
            lastHighlightView = view
        } ?: YLog.error(TAG, "Highlight target $idName not found")
    }

    private val lyricAttachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            YLog.info(TAG, "LyricView attached")
        }

        override fun onViewDetachedFromWindow(v: View) {
            YLog.info(TAG, "LyricView detached")
            if (!internalRemoveLyricViewFlag) {
                checkLyricViewExists()
            } else {
                YLog.info(TAG, "LyricView detached by internal flag")
            }
        }
    }

    private val statusBarAttachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {}
    }

    override fun onScreenOn() {
        lyricView.updateVisibility()
        lyricView.isSleepMode = false
    }

    override fun onScreenOff() {
        lyricView.updateVisibility()
        lyricView.isSleepMode = true
    }

    override fun onScreenUnlocked() {
        lyricView.updateVisibility()
        lyricView.isSleepMode = false
    }

    fun onDisableStateChanged(shouldHide: Boolean) {
        lyricView.isDisabledVisible = shouldHide
    }

    override fun equals(other: Any?): Boolean =
        (this === other) ||
                (other is StatusBarViewController && statusBarView == other.statusBarView)

    override fun hashCode(): Int = 31 * 17 + statusBarView.hashCode()

    data class SystemStatusBarColor(val color: Int, val darkIntensity: Float)
}
