package com.harbor.tv.player

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.media3.common.Player

/** Lets the TV's voice assistant and other system media controls reach the player. */
internal class PlayerMediaSession(context: Context, private val player: Player, callback: MediaSession.Callback) {
    private val session = MediaSession(context, "Harbor").apply { setCallback(callback) }

    /** Off while Harbor is in the background, so nothing can start it playing unseen. */
    fun setActive(active: Boolean) {
        session.isActive = active
    }

    fun update(title: String, canSkipNext: Boolean) {
        val state = when {
            player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            player.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            player.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            (if (canSkipNext) PlaybackState.ACTION_SKIP_TO_NEXT else 0L)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(state, player.currentPosition, if (player.isPlaying) player.playbackParameters.speed else 0f)
                .build(),
        )
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, player.duration)
                .build(),
        )
    }

    fun release() = session.release()
}
