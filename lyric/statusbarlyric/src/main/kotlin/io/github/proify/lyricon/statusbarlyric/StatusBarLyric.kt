/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.statusbarlyric

import android.animation.LayoutTransition
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.Handler
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.contains
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import io.github.proify.android.extensions.dp
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.lyric.model.interfaces.IRichLyricLine
import io.github.proify.lyricon.lyric.style.BasicStyle
import io.github.proify.lyricon.lyric.style.LogoStyle
import io.github.proify.lyricon.lyric.style.LyricStyle
import io.github.proify.lyricon.lyric.view.LayoutTransitionX
import io.github.proify.lyricon.lyric.view.LyricPlayerView
import io.github.proify.lyricon.lyric.view.isTitleLine
import io.github.proify.lyricon.statusbarlyric.StatusBarLyric.LyricType.NONE
import io.github.proify.lyricon.statusbarlyric.StatusBarLyric.LyricType.SONG
import io.github.proify.lyricon.statusbarlyric.StatusBarLyric.LyricType.TEXT
import io.github.proify.lyricon.statusbarlyric.logo.SuperLogo
import kotlin.math.abs
import kotlin.math.min

@SuppressLint("ViewConstructor")
class StatusBarLyric(
    context: Context,
    initialStyle: LyricStyle,
    linkedTextView: TextView?
) : LinearLayout(context) {

    companion object {
        const val VIEW_TAG: String = "lyricon:lyric_view"
        private const val TAG = "StatusBarLyric"
        private const val TRACK_PREVIEW_DURATION_MS = 3_000L

        /* ---- 触摸反馈参数 ---- */

        /** 按下时缩放到的比例 */
        private const val PRESS_DOWN_SCALE = 0.97f

        /** 长按时放大到的比例 */
        private const val LONG_PRESS_SCALE = 1.02f

        /** 按下/松手动画时长(ms) */
        private const val PRESS_DOWN_DURATION_MS = 90L
        private const val LONG_PRESS_INTENSIFY_MS = 140L
        private const val RELEASE_DURATION_MS = 170L

        /** 松手回弹阻尼(DecelerateInterpolator 系数,越大越快停下) */
        private const val RELEASE_BOUNCE = 1.5f

        /** 横向拖动时内容跟随手指的阻尼系数 */
        private const val DRAG_FOLLOW_DAMPING = 0.35f

        /** 滑动识别的"踢出"位移(dp)与动画时长(ms) */
        private const val SWIPE_KICK_DP = 22
        private const val SWIPE_KICK_MS = 70L
        private const val SWIPE_RETURN_MS = 190L
    }

    /**
     * 手势类型 (Gesture Type)
     *
     * 由 [gestureListener] 在识别到手势时回调,供上层(如 Xposed 控制器)映射为具体动作。
     */
    enum class GestureType {
        /** 手指向左滑动 */
        SWIPE_LEFT,

        /** 手指向右滑动 */
        SWIPE_RIGHT,

        /** 单击 */
        TAP,

        /** 长按 */
        LONG_PRESS
    }

    // --- 手势控制 ---

    /** 手势回调,在主线程派发,仅 [gestureEnabled] 为 true 时触发 */
    var gestureListener: ((GestureType) -> Unit)? = null

    /**
     * 是否启用手势识别。
     *
     * 关闭时回退到 [View] 默认触摸行为；上层控制器同时移除点击监听器，
     * 避免关闭手势后单击仍触发旧的控制面板行为。
     */
    var gestureEnabled: Boolean = true
        set(value) {
            field = value
            isClickable = value && enabledGestures.isNotEmpty()
        }

    /** Only gestures with a configured action participate in recognition and feedback. */
    var enabledGestures: Set<GestureType> = GestureType.entries.toSet()
        set(value) {
            field = value
            isClickable = gestureEnabled && value.isNotEmpty()
        }

    fun canHandleGesture(gesture: GestureType): Boolean =
        trackPreview == null && gestureEnabled && gesture in enabledGestures

    private var touchPassThrough = false

    /** Prevent a gesture returned to the system from being captured by this view again. */
    fun withTouchPassThrough(dispatch: () -> Unit) {
        val previous = touchPassThrough
        touchPassThrough = true
        try {
            dispatch()
        } finally {
            touchPassThrough = previous
        }
    }

    /**
     * 是否启用震动反馈(手势识别成功时触发)。
     * 由上层控制器按偏好配置,默认开启。
     */
    var hapticEnabled: Boolean = true

    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeThreshold: Float = (touchSlop * 2f).coerceAtLeast(24f)

    private var gestureDownX: Float = 0f
    private var gestureDownY: Float = 0f
    var gestureLongPressFired: Boolean = false
        private set

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (gestureLongPressFired) return true
                if (!canHandleGesture(GestureType.TAP)) return false
                performTapHapticFeedback()
                performClick()
                gestureListener?.invoke(GestureType.TAP)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!canHandleGesture(GestureType.LONG_PRESS)) return
                gestureLongPressFired = true
                // 长按:放大提示 + 触觉反馈(可关闭)
                intensifyPressFeedback()
                triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                gestureListener?.invoke(GestureType.LONG_PRESS)
            }
        }
    )

    val logoView: SuperLogo = SuperLogo(context).apply {
        this.linkedTextView = linkedTextView
    }

    val textView: SuperText = SuperText(context).apply {
        this.linkedTextView = linkedTextView
        eventListener = object : SuperText.EventListener {
            override fun enteringInterludeMode(duration: Long) {
                logoView.syncProgress(0, duration)
            }

            override fun exitInterludeMode() {
                logoView.clearProgress()
            }
        }
    }

    // --- 对外状态 ---

    var currentStatusColor: StatusColor = StatusColor()
        private set

    var isSleepMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            Log.d(TAG, "休眠模式：$value")
            if (value) {
                pendingSleepData = PendingData()
            } else {
                pendingSleepData?.let { seekTo(it.position) }
                pendingSleepData = null
            }
        }

    // --- 样式 / 播放状态 ---

    private var currentStyle: LyricStyle = initialStyle
    private var isPlaying: Boolean = false
    var keepLyricsOnPause: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!isPlaying && !value) textView.reset()
            refreshLyricTimeoutState()
        }
    private var isOplusCapsuleShowing: Boolean = false

    var onPlayingChanged: ((Boolean) -> Unit)? = null

    // 上一次 Logo gravity，用于避免重复重排
    private var lastLogoGravity: Int = -114

    // 休眠期间缓存的进度数据
    private var pendingSleepData: PendingData? = null

    // --- 歌词内容与超时状态 ---

    private var hasLyricContent: Boolean = false
    private var lyricTimedOut: Boolean = false
    private var currentLyric: String? = null

    // 主线程调度器
    private val mainHandler: Handler = Handler(context.mainLooper)

    // 预览不是播放数据：独立子视图、独立计时，不向 SuperText 写入 Song 或歌词。
    private var trackPreview: TextView? = null
    private val endTrackPreview = Runnable { clearTrackPreview() }

    /** 本控件当前显示的是曲目信息（不是歌词）。宿主可据此切换时钟，不必改播放状态。 */
    val isTrackPreviewVisible: Boolean get() = trackPreview != null && isVisible

    val canPreviewTrack: Boolean get() = !userHideLyric && !isDisabledVisible && !isSleepMode &&
            !isHideOnLockScreen() && ((!isPlaying && !keepLyricsOnPause) || !hasLyricContent)

    // 当前生效的超时 Runnable
    private var lyricTimeoutTask: Runnable? = null

    // 用户双击临时隐藏歌词（显示时钟），播放停止或再次双击时钟时复位
    var userHideLyric = false
        set(value) {
            if (field == value) return
            field = value
            if (value) clearTrackPreview()
            updateVisibility()
        }

    // 跟随系统隐藏状态栏内容
    var isDisabledVisible = false
        set(value) {
            field = value
            updateVisibility()

            //修复在歌词播放结束时，来回切换StatusBarLyric可见性，导致颜色异常透明问题
            val old = currentStatusColor
            setStatusBarColor(StatusColor())
            setStatusBarColor(old)
        }

    // --- 系统 / 辅助组件 ---

    private val keyguardManager: KeyguardManager by lazy {
        context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    }

    /**
     * 单次布局变更动画
     * 用于样式或尺寸突变时的过渡
     */
    private val singleLayoutTransition: LayoutTransition = LayoutTransitionX().apply {
        // 不向状态栏父级层次传播动画：灵动岛/胶囊拖动引发的父级布局
        // 会被传播动画放大成歌词与系统图标互相抽搐
        setAnimateParentHierarchy(false)
        addTransitionListener(object : LayoutTransition.TransitionListener {

            override fun startTransition(
                transition: LayoutTransition?, container: ViewGroup?,
                view: View?, transitionType: Int
            ) = Unit

            override fun endTransition(
                transition: LayoutTransition?, container: ViewGroup?,
                view: View?, transitionType: Int
            ) {
                disableTransitionType(LayoutTransition.CHANGING)
                layoutTransition = null
            }
        })
    }

    private val singleVisibilityLayoutTransition: LayoutTransition = LayoutTransitionX().apply {
        setAnimateParentHierarchy(false)
        setDuration(500)
        addTransitionListener(object : LayoutTransition.TransitionListener {

            override fun startTransition(
                transition: LayoutTransition?, container: ViewGroup?,
                view: View?, transitionType: Int
            ) = Unit

            override fun endTransition(
                transition: LayoutTransition?, container: ViewGroup?,
                view: View?, transitionType: Int
            ) {
                disableTransitionType(LayoutTransition.CHANGING)
                layoutTransition = null
            }
        })
    }

    // TextView 子视图结构变化监听，用于刷新可见性
    private val textHierarchyChangeListener = object : OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View?, child: View?) = updateVisibility()
        override fun onChildViewRemoved(parent: View?, child: View?) = updateVisibility()
    }

    // 歌词变化监听，用于重置超时逻辑
    private val lyricCountChangeListener =
        object : LyricPlayerView.LyricCountChangeListener {

            override fun onLyricTextChanged(old: String, new: String) {
                currentLyric = new
                refreshLyricTimeoutState()
            }

            override fun onLyricChanged(
                news: List<IRichLyricLine>,
                removes: List<IRichLyricLine>
            ) {
                currentLyric = news.lastOrNull()?.text
                refreshLyricTimeoutState()
            }
        }

    init {
        tag = VIEW_TAG
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        layoutTransition = null

        addView(
            textView,
            LayoutParams(0, LayoutParams.WRAP_CONTENT)
                .apply {
                    weight = 1f
                }
        )

        updateLogoLocation()
        applyInitialStyle(initialStyle)

        textView.setOnHierarchyChangeListener(textHierarchyChangeListener)
        textView.lyricCountChangeListeners += lyricCountChangeListener
    }

    // --- 公开 API ---

    /**
     * 在时钟位置预览三秒元数据。宿主在主线程确认当前曲目正在播放且没有歌词后调用；
     * 不需要设置播放状态。再次调用替换内容并重新计时，空白标题等同于清除。
     */
    fun showTrackPreview(title: String, artist: String?) {
        if (title.isBlank() || !canPreviewTrack) {
            clearTrackPreview()
            return
        }
        val label = trackPreview ?: TextView(context).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            trackPreview = this
            this@StatusBarLyric.layoutTransition = null
            textView.isVisible = false
            logoView.forceHide = true
            this@StatusBarLyric.addView(this)
        }
        label.text = if (artist.isNullOrBlank()) title.trim() else "${title.trim()} - ${artist.trim()}"
        applyTrackPreviewStyle(label)
        mainHandler.removeCallbacks(endTrackPreview)
        mainHandler.postDelayed(endTrackPreview, TRACK_PREVIEW_DURATION_MS)
        updateVisibility()
    }

    /** 仅清除预览；宿主在切换媒体源、销毁控制器时也可在主线程调用。 */
    fun clearTrackPreview() {
        val label = trackPreview ?: return
        mainHandler.removeCallbacks(endTrackPreview)
        trackPreview = null
        removeView(label)
        textView.isVisible = true
        logoView.forceHide = false
        updateVisibility()
    }

    override fun onDetachedFromWindow() {
        clearTrackPreview()
        super.onDetachedFromWindow()
    }

    private fun applyTrackPreviewStyle(label: TextView) {
        // SuperText 已经解析好系统/自定义字体、字号和亮暗主题配色，复用主行的结果。
        val look = textView.getStyle().primary
        label.typeface = look.typeface
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, look.size)
        label.setTextColor(look.color.firstOrNull() ?: currentStatusColor.firstColor())
        label.paint.shader = if (look.color.size > 1) LinearGradient(
            0f, 0f, label.paint.measureText(label.text.toString()).coerceAtLeast(1f), 0f,
            look.color, null, Shader.TileMode.CLAMP
        ) else null
        label.setPadding(textView.paddingLeft, textView.paddingTop, textView.paddingRight, textView.paddingBottom)
        label.layoutParams = LayoutParams(textView.layoutParams as LayoutParams)
    }

    fun updateStyle(style: LyricStyle) {
        if (trackPreview == null) triggerSingleTransition()
        currentStyle = style
        logoView.applyStyle(style)
        updateLogoLocation()
        textView.applyStyle(style)
        updateLayoutConfig(style)
        trackPreview?.let(::applyTrackPreviewStyle)

        refreshLyricTimeoutState()
        requestLayout()
    }

    fun setStatusBarColor(color: StatusColor) {
        currentStatusColor = color
        logoView.setStatusBarColor(color)
        textView.setStatusBarColor(color)
        trackPreview?.let(::applyTrackPreviewStyle)
    }

    fun setHdrHighlightRatio(ratio: Float) {
        textView.hdrHighlightRatio = ratio
        logoView.hdrHighlightRatio = ratio
    }

    private var lastPlaying: Boolean? = null
    private var lastSong: Song? = null
    private var lastText: String? = null
    private var lyricType = NONE

    fun setPlaying(playing: Boolean) {
        if (!playing) clearTrackPreview()
        if (lastPlaying == playing) return
        Log.d(TAG, "setPlaying: $playing")

        lastPlaying = playing
        isPlaying = playing
        textView.setPlaybackPaused(!playing)
        onPlayingChanged?.invoke(playing)

        if (!playing) {
            if (!keepLyricsOnPause) textView.reset()
        } else if (!keepLyricsOnPause) {
            when (lyricType) {
                NONE -> Unit
                SONG -> setSong(lastSong)
                TEXT -> setText(lastText)
            }
        }

        refreshLyricTimeoutState()
        updateVisibility()
    }

    fun isHideOnLockScreen() =
        currentStyle.basicStyle.hideOnLockScreen && keyguardManager.isKeyguardLocked

    val enableEnterAnim get() = currentStyle.packageStyle.text.enableEnterAnim
    private var lastDisabledVisible: Boolean = false
    fun updateVisibility() {
        val allowed = !isDisabledVisible && !userHideLyric && !isHideOnLockScreen()
        if (trackPreview != null) {
            isVisible = allowed
            return // 独立于歌词内容、歌词超时和播放状态，不走歌词入场动画。
        }
        val shouldShow = allowed && (isPlaying || keepLyricsOnPause)
                && textView.shouldShow() && !lyricTimedOut

        if (shouldShow == isVisible) {
            return
        }

        if (enableEnterAnim && shouldShow && !lastDisabledVisible) {
            isVisible = shouldShow
            postDelayed({
                if (trackPreview == null && isVisible) {
                    triggerSingleVisibilityLayoutTransition()
                    logoView.forceHide = false
                }
            }, 0)
        } else {
            isVisible = shouldShow
            logoView.forceHide = enableEnterAnim && !shouldShow && !isDisabledVisible
        }

        lastDisabledVisible = isDisabledVisible
    }

    fun setSong(song: Song?) {
        clearTrackPreview()
        lyricType = SONG
        lastSong = song
        // 歌曲开头的合成标题不是歌词；同一 Song 可在恢复播放时再次送到这里。
        hasLyricContent = song?.lyrics?.any { !it.isTitleLine() } == true
        textView.song = song
        refreshLyricTimeoutState()
    }

    fun setText(text: String?) {
        clearTrackPreview()
        lyricType = TEXT
        lastText = text

        textView.text = text
        hasLyricContent = !text.isNullOrBlank()
        refreshLyricTimeoutState()
    }

    fun seekTo(position: Long) {
        if (isSleepMode) {
            pendingSleepData?.position = position
            return
        }

        textView.seekTo(position)
        refreshLyricTimeoutState()
    }

    fun setPosition(position: Long) {
        if (isSleepMode) {
            pendingSleepData?.position = position
            return
        }

        textView.setPosition(position)
    }

    fun updateDisplayTranslation(
        displayTranslation: Boolean = textView.isDisplayTranslation,
        displayRoma: Boolean = textView.isDisplayRoma
    ) {
        textView.updateDisplayTranslation(displayTranslation, displayRoma)
    }

    fun setOplusCapsuleVisibility(visible: Boolean) {
        // 同状态重复调用不应重新武装过渡动画，否则胶囊/灵动岛拖动期间会反复触发布局动画
        if (isOplusCapsuleShowing == visible) return
        isOplusCapsuleShowing = visible
        triggerSingleTransition()
        updateWidthInternal(currentStyle)
        logoView.isOplusCapsuleShowing = visible
    }

    // --- 手势识别与触摸反馈 ---

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (touchPassThrough || trackPreview != null) return false
        return super.dispatchTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!gestureEnabled || enabledGestures.isEmpty()) {
            // 手势关闭时不做手势识别，按普通 View 行为派发触摸事件。
            return super.onTouchEvent(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureDownX = event.x
                gestureDownY = event.y
                gestureLongPressFired = false
                gestureDetector.setIsLongpressEnabled(canHandleGesture(GestureType.LONG_PRESS))
                startPressFeedback()
            }

            MotionEvent.ACTION_MOVE -> {
                // 横向拖动时内容跟随手指(阻尼),滑动感更强
                val dx = event.x - gestureDownX
                val swipe = if (dx < 0) GestureType.SWIPE_LEFT else GestureType.SWIPE_RIGHT
                translationX = if (canHandleGesture(swipe)) dx * DRAG_FOLLOW_DAMPING else 0f
            }

            MotionEvent.ACTION_UP -> {
                val dx = event.x - gestureDownX
                val dy = event.y - gestureDownY

                // 手动滑动判定:不依赖 Fling 速度,慢速横向拖拽同样生效;
                // 长按已触发时不再判定滑动,避免一次手势同时触发两个动作
                if (!gestureLongPressFired && abs(dx) > swipeThreshold && abs(dx) > abs(dy) * 1.5f) {
                    val swipe = if (dx < 0) GestureType.SWIPE_LEFT else GestureType.SWIPE_RIGHT
                    if (canHandleGesture(swipe)) {
                        playSwipeFeedback(dx)
                        triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        gestureListener?.invoke(swipe)
                    } else {
                        releasePressFeedback()
                    }
                } else {
                    releasePressFeedback()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                releasePressFeedback()
            }
        }

        return gestureDetector.onTouchEvent(event)
    }

    /**
     * 按下反馈:轻微按压缩放
     */
    private fun startPressFeedback() {
        if (width > 0 && height > 0) {
            pivotX = width / 2f
            pivotY = height / 2f
        }

        animate()
            .scaleX(PRESS_DOWN_SCALE).scaleY(PRESS_DOWN_SCALE)
            .setDuration(PRESS_DOWN_DURATION_MS)
            .setInterpolator(AccelerateInterpolator())
            .start()
    }

    /**
     * 长按反馈:轻微放大提示
     */
    private fun intensifyPressFeedback() {
        animate()
            .scaleX(LONG_PRESS_SCALE).scaleY(LONG_PRESS_SCALE)
            .setDuration(LONG_PRESS_INTENSIFY_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * 松手/取消反馈:缩放与位移回弹
     */
    private fun releasePressFeedback() {
        animate()
            .scaleX(1f).scaleY(1f).translationX(0f)
            .setDuration(RELEASE_DURATION_MS)
            .setInterpolator(DecelerateInterpolator(RELEASE_BOUNCE))
            .start()
    }

    /**
     * 滑动反馈:向滑动方向"踢"一下再回弹
     *
     * @param dx 滑动结束时的横向位移(带符号)
     */
    private fun playSwipeFeedback(dx: Float) {
        val direction = if (dx < 0) -1f else 1f
        val kick = SWIPE_KICK_DP.dp * direction

        animate()
            .scaleX(1f).scaleY(1f).translationX(kick)
            .setDuration(SWIPE_KICK_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                animate().translationX(0f)
                    .setDuration(SWIPE_RETURN_MS)
                    .setInterpolator(DecelerateInterpolator(RELEASE_BOUNCE))
                    .start()
            }
            .start()
    }

    /** 时钟与歌词共用单击反馈；歌词隐藏时，由可见的状态栏视图发出反馈。 */
    fun performTapHapticFeedback(target: View = this) = triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP, target)

    private fun triggerHaptic(feedbackConstant: Int, target: View = this) {
        if (hapticEnabled) target.performHapticFeedback(feedbackConstant)
    }

    // --- 内部逻辑 ---

    private fun applyInitialStyle(style: LyricStyle) {
        currentStyle = style
        logoView.applyStyle(style)
        textView.applyStyle(style)
        updateLayoutConfig(style)
    }

    private fun updateLogoLocation() {
        val logoStyle = currentStyle.packageStyle.logo
        val gravity = logoStyle.gravity

        if (gravity == lastLogoGravity) return; lastLogoGravity = gravity

        if (contains(logoView)) removeView(logoView)
        val textIndex = indexOfChild(textView).coerceAtLeast(0)

        when (gravity) {
            LogoStyle.GRAVITY_START -> addView(logoView, textIndex)
            LogoStyle.GRAVITY_END -> addView(logoView, textIndex + 1)
            else -> addView(logoView, textIndex)
        }
    }

    private fun updateLayoutConfig(style: LyricStyle) {
        val basic = style.basicStyle
        val margins = basic.margins
        val paddings = basic.paddings

        ensureOuterLayoutParams().apply {
            width = calculateContainerWidth(basic)
            leftMargin = margins.left.dp
            topMargin = margins.top.dp
            rightMargin = margins.right.dp
            bottomMargin = margins.bottom.dp
        }
        updateTextViewWidthMode()

        updatePadding(
            paddings.left.dp,
            paddings.top.dp,
            paddings.right.dp,
            paddings.bottom.dp
        )
    }

    private fun updateWidthInternal(style: LyricStyle) {
        val width = calculateContainerWidth(style.basicStyle)
        val lp = ensureOuterLayoutParams()
        lp.width = width
        requestLayout()
        Log.d(
            TAG,
            "updateWidthInternal: requested=$width lpWidth=${lp.width} " +
                    "lpClass=${lp.javaClass.name} measured=${measuredWidth} " +
                    "parent=${parent?.javaClass?.name} parentWidth=${(parent as? View)?.width}"
        )
    }

    private fun calculateContainerWidth(basicStyle: BasicStyle): Int {
        val isLandScape = isLandScape()
        val requested = basicStyle.getAutoWidth(isLandScape, isOplusCapsuleShowing).dp
        val screenWidth = resources.displayMetrics.widthPixels
        return if (screenWidth > 0 && requested > 0) {
            min(requested, screenWidth)
        } else {
            requested
        }
    }

    private fun updateTextViewWidthMode() {
        val lp = (textView.layoutParams as? LayoutParams)
            ?: LayoutParams(0, LayoutParams.WRAP_CONTENT)
        lp.width = 0
        lp.weight = 1f
        textView.layoutParams = lp
    }

    private fun ensureOuterLayoutParams(): ViewGroup.MarginLayoutParams {
        val current = layoutParams
        val lp = when (current) {
            is ViewGroup.MarginLayoutParams -> current
            // 与 upstream 一致：首次创建 LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
            null -> LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.MATCH_PARENT
            )

            else -> ViewGroup.MarginLayoutParams(current)
        }
        if (current !== lp) layoutParams = lp
        return lp
    }

    private fun triggerSingleTransition() {
        singleLayoutTransition.enableTransitionType(LayoutTransition.CHANGING)
        layoutTransition = singleLayoutTransition
    }

    private fun triggerSingleVisibilityLayoutTransition() {
        singleVisibilityLayoutTransition.enableTransitionType(LayoutTransition.CHANGING)
        layoutTransition = singleVisibilityLayoutTransition
    }

    private fun refreshLyricTimeoutState() {
        resetLyricTimeout()

        if (!isPlaying && keepLyricsOnPause) {
            updateVisibility()
            return
        }

        val basicStyleConfig = currentStyle.basicStyle

        val noLyricTimeoutSec = basicStyleConfig.noLyricHideTimeout
        val noUpdateTimeoutSec = basicStyleConfig.noUpdateHideTimeout
        val keywordTimeoutSec = basicStyleConfig.keywordHideTimeout

        val shouldHideWhenNoLyric = noLyricTimeoutSec > 0
        val shouldHideWhenNoUpdate = noUpdateTimeoutSec > 0
        val shouldHideWhenKeywordMatched = keywordTimeoutSec > 0

        val timeoutSec = when {
            shouldHideWhenNoLyric && !hasLyricContent -> noLyricTimeoutSec

            hasLyricContent -> {
                val keywordMatched =
                    shouldHideWhenKeywordMatched && !currentLyric.isNullOrEmpty() &&
                            basicStyleConfig.keywordsHidePattern.orEmpty()
                                .any { it.containsMatchIn(currentLyric.orEmpty()) }

                when {
                    keywordMatched -> keywordTimeoutSec
                    shouldHideWhenNoUpdate -> noUpdateTimeoutSec
                    else -> -1
                }
            }

            else -> -1
        }

        if (timeoutSec > 0) {
            val timeoutRunnable = Runnable {
                lyricTimedOut = true
                updateVisibility()
            }
            lyricTimeoutTask = timeoutRunnable
            mainHandler.postDelayed(timeoutRunnable, timeoutSec * 1000L)
        }

        updateVisibility()
    }

    private fun resetLyricTimeout() {
        lyricTimedOut = false
        lyricTimeoutTask?.let { mainHandler.removeCallbacks(it) }
        lyricTimeoutTask = null
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        updateWidthInternal(currentStyle)
    }

    private fun isLandScape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private class PendingData(var position: Long = 0)

    private enum class LyricType {
        NONE, SONG, TEXT
    }
}
