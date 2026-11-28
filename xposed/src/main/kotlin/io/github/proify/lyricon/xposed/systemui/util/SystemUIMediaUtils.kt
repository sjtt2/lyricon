/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("unused")

package io.github.proify.lyricon.xposed.systemui.util

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.proify.lyricon.xposed.systemui.util.SystemUIMediaUtils.updateCallbackRegistrations
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 *  **系统级媒体监听工具类**
 *
 * 该类通过 [MediaSessionManager] 实现对系统活动媒体会话的全局监听。
 *
 * @author Tomakino
 * @since 2026-04-13
 */
object SystemUIMediaUtils {

    /** 日志标识 */
    private const val TAG: String = "SystemUIMediaHooker"

    /**
     * 活跃会话容器
     * 使用 [ConcurrentHashMap] 存储 [MediaSession.Token] 与对应包装器的映射，确保多线程环境下会话管理的原子性。
     */
    private val activeSessions: ConcurrentHashMap<MediaSession.Token, ControllerWrapper> =
        ConcurrentHashMap<MediaSession.Token, ControllerWrapper>()

    // 保留系统提供的会话优先级；activeSessions 的遍历顺序不代表当前播放器。
    @Volatile
    private var activeSessionOrder: Set<MediaSession.Token> = emptySet()

    /** * 外部监听器集合
     * 使用 [CopyOnWriteArraySet] 存储回调，支持在遍历过程中进行并发修改（注册/注销）。
     */
    private val listeners: CopyOnWriteArraySet<MediaControllerCallback> =
        CopyOnWriteArraySet<MediaControllerCallback>()

    /** 系统媒体会话管理器引用 */
    private var mediaSessionManager: MediaSessionManager? = null

    /** True only after the system accepted the listener and returned the initial session list. */
    var isMonitoring = false
        private set

    /** 确保回调在主线程分发的 Handler 实例 */
    private val mainHandler: Handler = Handler(Looper.getMainLooper())

