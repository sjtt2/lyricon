package io.github.proify.lyricon.xposed.systemui.lyric.media

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.util.Log
import io.github.proify.lyricon.central.LocalLyricPlayer
import io.github.proify.lyricon.common.Constants
import io.github.proify.lyricon.provider.ProviderInfo
import io.github.proify.lyricon.xposed.systemui.util.SystemUIMediaUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Consumes lyricInfo from the original player session. Never creates a second MediaSession. */
internal class MediaSessionLyrics(
    dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
) : SystemUIMediaUtils.MediaControllerCallback {
    private data class Track(
        val raw: String, val id: String?, val title: String?, val artist: String?, val duration: Long
    )
    private data class Snapshot(val track: Track?, val playback: PlaybackState?)
    private data class Session(val latest: MutableStateFlow<Snapshot>, val job: Job)

    // Android callbacks own this map on main. Conflate updates before parsing; never retain artwork.
    private val sessions = mutableMapOf<MediaSession.Token, Session>()
    private val worker = CoroutineScope(SupervisorJob() + dispatcher)
    private var nextId = 0L

    override fun onMediaChanged(controller: MediaController, metadata: MediaMetadata) {
        val raw = metadata.getString("lyricInfo")
        if (raw.isNullOrEmpty()) return onMediaCleared(controller)
        val track = Track(
            raw, metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
            metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
            metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        )
        val token = controller.sessionToken
        val session = sessions[token]
        if (session != null && session.job.isActive) {
            // Metadata and playback have separate callbacks. Only seed playback from the controller
            // on first registration; a metadata republish must not undo a play, pause or seek.
            session.latest.value = session.latest.value.copy(track = track)
            return
        }
        val latest = MutableStateFlow(Snapshot(track, controller.playbackState))
        // Distinct tokens of the same player may overlap during a handover. Never release the new one
        // when the old callback is removed. Do not trust a provider/package name supplied in the JSON.
        val info = ProviderInfo(
            providerPackageName = Constants.APP_PACKAGE_NAME,
            playerPackageName = controller.packageName ?: return,
            processName = "media-session:${++nextId}"
        )
        sessions[token] = Session(latest, collectSession(info, latest))
    }

    private fun collectSession(info: ProviderInfo, latest: MutableStateFlow<Snapshot>) = worker.launch {
        var player: LocalLyricPlayer? = null
        var lastTrack: Track? = null
        try {
            latest.collect { (track, playback) ->
                if (track != lastTrack) {
                    val song = track?.let {
                        BridgeLyricParser.parse(it.raw, it.id, it.title, it.artist, it.duration)
                    }
                    ensureActive()
                    if (latest.value.track != track) return@collect
                    lastTrack = track // Cache negative results too: state/cover updates are not new lyrics.
                    if (song == null) {
                        player?.clearSong()
                    } else {
                        val target = player ?: LocalLyricPlayer(info).also { player = it }
                        target.setSong(song)
                    }
                }
                player?.setPlayback(playback)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MediaSessionLyrics", "Could not process session for ${info.playerPackageName}", e)
        } finally {
            player?.close()
        }
    }

    override fun onPlaybackStateChanged(controller: MediaController, state: PlaybackState?) {
        val latest = sessions[controller.sessionToken]?.latest ?: return
        latest.value = latest.value.copy(playback = state)
    }

    override fun onMediaCleared(controller: MediaController) {
        // The same token can publish empty metadata between tracks. Drop stale lyrics, not the
        // provider identity or its last playback state; either can still be needed by the next song.
        val latest = sessions[controller.sessionToken]?.latest ?: return
        latest.value = latest.value.copy(track = null)
    }

    override fun onSessionDestroyed(controller: MediaController) {
        sessions.remove(controller.sessionToken)?.job?.cancel()
    }
}
