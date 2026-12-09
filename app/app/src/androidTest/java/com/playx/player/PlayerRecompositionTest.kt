package com.playx.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playx.player.model.ABLoopState
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.PlayerSettings
import com.playx.player.ui.screens.LocalPlayerRecompositionProbe
import com.playx.player.ui.screens.PlayerRecompositionProbe
import com.playx.player.ui.screens.PlayerScreen
import com.playx.player.ui.theme.PlayXTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class PlayerRecompositionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class CountingProbe : PlayerRecompositionProbe {
        val root = AtomicInteger(0)
        val hudTransport = AtomicInteger(0)
        val subtitle = AtomicInteger(0)
        val upNext = AtomicInteger(0)
        val timelineSection = AtomicInteger(0)
        val elapsedLabel = AtomicInteger(0)
        val scrubber = AtomicInteger(0)
        val remainingLabel = AtomicInteger(0)

        override fun onPlayerScreenRoot() { root.incrementAndGet() }
        override fun onHudTransportRow() { hudTransport.incrementAndGet() }
        override fun onSubtitleOverlay() { subtitle.incrementAndGet() }
        override fun onUpNextOverlay() { upNext.incrementAndGet() }
        override fun onTimelineSection() { timelineSection.incrementAndGet() }
        override fun onElapsedTimeLabel() { elapsedLabel.incrementAndGet() }
        override fun onScrubber() { scrubber.incrementAndGet() }
        override fun onRemainingTimeLabel() { remainingLabel.incrementAndGet() }

        fun reset() {
            root.set(0)
            hudTransport.set(0)
            subtitle.set(0)
            upNext.set(0)
            timelineSection.set(0)
            elapsedLabel.set(0)
            scrubber.set(0)
            remainingLabel.set(0)
        }
    }

    @Test
    fun positionTick100msRecomposesOnlyScrubberAndTimeLabelsWhenShowingRemaining() {
        runTickRecompositionAssertion(showRemainingTime = true)
    }

    @Test
    fun positionTick100msRecomposesOnlyScrubberAndElapsedLabelWhenShowingDuration() {
        runTickRecompositionAssertion(showRemainingTime = false)
    }

    private fun runTickRecompositionAssertion(showRemainingTime: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        lateinit var player: ExoPlayer
        composeRule.runOnUiThread {
            player = ExoPlayer.Builder(context).build()
        }
        val positionState = mutableLongStateOf(1_000L)
        val durationState = mutableLongStateOf(120_000L)
        val subtitleState = androidx.compose.runtime.mutableStateOf<String?>(null)
        val probe = CountingProbe()
        val settings = PlayerSettings(
            showRemainingTime = showRemainingTime,
            ambientGlowEnabled = false,
            autoHideDelayMs = 60_000
        )

        try {
            composeRule.setContent {
                PlayXTheme {
                    CompositionLocalProvider(LocalPlayerRecompositionProbe provides probe) {
                        PlayerScreen(
                            player = player,
                            title = "Benchmark Video",
                            isPlaying = false,
                            positionState = positionState,
                            durationState = durationState,
                            playbackSpeed = 1.0f,
                            decoderMode = DecoderMode.AUTO,
                            aspectMode = AspectMode.FIT,
                            settings = settings,
                            brightnessNormalized = 0.5f,
                            volumePercent = 80,
                            activeSubtitleText = null,
                            activeSubtitleState = subtitleState,
                            abLoop = ABLoopState(),
                            sleepTimerRemainingSec = null,
                            videoRotationDeg = 0,
                            mirrorHorizontal = false,
                            backgroundPlayEnabled = false,
                            isInPipMode = false,
                            hasNext = true,
                            hasPrev = true,
                            nextTitle = "Next Episode",
                            onBack = {},
                            onTogglePlayPause = {},
                            onSeekTo = {},
                            onSeekBy = {},
                            onStepFrame = {},
                            onChangeSpeed = {},
                            onCycleDecoder = {},
                            onCycleAspect = {},
                            onBrightnessChange = {},
                            onVolumePercentChange = {},
                            onJumpSubtitleCue = {},
                            onSubtitleBottomPaddingChange = {},
                            onToggleRemainingTime = {},
                            onEnterPip = {},
                            onCaptureSnapshot = {},
                            onToggleBackgroundPlay = {},
                            onOpenAudioSheet = {},
                            onOpenSubtitleSheet = {},
                            onOpenToolsSheet = {},
                            onPrevVideo = {},
                            onNextVideo = {}
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            probe.reset()

            // Simulate 10 consecutive 100ms playback position updates (1.0s -> 2.0s).
            val ticks = 10
            for (i in 1..ticks) {
                composeRule.runOnUiThread {
                    positionState.longValue = 1_000L + i * 100L
                }
                composeRule.waitForIdle()
            }

            assertEquals("PlayerScreen root must NOT recompose on 100ms ticks", 0, probe.root.get())
            assertEquals("HUD transport row must NOT recompose on 100ms ticks", 0, probe.hudTransport.get())
            assertEquals("Subtitle overlay must NOT recompose on 100ms ticks", 0, probe.subtitle.get())
            assertEquals("Up-Next overlay must NOT recompose outside final 10s", 0, probe.upNext.get())
            assertEquals("Timeline container must NOT recompose on 100ms ticks", 0, probe.timelineSection.get())

            assertEquals("Elapsed time label must recompose per tick", ticks, probe.elapsedLabel.get())
            assertEquals("Scrubber must recompose per tick", ticks, probe.scrubber.get())
            val expectedRemaining = if (showRemainingTime) ticks else 0
            assertEquals(
                "Remaining/duration label recomposition count mismatch",
                expectedRemaining,
                probe.remainingLabel.get()
            )

            composeRule.onNodeWithText("00:02").assertExists()
            if (showRemainingTime) {
                composeRule.onNodeWithText("-01:58").assertExists()
            } else {
                composeRule.onNodeWithText("02:00").assertExists()
            }
        } finally {
            composeRule.runOnUiThread {
                player.release()
            }
        }
    }
}
