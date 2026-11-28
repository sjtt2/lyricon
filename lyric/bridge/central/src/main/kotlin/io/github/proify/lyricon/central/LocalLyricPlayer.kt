package io.github.proify.lyricon.central

import android.media.session.PlaybackState
import io.github.proify.lyricon.central.internal.binding.PlayerCommandStub
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.ProviderInfo

/** An in-process source uses the same active-player selection and screen-aware clock as plugins. */
class LocalLyricPlayer(private val info: ProviderInfo) : AutoCloseable {
    private val player = PlayerCommandStub(info, CentralRuntime.activePlayers)

    data class ActiveLyrics(val playerPackage: String, val hasWords: Boolean, val hasTranslation: Boolean)

    companion object {
        /** Current in-process lyrics selected by central, including a retained paused song. */
        @JvmStatic fun activeLyrics(): ActiveLyrics? = CentralRuntime.activePlayers.activeLocalLyrics()
    }

    /** A source without a song must not claim playback, or it would block a playing provider. */
    @Volatile
    private var hasSong = false

    fun setSong(song: Song) {
        val normalized = song.normalize()
        val lines = normalized.lyrics
        if (lines.isNullOrEmpty()) return clearSong()
        val lyrics = ActiveLyrics(
            info.playerPackageName,
            hasWords = lines.any { !it.words.isNullOrEmpty() },
            hasTranslation = lines.any { !it.translation.isNullOrBlank() },
        )
        hasSong = true
        player.publishSong(normalized, lyrics)
        player.setDisplayTranslation(lyrics.hasTranslation)
    }

    /**
     * The player is still the same source, but this track has no usable lyrics (or lyrics have not
     * been published yet). Keeping the session registered avoids a provider reset, which would
     * rebuild the status-bar view and lose the logo until the style is applied again.
     */
    fun clearSong() {
        if (!hasSong) return
        hasSong = false
        player.publishSong(null)
        player.setDisplayTranslation(false)
        player.setPlaybackState(false)
    }

    fun setPlayback(state: PlaybackState?) {
        if (!hasSong) {
            player.setPlaybackState(false)
            return
        }
        if (state?.state == PlaybackState.STATE_PLAYING) {
            player.setPlaybackState2(state)
        } else {
            // No ticks while paused/buffering; a seek must still move the retained lyric.
            player.setPlaybackState(false)
            if (state != null && state.position >= 0) player.seekTo(state.position)
        }
    }

    override fun close() {
        hasSong = false
        player.setPlaybackState(false)
        player.publishSong(null)
        player.close()
    }
}
