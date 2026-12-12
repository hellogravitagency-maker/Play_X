package com.playx.player.jam.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.playx.player.jam.domain.JamPlaybackPort

/**
 * Wraps the active [Player] inside `PlaybackService` while a GX Jam session is running.
 *
 * All playback commands from Compose UI, `GestureEngine`, system notification, headset buttons,
 * PiP, and `MediaController` are intercepted and forwarded as Jam session requests (`REQ_*`).
 * The sync engine applies authoritative state directly on the underlying `ExoPlayer` via
 * [Media3JamPlaybackPort], keeping `audioSessionId` and `AudioDspController` undisturbed.
 */
@OptIn(UnstableApi::class)
class JamForwardingPlayer(
    wrappedPlayer: Player,
    private val onPlayRequested: () -> Unit,
    private val onPauseRequested: () -> Unit,
    private val onSeekRequested: (Long) -> Unit,
    private val onRateRequested: (Float) -> Unit
) : ForwardingPlayer(wrappedPlayer) {

    @Volatile
    var interceptCommands: Boolean = true

    override fun play() {
        if (interceptCommands) {
            onPlayRequested()
        } else {
            super.play()
        }
    }

    override fun pause() {
        if (interceptCommands) {
            onPauseRequested()
        } else {
            super.pause()
        }
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (interceptCommands) {
            if (playWhenReady) onPlayRequested() else onPauseRequested()
        } else {
            super.setPlayWhenReady(playWhenReady)
        }
    }

    override fun seekTo(positionMs: Long) {
        if (interceptCommands) {
            onSeekRequested(positionMs.coerceAtLeast(0L))
        } else {
            super.seekTo(positionMs)
        }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (interceptCommands) {
            onSeekRequested(positionMs.coerceAtLeast(0L))
        } else {
            super.seekTo(mediaItemIndex, positionMs)
        }
    }

    override fun seekBack() {
        if (interceptCommands) {
            onSeekRequested((currentPosition - seekBackIncrement).coerceAtLeast(0L))
        } else {
            super.seekBack()
        }
    }

    override fun seekForward() {
        if (interceptCommands) {
            val dur = duration.takeIf { it > 0L } ?: Long.MAX_VALUE
            onSeekRequested((currentPosition + seekForwardIncrement).coerceAtMost(dur))
        } else {
            super.seekForward()
        }
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (interceptCommands) {
            onRateRequested(playbackParameters.speed)
        } else {
            super.setPlaybackParameters(playbackParameters)
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (interceptCommands) {
            onRateRequested(speed)
        } else {
            super.setPlaybackSpeed(speed)
        }
    }
}

/**
 * Direct adapter from `SessionEngine` to the underlying `ExoPlayer` (bypasses [JamForwardingPlayer]).
 * Must be called on the player's application looper (main thread).
 */
class Media3JamPlaybackPort(
    private val playerProvider: () -> Player?
) : JamPlaybackPort {
    override val hasAttachedPlayer: Boolean
        get() = playerProvider() != null

    override val isPlaying: Boolean
        get() = playerProvider()?.playWhenReady == true

    override val currentPositionMs: Long
        get() = playerProvider()?.currentPosition?.coerceAtLeast(0L) ?: 0L

    override val durationMs: Long
        get() = playerProvider()?.duration?.coerceAtLeast(0L) ?: 0L

    override val playbackSpeed: Float
        get() = playerProvider()?.playbackParameters?.speed ?: 1.0f

    override fun applyPlay() {
        playerProvider()?.playWhenReady = true
    }

    override fun applyPause() {
        playerProvider()?.playWhenReady = false
    }

    override fun applySeek(positionMs: Long) {
        playerProvider()?.seekTo(positionMs.coerceAtLeast(0L))
    }

    override fun applyPlaybackSpeed(speed: Float) {
        val p = playerProvider() ?: return
        val clamped = speed.coerceIn(0.25f, 4.0f)
        if (kotlin.math.abs(p.playbackParameters.speed - clamped) > 0.002f) {
            p.playbackParameters = PlaybackParameters(clamped)
        }
    }
}