    /**
     * 会话状态变更监听器
     * 当系统内有新的媒体会话启动或现有会话关闭时，触发 [updateCallbackRegistrations]。
     */
    private val sessionListener: MediaSessionManager.OnActiveSessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers: List<MediaController>? ->
            updateCallbackRegistrations(controllers)
        }

    /**
     * 初始化工具类
     * @param context 建议传入 ApplicationContext 以防止内存泄漏。
     */
    fun init(context: Context) {
        if (mediaSessionManager != null) return

        val appContext: Context = context.applicationContext
        val manager: MediaSessionManager? =
            appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        mediaSessionManager = manager

        try {
            manager?.let {
                // 注册系统活跃会话变更回调
                it.addOnActiveSessionsChangedListener(sessionListener, null, mainHandler)
                // 执行初次全量会话同步
                updateCallbackRegistrations(it.getActiveSessions(null))
                isMonitoring = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize SystemUIMediaHooker", e)
        }
    }

    /**
     * 同步并更新当前所有媒体控制器的回调注册状态
     *  @param controllers 当前系统中最新的活跃控制器列表
     */
    private fun updateCallbackRegistrations(controllers: List<MediaController>?) {
        // 提取最新 Token 集合用于比对差集
        val newTokens: Set<MediaSession.Token> =
            controllers?.mapTo(LinkedHashSet()) { it.sessionToken } ?: emptySet()
        activeSessionOrder = newTokens

        // 1. 移除并销毁已失效的会话
        val iterator = activeSessions.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!newTokens.contains(entry.key)) {
                iterator.remove()
                entry.value.release()
                listeners.forEach { it.onSessionDestroyed(entry.value.controller) }
            }
        }

        // 2. 注册新增的会话
        controllers?.forEach { controller: MediaController ->
            val token: MediaSession.Token = controller.sessionToken
            if (!activeSessions.containsKey(token)) {
                val wrapper = ControllerWrapper(controller)
                wrapper.register()
                activeSessions[token] = wrapper
                // 立即派发当前已存在的状态
                dispatchInitialState(controller)
            }
        }
    }

    /**
     * 针对新识别的控制器，派发其当前的元数据和播放状态
     * * @param controller 目标媒体控制器
     */
    private fun dispatchInitialState(controller: MediaController) {
        val metadata: MediaMetadata? = controller.metadata
        val state: PlaybackState? = controller.playbackState
        listeners.forEach { listener ->
            metadata?.let { listener.onMediaChanged(controller, it) }
            listener.onPlaybackStateChanged(controller, state)
        }
    }

    /**
     * 媒体控制器包装器类
     * 封装了对 [MediaController.Callback] 的内部实现，负责管理特定会话的生命周期。
     *  @property controller 原始媒体控制器实例
     */
    private class ControllerWrapper(internal val controller: MediaController) {

        /** 所属应用包名 */
        val packageName: String = controller.packageName ?: "unknown"

        /**
         * 媒体状态变化回调实现
         * 拦截并转发元数据、播放状态及销毁事件至全局监听器。
         */
        private val callback: MediaController.Callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (activeSessions[controller.sessionToken] !== this@ControllerWrapper) return
                listeners.forEach {
                    if (metadata == null) it.onMediaCleared(controller) else it.onMediaChanged(controller, metadata)
                }
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (activeSessions[controller.sessionToken] !== this@ControllerWrapper) return
                listeners.forEach { it.onPlaybackStateChanged(controller, state) }
            }

            override fun onSessionDestroyed() {
                if (activeSessions.remove(controller.sessionToken, this@ControllerWrapper)) {
                    release()
                    listeners.forEach { it.onSessionDestroyed(controller) }
                }
            }
        }

        /**
         * 向系统注册回调
         */
        fun register() {
            try {
                controller.registerCallback(callback, mainHandler)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register callback for $packageName", e)
            }
        }

        /**
         * 解绑回调，释放资源
         */
        fun release() {
            try {
                controller.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to unregister callback for $packageName", e)
            }
        }
    }

    /**
     * 注册自定义媒体回调
     * @return 如果注册成功返回 true
     */
    fun registerListener(l: MediaControllerCallback): Boolean = listeners.add(l)

    /**
     * 注销自定义媒体回调
     * @return 如果注销成功返回 true
     */
    fun unregisterListener(l: MediaControllerCallback): Boolean = listeners.remove(l)

    /**
     * 获取指定包名对应的活跃媒体控制器。
     *
     * 用于"状态栏歌词控制窗口"等场景，向当前播放器下发播放/暂停、上一首/下一首、跳转进度等指令。
     *
     * @param packageName 目标播放器应用包名，传 null 时返回最近注册的控制器
     * @return 匹配到的 [MediaController]，未找到时返回 null
     */
    fun getController(packageName: String? = null): MediaController? {
        if (activeSessions.isEmpty()) return null
        val target = packageName?.takeIf { it.isNotBlank() }
        if (target != null) {
            return activeSessions.values.firstOrNull { it.packageName == target }?.controller
        }
        // 返回最近通过 callback 注册的控制器作为兜底
        return activeSessions.values.lastOrNull()?.controller
    }

    /** 可按值比较的预览快照；不持有控制器、完整元数据或封面。 */
    data class PlayingTrackSnapshot(
        val sessionToken: MediaSession.Token,
        val packageName: String,
        val mediaId: String?,
        val title: String,
        val artist: String?
    )

    /**
     * 点击或收到媒体事件时重新读取，不使用上次的歌曲，也不要求会话曾发布歌词。
     * [preferredPackage] 仅在正在播放的会话之间打破平局，其余按系统优先级选择。
     * 未初始化、没有在播会话或所选曲目没有有效标题时均返回 null。
     */
    fun currentPlayingTrack(preferredPackage: String? = null): PlayingTrackSnapshot? {
        val session = selectPlayingSession(
            activeSessionOrder.asSequence().mapNotNull(activeSessions::get), preferredPackage,
            packageName = { it.packageName }, playbackState = { it.controller.playbackState?.state }
        ) ?: return null
        val controller = session.controller
        val metadata = controller.metadata ?: return null
        val title = metadata.trackTitle() ?: return null
        val token = controller.sessionToken
        // 状态和元数据是不同的 Binder 读取，返回前排除期间已经暂停或销毁的会话。
        if (activeSessions[token] !== session || controller.playbackState?.state != PlaybackState.STATE_PLAYING) {
            return null
        }
        return PlayingTrackSnapshot(
            sessionToken = token,
            packageName = session.packageName,
            mediaId = metadata.nonBlankText(MediaMetadata.METADATA_KEY_MEDIA_ID),
            title = title,
            artist = metadata.nonBlankText(MediaMetadata.METADATA_KEY_ARTIST)
        )
    }

    /**
     * 媒体控制器事件回调接口
     */
    interface MediaControllerCallback {
        /** 当歌曲信息（标题、艺人、封面等）更新时触发 */
        fun onMediaChanged(controller: MediaController, metadata: MediaMetadata)

        /** The session is still alive but its metadata (including any lyrics) was cleared. */
        fun onMediaCleared(controller: MediaController) {}

        /** 当播放状态（播放/暂停/进度）变更或被清除时触发，默认空实现 */
        fun onPlaybackStateChanged(controller: MediaController, state: PlaybackState?) {}

        /** 当该媒体会话被系统彻底关闭时触发 */
        fun onSessionDestroyed(controller: MediaController){}
    }
}

/** 输入按系统会话优先级排列。找到可用兜底后，只需再查询目标包的播放状态。 */
internal inline fun <T : Any> selectPlayingSession(
    sessions: Sequence<T>, preferredPackage: String?, packageName: (T) -> String,
    playbackState: (T) -> Int?
): T? {
    var fallback: T? = null
    for (session in sessions) {
        val matches = preferredPackage.isNullOrBlank() || packageName(session) == preferredPackage
        if (!matches && fallback != null) continue
        if (playbackState(session) != PlaybackState.STATE_PLAYING) continue
        if (matches) return session
        fallback = session
    }
    return fallback
}