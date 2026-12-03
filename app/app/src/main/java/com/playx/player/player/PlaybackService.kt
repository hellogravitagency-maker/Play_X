package com.playx.player.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.playx.player.R
import com.playx.player.jam.net.JamSessionCoordinator
import com.playx.player.jam.player.JamForwardingPlayer
import com.playx.player.jam.player.Media3JamPlaybackPort
import com.playx.player.model.DecoderMode
import com.playx.player.model.StereoMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real-time 16-bit PCM processor implementing MX Player `stereo_mode` (Stereo, Mono fold, Reverse L/R).
 */
@OptIn(UnstableApi::class)
class StereoModeAudioProcessor : BaseAudioProcessor() {
    @Volatile
    var mode: StereoMode = StereoMode.STEREO

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount == 2) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        val currentMode = mode
        if (currentMode == StereoMode.STEREO) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val inOrd = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        out.order(ByteOrder.LITTLE_ENDIAN)
        while (inOrd.remaining() >= 4) {
            val l = inOrd.short.toInt()
            val r = inOrd.short.toInt()
            when (currentMode) {
                StereoMode.MONO -> {
                    val m = ((l + r) / 2).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    out.putShort(m)
                    out.putShort(m)
                }
                StereoMode.REVERSE_STEREO -> {
                    out.putShort(r.toShort())
                    out.putShort(l.toShort())
                }
                StereoMode.STEREO -> {
                    out.putShort(l.toShort())
                    out.putShort(r.toShort())
                }
            }
        }
        while (inOrd.hasRemaining()) {
            out.put(inOrd.get())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}

/**
 * Media3 MediaSessionService enabling background audio playback and system media notification controls.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    companion object {
        const val ACTION_LOCAL_BIND = "com.playx.player.action.LOCAL_BIND"
    }

    inner class LocalBinder : Binder() {
        fun getService(): PlaybackService = this@PlaybackService
    }

    private val binder = LocalBinder()
    private var mediaSession: MediaSession? = null
    private var underlyingExoPlayer: ExoPlayer? = null
    private var jamForwardingPlayer: JamForwardingPlayer? = null
    @Volatile
    private var jamWatchingCount: Int? = null
    private var currentDecoderMode: DecoderMode = DecoderMode.HW
    private val stereoProcessor = StereoModeAudioProcessor()
    private var configuredUserAgent: String = "GXPlayer/2.0 (Android)"

    val jamCoordinator: JamSessionCoordinator by lazy {
        JamSessionCoordinator(applicationContext).apply {
            val reqs = buildSessionRequests()
            attachPlaybackHooks(
                port = Media3JamPlaybackPort { underlyingExoPlayer },
                onNotificationCountChanged = { count -> updateJamNotificationCount(count) },
                onSessionEnded = { detachJamWrapper() }
            )
            // Keep request lambdas wired via attachJamWrapper when session activates
            val _unused = reqs
        }
    }

    val exoPlayer: ExoPlayer?
        get() = underlyingExoPlayer

    val sessionPlayer: Player?
        get() = jamForwardingPlayer ?: underlyingExoPlayer

    fun attachJamWrapper(): Player? {
        val exo = underlyingExoPlayer ?: return null
        if (jamForwardingPlayer == null) {
            val reqs = jamCoordinator.buildSessionRequests()
            jamForwardingPlayer = JamForwardingPlayer(
                wrappedPlayer = exo,
                onPlayRequested = reqs.onPlay,
                onPauseRequested = reqs.onPause,
                onSeekRequested = reqs.onSeek,
                onRateRequested = reqs.onRate
            )
        }
        jamForwardingPlayer?.let { wrapper ->
            if (mediaSession?.player !== wrapper) {
                mediaSession?.setPlayer(wrapper)
            }
        }
        return sessionPlayer
    }

    fun detachJamWrapper() {
        jamWatchingCount = null
        val exo = underlyingExoPlayer
        jamForwardingPlayer = null
        if (exo != null && mediaSession?.player !== exo) {
            mediaSession?.setPlayer(exo)
        }
        mediaSession?.let { onUpdateNotification(it, false) }
    }

    fun updateJamNotificationCount(watchingCount: Int?) {
        jamWatchingCount = watchingCount
        mediaSession?.let { session ->
            onUpdateNotification(session, session.player.playWhenReady)
        }
    }

    fun setStereoMode(mode: StereoMode) {
        stereoProcessor.mode = mode
    }

    fun setHttpUserAgent(userAgent: String) {
        if (userAgent.isNotBlank()) {
            configuredUserAgent = userAgent
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensurePlaybackNotificationChannel()
        val notificationProvider = object : DefaultMediaNotificationProvider(
            this,
            { DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID },
            DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
            R.string.playback_channel_name
        ) {
            override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence {
                val base: CharSequence? = super.getNotificationContentTitle(metadata)
                return base?.takeIf { it.isNotBlank() } ?: getString(R.string.app_name)
            }

            override fun getNotificationContentText(metadata: MediaMetadata): CharSequence {
                val jamCount = jamWatchingCount
                if (jamCount != null) {
                    return "GX Jam · $jamCount watching"
                }
                val base: CharSequence? = super.getNotificationContentText(metadata)
                return base?.takeIf { it.isNotBlank() } ?: getString(R.string.app_name)
            }
        }
        setMediaNotificationProvider(notificationProvider)
        initSession(currentDecoderMode)
    }

    private fun ensurePlaybackNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
            getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.playback_channel_description)
        }
        nm.createNotificationChannel(channel)
    }

    fun ensurePlayer(decoderMode: DecoderMode): ExoPlayer {
        val existing = exoPlayer
        if (existing != null && currentDecoderMode == decoderMode) {
            return existing
        }
        val wasPlaying = existing?.playWhenReady == true
        val item = existing?.currentMediaItem
        val pos = existing?.currentPosition ?: 0L
        val speed = existing?.playbackParameters
        val hadJamWrapper = jamForwardingPlayer != null

        mediaSession?.run {
            release()
        }
        underlyingExoPlayer?.release()
        underlyingExoPlayer = null
        jamForwardingPlayer = null

        currentDecoderMode = decoderMode
        val player = initSession(decoderMode)
        if (item != null) {
            player.setMediaItem(item)
            player.prepare()
            if (pos > 0L) player.seekTo(pos)
            if (speed != null) player.playbackParameters = speed
            player.playWhenReady = wasPlaying
        }
        if (hadJamWrapper) {
            attachJamWrapper()
        }
        return player
    }

    private fun initSession(mode: DecoderMode): ExoPlayer {
        val extMode = when (mode) {
            DecoderMode.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            DecoderMode.HW, DecoderMode.HW_PLUS -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            DecoderMode.SW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(stereoProcessor))
                    .build()
            }
        }.setExtensionRendererMode(extMode)

        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(configuredUserAgent)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .build()
        underlyingExoPlayer = player
        mediaSession = MediaSession.Builder(this, player).build()
        return player
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action == ACTION_LOCAL_BIND) {
            return binder
        }
        return super.onBind(intent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null && !player.playWhenReady) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        jamForwardingPlayer = null
        mediaSession?.run {
            release()
            mediaSession = null
        }
        underlyingExoPlayer?.release()
        underlyingExoPlayer = null
        super.onDestroy()
    }
}
