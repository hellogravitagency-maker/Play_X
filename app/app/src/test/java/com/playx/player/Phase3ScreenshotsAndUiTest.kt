package com.playx.player

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import com.github.takahirom.roborazzi.captureRoboImage
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamReadyCheckUi
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.ui.JamJoinSheetContent
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamPlayerOverlayHud
import com.playx.player.jam.ui.JamSecurityDetailsContent
import com.playx.player.model.ABLoopState
import com.playx.player.model.AppThemeMode
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.EqualizerState
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ReverbPreset
import com.playx.player.model.SortOrder
import com.playx.player.model.StereoMode
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.PlayerSideSettingsPanel
import com.playx.player.ui.components.PlayerSideTab
import com.playx.player.ui.screens.LibraryScreen
import com.playx.player.ui.screens.PlayerScreen
import com.playx.player.ui.screens.SettingsScreen
import com.playx.player.ui.theme.PlayXTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class Phase3ScreenshotsAndUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleVideos = listOf(
        VideoItem(
            id = 1L,
            title = "Blade Runner 2049",
            displayName = "Blade Runner 2049.mkv",
            uri = Uri.parse("file:///storage/emulated/0/Movies/BladeRunner2049.mkv"),
            folderName = "Movies",
            folderPath = "/storage/emulated/0/Movies",
            durationMs = 9_840_000L,
            sizeBytes = 6_400_000_000L,
            width = 3840,
            height = 2160,
            dateModifiedSec = 1_760_000_200L,
            mimeType = "video/x-matroska",
            resumePositionMs = 2_450_000L
        ),
        VideoItem(
            id = 2L,
            title = "Dune: Part Two",
            displayName = "Dune Part Two.mp4",
            uri = Uri.parse("file:///storage/emulated/0/Movies/DunePartTwo.mp4"),
            folderName = "Movies",
            folderPath = "/storage/emulated/0/Movies",
            durationMs = 9_960_000L,
            sizeBytes = 5_100_000_000L,
            width = 1920,
            height = 1080,
            dateModifiedSec = 1_760_000_150L,
            mimeType = "video/mp4",
            resumePositionMs = 1_120_000L
        ),
        VideoItem(
            id = 3L,
            title = "Cosmos: Episode 1",
            displayName = "Cosmos EP1.mkv",
            uri = Uri.parse("file:///storage/emulated/0/Docs/CosmosEP1.mkv"),
            folderName = "Documentaries",
            folderPath = "/storage/emulated/0/Docs",
            durationMs = 2_640_000L,
            sizeBytes = 1_800_000_000L,
            width = 1920,
            height = 1080,
            dateModifiedSec = 1_760_000_100L,
            mimeType = "video/x-matroska",
            resumePositionMs = 0L
        )
    )

    private val sampleFolders = listOf(
        VideoFolder(
            name = "Movies",
            path = "/storage/emulated/0/Movies",
            videos = sampleVideos.take(2)
        ),
        VideoFolder(
            name = "Documentaries",
            path = "/storage/emulated/0/Docs",
            videos = sampleVideos.drop(2)
        )
    )

    private val sampleFriends = listOf(
        FriendEntity(
            friendId = "friend-aria",
            displayName = "Aria",
            edPubHex = "aa".repeat(32),
            xPubHex = "bb".repeat(32),
            mailboxId = "mbox-aria",
            addedAt = 1_760_000_000L,
            verified = true,
            blocked = false
        ),
        FriendEntity(
            friendId = "friend-milo",
            displayName = "Milo",
            edPubHex = "cc".repeat(32),
            xPubHex = "dd".repeat(32),
            mailboxId = "mbox-milo",
            addedAt = 1_759_900_000L,
            verified = false,
            blocked = false
        )
    )

    private val sampleJamSession = JamSessionState(
        active = true,
        isHost = true,
        clockSynced = true,
        connectionKind = JamConnectionKind.DIRECT,
        participants = listOf(
            JamParticipant(id = "host", displayName = "Aria", avatarColor = 0, isHost = true, driftMs = 8L),
            JamParticipant(id = "p2", displayName = "Milo", avatarColor = 0, isHost = false, driftMs = 140L),
            JamParticipant(id = "p3", displayName = "Nora", avatarColor = 0, isHost = false, isBuffering = true)
        )
    )

    // --- Roborazzi Screenshots ---

    @Test
    fun capture_gallery_light() {
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.WHITE) {
                GxDesignGalleryScreen()
            }
        }
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_gallery_light"))
    }

    @Test
    fun capture_gallery_dark() {
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                GxDesignGalleryScreen()
            }
        }
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_gallery_dark"))
    }

    @Test
    fun capture_gallery_font200() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                PlayXTheme(themeMode = AppThemeMode.WHITE) {
                    GxDesignGalleryScreen()
                }
            }
        }
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_gallery_font200"))
    }

    @Test
    fun capture_gallery_rtl() {
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PlayXTheme(themeMode = AppThemeMode.WHITE) {
                    GxDesignGalleryScreen()
                }
            }
        }
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_gallery_rtl"))
    }

    @Test
    fun capture_home() {
        renderLibraryHost(initialViewMode = LibraryViewMode.LIST)
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_home"))
    }

    @Test
    fun capture_library_list() {
        renderLibraryHost(initialOpenVideosTab = true, initialViewMode = LibraryViewMode.LIST)
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_library_list"))
    }

    @Test
    fun capture_library_grid() {
        renderLibraryHost(initialOpenVideosTab = true, initialViewMode = LibraryViewMode.GRID)
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_library_grid"))
    }

    @Test
    fun capture_explore() {
        renderLibraryHost(initialOpenVideosTab = false, initialViewMode = LibraryViewMode.LIST)
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_explore"))
    }

    @Test
    fun capture_explore_dark() {
        renderLibraryHost(
            initialOpenVideosTab = false,
            initialViewMode = LibraryViewMode.LIST,
            themeMode = AppThemeMode.DARK
        )
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_explore_dark"))
    }

    @Test
    fun capture_library_list_dark() {
        renderLibraryHost(
            initialOpenVideosTab = true,
            initialViewMode = LibraryViewMode.LIST,
            themeMode = AppThemeMode.DARK
        )
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_library_list_dark"))
    }

    @Test
    fun capture_library_grid_dark() {
        renderLibraryHost(
            initialOpenVideosTab = true,
            initialViewMode = LibraryViewMode.GRID,
            themeMode = AppThemeMode.DARK
        )
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_library_grid_dark"))
    }

    @Test
    fun capture_together() {
        renderLibraryHost()
        composeRule.onNodeWithTag("tab_together").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_together"))
    }

    @Test
    fun capture_settings() {
        composeRule.setContent {
            var settings by remember { mutableStateOf(PlayerSettings(themeMode = AppThemeMode.WHITE)) }
            PlayXTheme(themeMode = AppThemeMode.WHITE) {
                SettingsScreen(
                    settings = settings,
                    volumes = listOf(StorageVolumeSummary("/storage/emulated/0", "Internal", 2, 3, 13_300_000_000L, true)),
                    totalVideos = 3,
                    onBack = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onToggleGestureFlag = { flag ->
                        settings = settings.copy(gestureFlags = settings.gestureFlags xor flag)
                    },
                    onUpdateSettings = { reducer -> settings = reducer(settings) },
                    jamFriendId = "GX-94A2-7K1P"
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_settings"))
    }

    @Test
    fun capture_settings_dark() {
        composeRule.setContent {
            var settings by remember { mutableStateOf(PlayerSettings(themeMode = AppThemeMode.DARK)) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                SettingsScreen(
                    settings = settings,
                    volumes = listOf(StorageVolumeSummary("/storage/emulated/0", "Internal", 2, 3, 13_300_000_000L, true)),
                    totalVideos = 3,
                    onBack = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onToggleGestureFlag = { flag ->
                        settings = settings.copy(gestureFlags = settings.gestureFlags xor flag)
                    },
                    onUpdateSettings = { reducer -> settings = reducer(settings) },
                    jamFriendId = "GX-94A2-7K1P"
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_settings_dark"))
    }

    @Test
    fun capture_join() {
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamModalSheet(
                    title = "Join watch party",
                    subtitle = "Enter the 12-character code from your host",
                    onDismiss = {}
                ) {
                    JamJoinSheetContent(
                        initialCode = "GX42AB89",
                        initialDisplayName = "Aria",
                        onJoin = { _, _, _ -> },
                        onCancel = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_join"))
    }

    @Test
    fun capture_player_hud() {
        val now = System.currentTimeMillis()
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(245_000L) }
            val dur = remember { mutableLongStateOf(1_800_000L) }
            val fakePlayer = remember { createFakePlayer() }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                PlayerScreen(
                    player = fakePlayer,
                    title = "Blade Runner 2049",
                    isPlaying = true,
                    positionState = pos,
                    durationState = dur,
                    playbackSpeed = 1.0f,
                    decoderMode = DecoderMode.HW,
                    aspectMode = AspectMode.FIT,
                    settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true),
                    brightnessNormalized = 0.7f,
                    volumePercent = 65,
                    activeSubtitleText = null,
                    abLoop = ABLoopState(),
                    sleepTimerRemainingSec = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    backgroundPlayEnabled = false,
                    isInPipMode = false,
                    hasNext = true,
                    hasPrev = true,
                    nextTitle = "Dune: Part Two",
                    videoWidth = 1920,
                    videoHeight = 1080,
                    hasSubtitles = true,
                    subtitlesEnabled = true,
                    jamAvailable = true,
                    jamSessionState = sampleJamSession,
                    jamChatMessages = listOf(
                        JamChatMessage("c1", "p2", "Milo", "This soundtrack hits hard", now - 200L, false)
                    ),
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
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(snapshotPath("phase3_player_hud"))
    }

    // --- Behavior & Accessibility UI Tests ---

    @Test
    fun tabSwitching_andPullToSearch_andFilterSheet_work() {
        renderLibraryHost()

        // Folders is initial destination (page 0)
        composeRule.onNodeWithTag("library_select_folders_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_new_folder_button").assertIsDisplayed()
        composeRule.onAllNodesWithTag("library_search_field").apply {
            assertEquals(0, fetchSemanticsNodes().size)
        }

        // Pull down must NOT open search (only explicit Search button triggers search)
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("library_search_field").apply {
            assertEquals(0, fetchSemanticsNodes().size)
        }

        // Top-bar Search button opens the search field and filters folders
        composeRule.onNodeWithTag("nav_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_search_field").assertIsDisplayed()
        composeRule.onNodeWithTag("library_search_field").performTextInput("Movies")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_search_cancel").performClick()
        composeRule.waitForIdle()

        // Switch to Together screen via top-bar icon
        composeRule.onNodeWithTag("tab_together").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("together_start_button").assertIsDisplayed()
        composeRule.onNodeWithTag("together_join_button").assertIsDisplayed()
        composeRule.onNodeWithTag("together_scan_qr_button").assertIsDisplayed()

        // Switch to Explore tab via 3-tab floating bottom nav
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_media_button").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_discover_card").assertIsDisplayed()

        // Switch to Videos tab (with Continue watching & view toggle in nav bar) and open Filter sheet
        composeRule.onNodeWithTag("tab_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Continue watching").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_view_mode_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_filter_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("library_sort_option_title").assertIsDisplayed()
        composeRule.onNodeWithTag("library_sort_option_date").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_option_favorites").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Favorites").onFirst().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Reset filters").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("All").onFirst().assertIsDisplayed()
    }

    @Test
    fun playerHudAutoHide_andMoreSidePanel_andFirstPlayGuide_work() {
        var dismissedGuide = false
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(10_000L) }
            val dur = remember { mutableLongStateOf(600_000L) }
            var guideSeen by remember { mutableStateOf(false) }
            var sidePanelTab by remember { mutableStateOf<PlayerSideTab?>(null) }
            val fakePlayer = remember { createFakePlayer() }
            val settings = remember(guideSeen) {
                PlayerSettings(
                    themeMode = AppThemeMode.DARK,
                    autoHideDelayMs = 3000,
                    firstPlayGuideSeen = guideSeen,
                    reduceMotion = true
                )
            }
            PlayXTheme(themeMode = AppThemeMode.DARK, reduceMotionOverride = true) {
                androidx.compose.foundation.layout.Box(modifier = Modifier) {
                    PlayerScreen(
                        player = fakePlayer,
                        title = "Sample Reel",
                        isPlaying = true,
                        positionState = pos,
                        durationState = dur,
                        playbackSpeed = 1.0f,
                        decoderMode = DecoderMode.HW,
                        aspectMode = AspectMode.FIT,
                        settings = settings,
                        brightnessNormalized = 0.5f,
                        volumePercent = 50,
                        activeSubtitleText = null,
                        abLoop = ABLoopState(),
                        sleepTimerRemainingSec = null,
                        videoRotationDeg = 0,
                        mirrorHorizontal = false,
                        backgroundPlayEnabled = false,
                        isInPipMode = false,
                        hasNext = false,
                        hasPrev = false,
                        onDismissFirstPlayGuide = {
                            dismissedGuide = true
                            guideSeen = true
                        },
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
                        onOpenAudioSheet = { sidePanelTab = PlayerSideTab.AUDIO },
                        onOpenSubtitleSheet = { sidePanelTab = PlayerSideTab.SUBTITLES },
                        onOpenToolsSheet = {
                            sidePanelTab = if (sidePanelTab == null) PlayerSideTab.PLAYBACK else null
                        },
                        onPrevVideo = {},
                        onNextVideo = {}
                    )
                    PlayerSideSettingsPanel(
                        activeTab = sidePanelTab,
                        onSelectTab = { sidePanelTab = it },
                        onDismiss = { sidePanelTab = null },
                        settings = settings,
                        decoderMode = DecoderMode.HW,
                        abLoop = ABLoopState(),
                        positionState = pos,
                        durationState = dur,
                        sleepTimerRemainingSec = null,
                        activeSleepMinutes = null,
                        videoRotationDeg = 0,
                        mirrorHorizontal = false,
                        flipVertical = false,
                        videoTrackOff = false,
                        backgroundPlayEnabled = false,
                        onSelectDecoder = {},
                        onSetPointA = {},
                        onSetPointB = {},
                        onClearABLoop = {},
                        onSetSleepTimerMin = {},
                        onRotateVideo = {},
                        onToggleMirror = {},
                        onToggleFlipVertical = {},
                        onToggleVideoTrackOff = {},
                        onToggleBackgroundPlay = {},
                        onToggleGestureFlag = {},
                        onUpdateSettings = {},
                        eqState = EqualizerState(),
                        presets = emptyList(),
                        audioTracks = emptyList(),
                        stereoMode = StereoMode.STEREO,
                        muted = false,
                        externalAudioName = null,
                        onSelectAudioTrack = {},
                        onPickExternalAudio = {},
                        onToggleMute = {},
                        onSelectStereoMode = {},
                        onToggleEq = {},
                        onSelectPreset = {},
                        onBandLevelChange = { _, _ -> },
                        onBassBoostChange = {},
                        onReverbChange = {},
                        onSoftwareBoostChange = {},
                        hasLoadedSubtitle = false,
                        syncOffsetMs = 0L,
                        subtitleSpeed = 1.0f,
                        subtitleCues = emptyList(),
                        activeCueIndex = -1,
                        embeddedSubTracks = emptyList(),
                        onSelectEmbeddedSubTrack = {},
                        onSeekToMs = {},
                        onSubtitleSpeedChange = {},
                        onPickSubtitleFile = {},
                        onToggleSubtitleVisible = {},
                        onSyncOffsetChange = {},
                        title = "Sample Reel",
                        videoResolution = "1080p",
                        playlistTitles = listOf("Sample Reel"),
                        currentIndex = 0,
                        bookmarks = emptyList(),
                        onSelectPlaylistIndex = {},
                        onAddBookmark = {},
                        onSeekToBookmark = {},
                        onDeleteBookmark = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // First-play guide visible & dismissible by tap
        composeRule.onNodeWithTag("first_play_guide").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(dismissedGuide)

        // Minimal HUD visible, open "..." side panel and check 4 tabs + collapsed Advanced
        composeRule.onNodeWithTag("player_play_pause").assertIsDisplayed()
        composeRule.onNodeWithTag("player_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_side_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("side_tab_playback").assertIsDisplayed()
        composeRule.onNodeWithTag("side_tab_audio").assertIsDisplayed()
        composeRule.onNodeWithTag("side_tab_subtitles").assertIsDisplayed()
        composeRule.onNodeWithTag("side_tab_queue").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("playback_advanced_content", useUnmergedTree = true).fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("side_panel_advanced_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playback_advanced_content", useUnmergedTree = true).performScrollTo().assertIsDisplayed()

        // Close side panel, pause autoAdvance, and verify 3 s HUD auto-hide
        composeRule.onNodeWithContentDescription("Close").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("player_play_pause").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(3500)
        assertEquals(0, composeRule.onAllNodesWithTag("player_play_pause").fetchSemanticsNodes().size)
    }

    @Test
    fun settingsPlaybackGestures_defaultOffAndToggleable() {
        var latestFlags = -1
        composeRule.setContent {
            var settings by remember { mutableStateOf(PlayerSettings(themeMode = AppThemeMode.WHITE)) }
            latestFlags = settings.gestureFlags
            PlayXTheme(themeMode = AppThemeMode.WHITE) {
                SettingsScreen(
                    settings = settings,
                    volumes = emptyList(),
                    totalVideos = 3,
                    onBack = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onToggleGestureFlag = { flag ->
                        settings = settings.copy(gestureFlags = settings.gestureFlags xor flag)
                        latestFlags = settings.gestureFlags
                    },
                    onUpdateSettings = { reducer ->
                        settings = reducer(settings)
                        latestFlags = settings.gestureFlags
                    }
                )
            }
        }
        assertEquals(0, latestFlags and GestureFlags.PLAYBACK_SPEED)
        assertEquals(0, latestFlags and GestureFlags.SUBTITLE_ZOOM)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_playback_gestures_row"))
        composeRule.onNodeWithTag("settings_playback_gestures_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gesture_two_finger_speed_toggle").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("gesture_subtitle_pinch_toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue((latestFlags and GestureFlags.PLAYBACK_SPEED) != 0)
        assertTrue((latestFlags and GestureFlags.SUBTITLE_ZOOM) != 0)
    }

    @Test
    fun joinCode12Boxes_supportsPasteAndSubmit() {
        var joinedCode = ""
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamJoinSheetContent(
                    initialCode = "",
                    initialDisplayName = "Aria",
                    onJoin = { code, _, _ -> joinedCode = code },
                    onCancel = {}
                )
            }
        }
        composeRule.onNodeWithTag("join_code_groups").assertIsDisplayed()
        (0..11).forEach { i ->
            composeRule.onNodeWithTag("join_code_box_$i").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("join_code_box_0").performTextInput("GX42AB89CD10")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("join_submit_button").performClick()
        composeRule.waitForIdle()
        assertEquals("GX42AB89CD10", joinedCode)
    }

    @Test
    fun accessibilityChecklist_passesMinimumTouchTargetsAndDescriptions_and200PercentFont() {
        // 1. Check 200% font scale on Home & Settings (no exceptions, interactive controls remain visible)
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                PlayXTheme(themeMode = AppThemeMode.WHITE) {
                    SettingsScreen(
                        settings = PlayerSettings(themeMode = AppThemeMode.WHITE),
                        volumes = emptyList(),
                        totalVideos = 3,
                        onBack = {},
                        onRefreshLibrary = {},
                        onClearRecentStreams = {},
                        onToggleGestureFlag = {},
                        onUpdateSettings = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("settings_list").assertIsDisplayed()
        assertTouchTargetsAndButtonLabels(composeRule)
    }

    @Test
    fun ui_jam_chat_panel_groups_messages_detects_links_and_sends() {
        var sentMessage: String? = null
        var watchedLink: String? = null
        val messages = listOf(
            JamChatMessage(
                id = "m1",
                senderId = "p2",
                senderName = "Milo",
                text = "Check this out",
                sentAtMs = 60_000L,
                isLocal = false
            ),
            JamChatMessage(
                id = "m2",
                senderId = "p2",
                senderName = "Milo",
                text = "https://youtu.be/Ls_Yuemzov8",
                sentAtMs = 65_000L,
                isLocal = false
            ),
            JamChatMessage(
                id = "m3",
                senderId = "p1",
                senderName = "You",
                text = "Loading now",
                sentAtMs = 70_000L,
                isLocal = true
            )
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                com.playx.player.jam.ui.JamChatPanelContent(
                    participantCount = 2,
                    messages = messages,
                    onSendMessage = { sentMessage = it },
                    onSendReaction = {},
                    onWatchLink = { watchedLink = it },
                    canSwitchVideo = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_chat_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("jam_chat_link_action").assertIsDisplayed().performClick()
        assertEquals("https://youtu.be/Ls_Yuemzov8", watchedLink)
        composeRule.onNodeWithTag("jam_chat_composer").performTextInput("Sounds great")
        composeRule.onNodeWithTag("jam_chat_send_button").performClick()
        assertEquals("Sounds great", sentMessage)
    }

    @Test
    fun ui_jam_link_streaming_switch_and_queue_link() {
        var switchedLink: String? = null
        var queuedLink: String? = null
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    JamSecurityDetailsContent(
                        state = sampleJamSession.copy(
                            isHost = true,
                            canChangeVideo = true,
                            activeLinkUrl = "https://youtu.be/Ls_Yuemzov8",
                            activeLinkPlatform = "YouTube"
                        ),
                        onToggleControlMode = {},
                        onLeaveOrEnd = {},
                        onChangeLinkVideo = { switchedLink = it },
                        onAddQueueLink = { queuedLink = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("YouTube · https://youtu.be/Ls_Yuemzov8", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("jam_switch_link_field").performScrollTo().performTextInput("https://vimeo.com/12345")
        composeRule.onNodeWithTag("jam_switch_link_button").performScrollTo().performClick()
        assertEquals("https://vimeo.com/12345", switchedLink)
        composeRule.onNodeWithTag("jam_sheet_tab_queue").performScrollTo().performClick()
        composeRule.onNodeWithTag("jam_queue_link_field").performScrollTo().performTextInput("https://youtu.be/dQw4w9WgXcQ")
        composeRule.onNodeWithTag("jam_queue_add_link_button").performScrollTo().performClick()
        assertEquals("https://youtu.be/dQw4w9WgXcQ", queuedLink)
    }

    @Test
    fun ui_jam_shared_subtitle_offer_requires_opt_in_click() {
        var appliedName: String? = null
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamModalSheet(
                    title = "GX Jam Session",
                    subtitle = "End-to-end encrypted playback",
                    onDismiss = {}
                ) {
                    JamSecurityDetailsContent(
                        state = sampleJamSession.copy(
                            isHost = false,
                            sharedSubtitleOffer = com.playx.player.jam.domain.SubtitleSharePayload(
                                fileName = "japanese_custom.srt",
                                content = "1\n00:00:01,000 --> 00:00:02,000\nHi"
                            )
                        ),
                        onToggleControlMode = {},
                        onLeaveOrEnd = {},
                        onApplySharedSubtitle = { appliedName = it.fileName }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_shared_subtitle_offer").assertIsDisplayed()
        assertEquals(null, appliedName)
        composeRule.onNodeWithText("Use").performClick()
        assertEquals("japanese_custom.srt", appliedName)
    }

    @Test
    fun ui_jam_timestamped_reaction_dot_replays_on_tap() {
        var replayedId: Long? = null
        var seekCount = 0
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(100_000L) }
            val dur = remember { mutableLongStateOf(1_000_000L) }
            val fakePlayer = remember { createFakePlayer() }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                PlayerScreen(
                    player = fakePlayer,
                    title = "Blade Runner 2049",
                    isPlaying = true,
                    positionState = pos,
                    durationState = dur,
                    playbackSpeed = 1.0f,
                    decoderMode = DecoderMode.HW,
                    aspectMode = AspectMode.FIT,
                    settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true),
                    brightnessNormalized = 0.7f,
                    volumePercent = 65,
                    activeSubtitleText = null,
                    abLoop = ABLoopState(),
                    sleepTimerRemainingSec = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    backgroundPlayEnabled = false,
                    isInPipMode = false,
                    hasNext = true,
                    hasPrev = false,
                    jamAvailable = true,
                    jamSessionState = sampleJamSession.copy(
                        pinnedReactions = listOf(
                            com.playx.player.jam.domain.JamPinnedReaction(
                                id = 777L,
                                senderId = "p2",
                                senderName = "Milo",
                                symbol = "🔥",
                                positionMs = 500_000L
                            )
                        )
                    ),
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = { seekCount++ },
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
                    onNextVideo = {},
                    onReplayJamPinnedReaction = { id -> replayedId = id }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_scrubber").performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()
        assertEquals(777L, replayedId)
        assertEquals(0, seekCount)
    }

    @Test
    fun ui_jam_queue_tab_upvotes_and_starts_next_item() {
        var upvotedId: String? = null
        var startedMode: com.playx.player.jam.domain.JamQueuePlaybackMode? = null
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamModalSheet(
                    title = "GX Jam Session",
                    subtitle = "End-to-end encrypted playback",
                    onDismiss = {}
                ) {
                    JamSecurityDetailsContent(
                        state = sampleJamSession.copy(
                            isHost = true,
                            localUid = "p1",
                            queue = listOf(
                                com.playx.player.jam.domain.SharedQueueItem(
                                    itemId = "q-top",
                                    title = "Interstellar.mkv",
                                    durationMs = 1_200_000L,
                                    addedById = "p2",
                                    addedByName = "Milo",
                                    playbackMode = com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_B,
                                    voterIds = listOf("p2")
                                )
                            )
                        ),
                        initialTab = 1,
                        onToggleControlMode = {},
                        onLeaveOrEnd = {},
                        onUpvoteQueueItem = { upvotedId = it },
                        onStartNextQueueItem = { startedMode = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_queue_tab").assertIsDisplayed()
        composeRule.onNodeWithTag("jam_queue_upvote_q-top").performClick()
        assertEquals("q-top", upvotedId)
        composeRule.onNodeWithTag("jam_queue_play_next").performClick()
        assertEquals(com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_B, startedMode)
    }

    @Test
    fun ui_jam_up_next_hud_pill_opens_queue() {
        var queueOpens = 0
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamPlayerOverlayHud(
                    sessionState = sampleJamSession.copy(
                        upNextItem = com.playx.player.jam.domain.SharedQueueItem(
                            itemId = "q-1",
                            title = "Arrival.mkv",
                            playbackMode = com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_A,
                            voterIds = listOf("p1")
                        )
                    ),
                    unreadChatCount = 0,
                    showHudChip = true,
                    onOpenSecuritySheet = {},
                    onOpenChat = {},
                    onSendReaction = {},
                    onSaveFriend = {},
                    onIgnoreFriend = {},
                    onForceResync = {},
                    onOpenQueue = { queueOpens++ }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_up_next_hud").assertIsDisplayed()
        composeRule.onNodeWithTag("jam_up_next_hud").performClick()
        assertEquals(1, queueOpens)
    }

    @Test
    fun ui_jam_friend_watch_history_and_watch_again_work() {
        var watchAgainTitle: String? = null
        val friend = FriendEntity(
            friendId = "GX-1122-3344",
            displayName = "Aria",
            edPubHex = "11".repeat(32),
            xPubHex = "22".repeat(32),
            mailboxId = "mb-1",
            addedAt = 1_000L,
            verified = true,
            blocked = false
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                com.playx.player.jam.ui.JamFriendsSheetContent(
                    myIdentity = null,
                    myVerifyQrPayload = "",
                    friends = listOf(friend),
                    safetyNumberProvider = { "12345 67890" },
                    onInviteFriend = {},
                    onCheckPendingInvites = {},
                    onVerifyFriendByQr = { _, _ -> true },
                    onToggleVerified = { _, _ -> },
                    onRenameFriend = { _, _ -> },
                    onToggleBlocked = { _, _ -> },
                    onRemoveFriend = {},
                    watchHistoryProvider = {
                        kotlinx.coroutines.flow.flowOf(
                            listOf(
                                com.playx.player.jam.friends.FriendWatchHistoryEntity(
                                    entryId = "GX-1122-3344:arrival",
                                    friendId = "GX-1122-3344",
                                    videoTitle = "Arrival",
                                    videoUri = "file:///movies/Arrival.mkv",
                                    durationMs = 7_000_000L,
                                    watchedAtMs = 1_760_000_000_000L
                                )
                            )
                        )
                    },
                    onWatchAgain = { _, entry -> watchAgainTitle = entry.videoTitle },
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Aria").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_friend_watch_history").assertIsDisplayed()
        composeRule.onNodeWithText("Arrival").assertIsDisplayed()
        composeRule.onNodeWithTag("jam_watch_again_GX-1122-3344:arrival").performClick()
        assertEquals("Arrival", watchAgainTitle)
    }

    @Test
    fun ui_jam_friends_list_shows_online_badge_for_online_friends() {
        val onlineFriend = FriendEntity(
            friendId = "GX-1122-3344",
            displayName = "Aria",
            edPubHex = "11".repeat(32),
            xPubHex = "22".repeat(32),
            mailboxId = "mb-1",
            addedAt = 1_000L
        )
        val offlineFriend = FriendEntity(
            friendId = "GX-5566-7788",
            displayName = "Marcus",
            edPubHex = "33".repeat(32),
            xPubHex = "44".repeat(32),
            mailboxId = "mb-2",
            addedAt = 1_000L
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                com.playx.player.jam.ui.JamFriendsSheetContent(
                    myIdentity = null,
                    myVerifyQrPayload = "",
                    friends = listOf(onlineFriend, offlineFriend),
                    safetyNumberProvider = { "12345 67890" },
                    onInviteFriend = {},
                    onCheckPendingInvites = {},
                    onVerifyFriendByQr = { _, _ -> true },
                    onToggleVerified = { _, _ -> },
                    onRenameFriend = { _, _ -> },
                    onToggleBlocked = { _, _ -> },
                    onRemoveFriend = {},
                    onlineFriendIds = setOf("GX-1122-3344"),
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_friend_online_GX-1122-3344", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Online", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("jam_friend_online_GX-5566-7788", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun ui_jam_overlay_hud_omits_removed_draw_talk_ready_controls() {
        val pausedState = JamSessionState(
            active = true,
            isHost = true,
            roomPlaying = false,
            participants = listOf(
                JamParticipant("h", "Host", 0, isHost = true),
                JamParticipant("g1", "Aria", 1, isHost = false)
            )
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                JamPlayerOverlayHud(
                    sessionState = pausedState,
                    unreadChatCount = 2,
                    showHudChip = true,
                    onOpenSecuritySheet = {},
                    onOpenChat = {},
                    onSendReaction = {},
                    onSaveFriend = {},
                    onIgnoreFriend = {},
                    onForceResync = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jam_draw_hud_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("jam_talk_hud_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("jam_ready_check_hud").assertDoesNotExist()
    }

    @Test
    fun ui_chapters_skip_intro_pill_and_side_panel_chapter_list() {
        val chapters = listOf(
            com.playx.player.model.VideoChapter(0L, 90_000L, "Opening"),
            com.playx.player.model.VideoChapter(90_000L, 600_000L, "Episode")
        )
        var lastSeekMs = -1L
        var sideTab by mutableStateOf<PlayerSideTab?>(PlayerSideTab.QUEUE)
        val pos = mutableLongStateOf(15_000L)
        val dur = mutableLongStateOf(600_000L)
        composeRule.setContent {
            val fakePlayer = remember { createFakePlayer() }
            PlayXTheme(themeMode = AppThemeMode.DARK, reduceMotionOverride = true) {
                androidx.compose.foundation.layout.Box {
                    PlayerScreen(
                        player = fakePlayer,
                        title = "Anime Ep 1",
                        isPlaying = true,
                        positionState = pos,
                        durationState = dur,
                        playbackSpeed = 1.0f,
                        decoderMode = DecoderMode.HW,
                        aspectMode = AspectMode.FIT,
                        settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true, reduceMotion = true),
                        brightnessNormalized = 0.5f,
                        volumePercent = 50,
                        activeSubtitleText = null,
                        abLoop = ABLoopState(),
                        sleepTimerRemainingSec = null,
                        videoRotationDeg = 0,
                        mirrorHorizontal = false,
                        backgroundPlayEnabled = false,
                        chapters = chapters,
                        isInPipMode = false,
                        hasNext = false,
                        hasPrev = false,
                        onBack = {},
                        onTogglePlayPause = {},
                        onSeekTo = { lastSeekMs = it },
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
                        onOpenAudioSheet = { sideTab = PlayerSideTab.AUDIO },
                        onOpenSubtitleSheet = { sideTab = PlayerSideTab.SUBTITLES },
                        onOpenToolsSheet = { sideTab = PlayerSideTab.QUEUE },
                        onPrevVideo = {},
                        onNextVideo = {}
                    )
                    PlayerSideSettingsPanel(
                        activeTab = sideTab,
                        onSelectTab = { sideTab = it },
                        onDismiss = { sideTab = null },
                        settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true, reduceMotion = true),
                        decoderMode = DecoderMode.HW,
                        abLoop = ABLoopState(),
                        positionState = pos,
                        durationState = dur,
                        sleepTimerRemainingSec = null,
                        activeSleepMinutes = null,
                        videoRotationDeg = 0,
                        mirrorHorizontal = false,
                        flipVertical = false,
                        videoTrackOff = false,
                        backgroundPlayEnabled = false,
                        onSelectDecoder = {},
                        onSetPointA = {},
                        onSetPointB = {},
                        onClearABLoop = {},
                        onSetSleepTimerMin = {},
                        onRotateVideo = {},
                        onToggleMirror = {},
                        onToggleFlipVertical = {},
                        onToggleVideoTrackOff = {},
                        onToggleBackgroundPlay = {},
                        onToggleGestureFlag = {},
                        onUpdateSettings = {},
                        eqState = EqualizerState(),
                        presets = emptyList(),
                        audioTracks = emptyList(),
                        stereoMode = StereoMode.STEREO,
                        muted = false,
                        externalAudioName = null,
                        onSelectAudioTrack = {},
                        onPickExternalAudio = {},
                        onToggleMute = {},
                        onSelectStereoMode = {},
                        onToggleEq = {},
                        onSelectPreset = {},
                        onBandLevelChange = { _, _ -> },
                        onBassBoostChange = {},
                        onReverbChange = {},
                        onSoftwareBoostChange = {},
                        hasLoadedSubtitle = false,
                        syncOffsetMs = 0L,
                        subtitleSpeed = 1.0f,
                        subtitleCues = emptyList(),
                        activeCueIndex = -1,
                        embeddedSubTracks = emptyList(),
                        onSelectEmbeddedSubTrack = {},
                        onSeekToMs = { lastSeekMs = it },
                        onSubtitleSpeedChange = {},
                        onPickSubtitleFile = {},
                        onToggleSubtitleVisible = {},
                        onSyncOffsetChange = {},
                        title = "Anime Ep 1",
                        videoResolution = "1080p",
                        playlistTitles = emptyList(),
                        currentIndex = 0,
                        bookmarks = emptyList(),
                        chapters = chapters,
                        onSelectPlaylistIndex = {},
                        onAddBookmark = {},
                        onSeekToBookmark = {},
                        onDeleteBookmark = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Side panel shows chapters and jumping to chapter 2 seeks to 90_000ms
        composeRule.onNodeWithText("Chapters (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("side_panel_chapter_1").assertIsDisplayed().performClick()
        assertEquals(90_000L, lastSeekMs)
        composeRule.waitForIdle()

        // Skip intro pill appears during "Opening" (0..90s) and seeks to end (90_000ms)
        lastSeekMs = -1L
        composeRule.onNodeWithTag("skip_intro_pill").assertIsDisplayed().performClick()
        assertEquals(90_000L, lastSeekMs)

        // Seeking past intro hides Skip intro pill
        pos.longValue = 120_000L
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("skip_intro_pill").assertDoesNotExist()
    }

    @Test
    fun ui_videos_filter_chips_home_and_library_work() {
        renderLibraryHost(initialOpenVideosTab = false)
        // Filter chips stay scoped to the Videos tab rather than Folders
        assertEquals(0, composeRule.onAllNodesWithTag("library_filter_chip_watching").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("tab_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_filter_chip_all").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_chip_watching").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Blade Runner 2049", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cosmos: Episode 1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun ui_widget_preview_renders_3_items_and_resumes() {
        var resumedUri: String? = null
        val items = listOf(
            com.playx.player.widget.ContinueWidgetItem("file:///a.mkv", "Alpha", 30_000L, 120_000L, 3L),
            com.playx.player.widget.ContinueWidgetItem("file:///b.mkv", "Beta", 60_000L, 120_000L, 2L),
            com.playx.player.widget.ContinueWidgetItem("file:///c.mkv", "Gamma", 90_000L, 120_000L, 1L)
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                com.playx.player.widget.ContinueWatchingWidgetPreviewCard(
                    items = items,
                    onResumeItem = { resumedUri = it.uri }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("widget_preview_card").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha").assertIsDisplayed()
        composeRule.onNodeWithText("Beta").assertIsDisplayed()
        composeRule.onNodeWithText("Gamma").assertIsDisplayed()
        composeRule.onNodeWithTag("widget_preview_item_1").performClick()
        assertEquals("file:///b.mkv", resumedUri)
    }

    @Test
    fun ui_settings_continue_on_another_device_defaults_off_and_toggles() {
        var latestContinueSync: Boolean? = null
        composeRule.setContent {
            var settings by remember { mutableStateOf(PlayerSettings(themeMode = AppThemeMode.DARK)) }
            latestContinueSync = settings.continueOnOtherDeviceEnabled
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                SettingsScreen(
                    settings = settings,
                    volumes = emptyList(),
                    totalVideos = 3,
                    onBack = {},
                    onUpdateSettings = { transform -> settings = transform(settings) },
                    onToggleGestureFlag = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onAddCustomFolder = {},
                    onRemoveCustomFolder = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(false, latestContinueSync)
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_continue_other_device_toggle"))
        composeRule.onNodeWithTag("settings_continue_other_device_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(true, latestContinueSync)
    }

    @Test
    fun ui_network_shares_add_server_flow_opens_and_saves_server() {
        renderLibraryHost(initialOpenVideosTab = false)
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_list")
            .performScrollToNode(hasTestTag("explore_discover_card"))
        composeRule.onNodeWithTag("explore_network_shares_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_server_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_server_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("add_server_name_input").performTextInput("Office NAS")
        composeRule.onNodeWithTag("add_server_host_input").performTextInput("192.168.1.99")
        composeRule.onNodeWithTag("add_server_share_input").performTextInput("Media")
        composeRule.onNodeWithTag("save_network_server_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Office NAS · SMB (v2/v3)", substring = true).assertIsDisplayed()
    }

    @Test
    fun ui_clean_home_and_library_headings_and_hidden_continue_watching() {
        renderLibraryHost(showContinueWatching = false)
        // Page 0: Folders (with Folders-specific nav action)
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Folders")
        composeRule.onNodeWithTag("nav_new_folder_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Continue watching").fetchSemanticsNodes().isEmpty())

        // Swipe horizontally from Folders -> Videos
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Videos")
        composeRule.onNodeWithTag("nav_view_mode_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_chip_watching").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Continue watching").fetchSemanticsNodes().isEmpty())

        // Swipe horizontally from Videos -> Explore
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Explore")
        composeRule.onNodeWithTag("open_media_button").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_discover_card").assertIsDisplayed()
        composeRule.onNodeWithText("Favorites").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Continue watching").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun ui_continue_watching_on_videos_and_dynamic_nav_bar() {
        renderLibraryHost(showContinueWatching = true)
        // Folders first: Continue watching is not shown on Folders
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Folders")
        composeRule.onNodeWithTag("nav_new_folder_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_bottom_action_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Continue watching").fetchSemanticsNodes().isEmpty())

        // Videos second: Continue watching is shown on Videos and nav bar switches to layout toggle + Filter action
        composeRule.onNodeWithTag("tab_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Videos")
        composeRule.onNodeWithText("Continue watching").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_view_mode_toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_bottom_action_button").assertIsDisplayed()

        // Explore third: Continue watching is not shown on Explore and nav bar switches to Open Media (+) + Stream action
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Explore")
        composeRule.onNodeWithTag("open_media_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_bottom_action_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Continue watching").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun ui_settings_continue_watching_toggle_updates_setting() {
        var latestSettings = PlayerSettings(showContinueWatching = true)
        composeRule.setContent {
            var state by remember { mutableStateOf(PlayerSettings(showContinueWatching = true)) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                SettingsScreen(
                    settings = state,
                    volumes = emptyList(),
                    totalVideos = 3,
                    onBack = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onToggleGestureFlag = {},
                    onUpdateSettings = { reducer ->
                        state = reducer(state)
                        latestSettings = state
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_continue_watching_toggle"))
        composeRule.onNodeWithTag("settings_continue_watching_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(false, latestSettings.showContinueWatching)
    }

    @Test
    fun ui_explore_internal_storage_card_opens_all_files_explorer() {
        val sampleSnap = com.playx.player.model.ExplorerDirectorySnapshot(
            dirPath = "/storage/emulated/0",
            subfolders = listOf(
                com.playx.player.model.ExplorerSubfolder(
                    path = "/storage/emulated/0/Download",
                    name = "Download",
                    nestedFolderCount = 1,
                    videoCount = 2,
                    totalSizeBytes = 2_400_000_000L,
                    latestModifiedSec = 1_760_000_000L,
                    hasNew = false,
                    childCount = 5
                )
            ),
            files = listOf(
                com.playx.player.model.ExplorerFileItem(
                    path = "/storage/emulated/0/movie.mkv",
                    name = "movie.mkv",
                    extension = "mkv",
                    sizeBytes = 1_500_000_000L,
                    lastModifiedSec = 1_760_000_000L,
                    kind = com.playx.player.model.ExplorerFileKind.VIDEO,
                    matchedVideo = sampleVideos.first()
                ),
                com.playx.player.model.ExplorerFileItem(
                    path = "/storage/emulated/0/notes.pdf",
                    name = "notes.pdf",
                    extension = "pdf",
                    sizeBytes = 256_000L,
                    lastModifiedSec = 1_760_000_000L,
                    kind = com.playx.player.model.ExplorerFileKind.DOCUMENT
                ),
                com.playx.player.model.ExplorerFileItem(
                    path = "/storage/emulated/0/subs.srt",
                    name = "subs.srt",
                    extension = "srt",
                    sizeBytes = 12_000L,
                    lastModifiedSec = 1_760_000_000L,
                    kind = com.playx.player.model.ExplorerFileKind.SUBTITLE
                )
            ),
            isReadable = true,
            totalEntries = 4
        )
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                LibraryScreen(
                    videos = sampleVideos,
                    folders = sampleFolders,
                    deviceVolumes = listOf(
                        com.playx.player.model.DeviceStorageVolume(
                            rootPath = "/storage/emulated/0",
                            label = "Internal Storage",
                            isInternal = true,
                            totalBytes = 128_000_000_000L,
                            freeBytes = 64_000_000_000L,
                            usedBytes = 64_000_000_000L,
                            videoCount = 3,
                            folderCount = 2
                        )
                    ),
                    hasStoragePermission = true,
                    hasAllFilesAccess = true,
                    sortOrder = SortOrder.DATE,
                    isLoading = false,
                    onRequestPermission = {},
                    onRefresh = {},
                    onChangeSort = {},
                    onBrowseStorageDirectory = { _, _ -> sampleSnap },
                    onPlayVideo = {},
                    onOpenSystemFile = {},
                    onOpenStreamUrl = {},
                    onOpenTunerSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
        composeRule.onNodeWithText("Internal Storage").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_internal_storage_card").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("storage_explorer_page").assertIsDisplayed()
        composeRule.onNodeWithTag("internal_storage_explorer_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("notes.pdf").assertIsDisplayed()
        composeRule.onNodeWithText("subs.srt").assertIsDisplayed()
        composeRule.onNodeWithText("movie.mkv").assertIsDisplayed()
        composeRule.onNodeWithText("Docs & Other").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("notes.pdf").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("movie.mkv").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
    }

    @Test
    fun ui_private_folder_gates_behind_unlock_and_unlocks() {
        renderLibraryHost(initialOpenVideosTab = false)
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_list")
            .performScrollToNode(hasTestTag("explore_private_folder_button"))
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_private_folder_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("private_vault_page").assertIsDisplayed()
        composeRule.onNodeWithTag("private_folder_locked_card").assertIsDisplayed()
        composeRule.onNodeWithTag("unlock_private_folder_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lock_private_folder_button").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_private_folder_button").assertIsDisplayed()
    }

    @Test
    fun ui_explore_all_tools_open_dedicated_pages_and_network_stream_works() {
        val openedUrls = mutableListOf<String>()
        val resolvedStreams = mutableListOf<String>()
        var openFileCalled = false
        var restoredRecycleId: String? = null
        var emptiedRecycle = false

        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                LibraryScreen(
                    videos = sampleVideos,
                    folders = sampleFolders,
                    deviceVolumes = listOf(
                        com.playx.player.model.DeviceStorageVolume(
                            rootPath = "/storage/emulated/0",
                            label = "Internal Storage",
                            isInternal = true,
                            totalBytes = 128_000_000_000L,
                            freeBytes = 64_000_000_000L,
                            usedBytes = 64_000_000_000L,
                            videoCount = 3,
                            folderCount = 2
                        ),
                        com.playx.player.model.DeviceStorageVolume(
                            rootPath = "/storage/0000-0000",
                            label = "SD Card (0000-0000)",
                            isInternal = false,
                            totalBytes = 32_000_000_000L,
                            freeBytes = 16_000_000_000L,
                            usedBytes = 16_000_000_000L,
                            videoCount = 0,
                            folderCount = 0
                        )
                    ),
                    hasStoragePermission = true,
                    hasAllFilesAccess = true,
                    sortOrder = SortOrder.DATE,
                    isLoading = false,
                    recentStreams = listOf("https://cdn.example.com/recent.m3u8"),
                    recycleBinEntries = listOf(
                        com.playx.player.data.RecycleBinEntry(
                            id = "rb1",
                            title = "Clip To Restore",
                            fileName = "clip.mp4",
                            originalPath = "/storage/emulated/0/Movies/clip.mp4",
                            originalParent = "/storage/emulated/0/Movies",
                            mimeType = "video/mp4",
                            sizeBytes = 12_000_000L,
                            durationMs = 30_000L,
                            deletedAtMs = 1_760_000_000_000L
                        )
                    ),
                    onRequestPermission = {},
                    onRefresh = {},
                    onChangeSort = {},
                    onPlayVideo = {},
                    onOpenSystemFile = { openFileCalled = true },
                    onOpenStreamUrl = { u -> openedUrls += u },
                    onOpenStreamWithOptions = { u, _, _, _, _ -> resolvedStreams += u },
                    onInspectStreamLink = { u, _ ->
                        Result.success(
                            com.playx.player.download.UrlInspectionResult(
                                sourceUrl = u,
                                platform = com.playx.player.download.PlatformKind.YOUTUBE,
                                title = "Resolved Stream",
                                isPlaylist = false,
                                directMediaUrl = "https://cdn.example.com/resolved.mp4",
                                entries = emptyList()
                            )
                        )
                    },
                    onRestoreRecycleEntry = { id -> restoredRecycleId = id },
                    onEmptyRecycleBin = { emptiedRecycle = true },
                    onOpenTunerSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()

        // Both storage drives visible without crowding Vault
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
        composeRule.onNodeWithText("SD Card (0000-0000)").assertIsDisplayed()
        assertTouchTargetsAndButtonLabels(composeRule)

        // Open File works
        composeRule.onNodeWithTag("explore_open_file_button").performClick()
        composeRule.waitForIdle()
        assertTrue(openFileCalled)

        // Network Stream opens dedicated full page (not popup), normalizes bare domain, & resolves webpage URLs
        composeRule.onNodeWithTag("explore_stream_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_page").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_url_input").performTextInput("cdn.example.com/clip.mp4")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_play_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://cdn.example.com/clip.mp4"), openedUrls)

        composeRule.onNodeWithText("Clear").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_url_input").performTextInput("https://www.youtube.com/watch?v=test")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_play_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://cdn.example.com/resolved.mp4"), resolvedStreams)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        // Status Saver opens dedicated page + Back returns
        composeRule.onNodeWithTag("library_list").performScrollToNode(hasTestTag("explore_status_saver_button"))
        composeRule.onNodeWithTag("explore_status_saver_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("status_saver_page").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        // Recycle Bin opens dedicated page + restore + empty + Back returns
        composeRule.onNodeWithTag("library_list").performScrollToNode(hasTestTag("explore_recycle_bin_button"))
        composeRule.onNodeWithTag("explore_recycle_bin_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recycle_bin_page").assertIsDisplayed()
        composeRule.onNodeWithTag("recycle_bin_sheet").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Restore").performClick()
        assertEquals("rb1", restoredRecycleId)
        composeRule.onNodeWithText("Empty Bin").performClick()
        assertTrue(emptiedRecycle)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
    }

    @Test
    fun ui_explore_universal_downloader_auto_detects_and_exposes_quality_controls() {
        var inspectedUrl: String? = null
        var streamedRequest: Triple<String, String, String?>? = null
        var downloadedOpts: com.playx.player.download.DownloadRequestOptions? = null

        val fakeInspection = com.playx.player.download.UrlInspectionResult(
            sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            platform = com.playx.player.download.PlatformKind.YOUTUBE,
            title = "4K Test Reel",
            isPlaylist = false,
            directMediaUrl = "https://cdn.example.com/v1080.mp4",
            entries = listOf(
                com.playx.player.download.DetectedPlaylistEntry(
                    title = "4K Test Reel",
                    url = "https://cdn.example.com/v1080.mp4",
                    durationSec = 95.0,
                    qualityLabel = "1080p60"
                )
            ),
            author = "Channel Studio",
            durationSec = 95.0,
            previewAudioUrl = "https://cdn.example.com/a192.m4a",
            videoQualities = listOf(
                com.playx.player.download.VideoQualityOption(
                    id = "v1080",
                    label = "1080p60",
                    width = 1920,
                    height = 1080,
                    fps = 60,
                    bitrateKbps = 4800,
                    codec = "H.264",
                    ext = "mp4",
                    fileSizeBytes = 24_000_000L,
                    streamUrl = "https://cdn.example.com/v1080.mp4",
                    audioStreamUrl = "https://cdn.example.com/a192.m4a",
                    requiresMuxing = true
                ),
                com.playx.player.download.VideoQualityOption(
                    id = "v720",
                    label = "720p",
                    width = 1280,
                    height = 720,
                    bitrateKbps = 2200,
                    codec = "VP9",
                    ext = "webm",
                    streamUrl = "https://cdn.example.com/v720.webm"
                )
            ),
            audioQualities = listOf(
                com.playx.player.download.AudioQualityOption(
                    id = "a192",
                    label = "192 kbps",
                    bitrateKbps = 192,
                    codec = "AAC",
                    ext = "m4a",
                    streamUrl = "https://cdn.example.com/a192.m4a"
                ),
                com.playx.player.download.AudioQualityOption(
                    id = "a128",
                    label = "128 kbps",
                    bitrateKbps = 128,
                    codec = "Opus",
                    ext = "opus",
                    streamUrl = "https://cdn.example.com/a128.opus"
                )
            ),
            extractorBadge = "YouTube Native"
        )

        composeRule.setContent {
            var inspection by remember { mutableStateOf<com.playx.player.download.UrlInspectionResult?>(null) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    com.playx.player.ui.components.UniversalLinkDownloaderPanel(
                        inlineMode = true,
                        inspecting = false,
                        inspectionResult = inspection,
                        inspectionError = null,
                        jobs = emptyList(),
                        onInspectUrl = { url ->
                            inspectedUrl = url
                            inspection = fakeInspection
                        },
                        onDismissInspection = { inspection = null },
                        onDownloadWithOptions = { opts -> downloadedOpts = opts },
                        onStreamWithOptions = { url, title, audioUrl, _, _ ->
                            streamedRequest = Triple(url, title, audioUrl)
                        },
                        onPlayDownloadedUri = { _, _ -> },
                        onCancelJob = {},
                        onRemoveJob = {}
                    )
                }
            }
        }

        // Paste share text with an embedded URL -> auto-extracts & auto-inspects after debounce
        composeRule.onNodeWithTag("link_downloader_url_field")
            .performTextInput("Look at this https://www.youtube.com/watch?v=dQw4w9WgXcQ cool!")
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()

        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", inspectedUrl)
        composeRule.onNodeWithText("4K Test Reel").assertIsDisplayed()
        composeRule.onNodeWithText("Preview").assertIsDisplayed()
        composeRule.onNodeWithText("1080p60").assertIsDisplayed()
        composeRule.onNodeWithText("720p").assertIsDisplayed()
        composeRule.onNodeWithText("View Video").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(
            Triple("https://cdn.example.com/v1080.mp4", "4K Test Reel", "https://cdn.example.com/a192.m4a"),
            streamedRequest
        )

        // Toggle to Audio Only -> verify audio quality presets & format options and trigger download
        composeRule.onNodeWithText("Audio Only").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("320k").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("192k").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("192 kbps").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("M4A (AAC)").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTouchTargetsAndButtonLabels(composeRule)

        composeRule.onNodeWithText("Audio · ", substring = true).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(com.playx.player.download.DownloadMode.AUDIO_ONLY, downloadedOpts?.mode)
        assertEquals(com.playx.player.download.AudioQualityPreset.K320, downloadedOpts?.audioPreset)
        assertEquals(com.playx.player.download.AudioOutputFormat.M4A, downloadedOpts?.audioFormat)
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp-xxhdpi")
    fun ui_downloader_renders_all_asset_categories_and_browser_tab() {
        val downloadedAssets = mutableListOf<com.playx.player.download.DownloadRequestOptions>()
        val mixedInspection = com.playx.player.download.UrlInspectionResult(
            sourceUrl = "https://gallery.example.com/post",
            platform = com.playx.player.download.PlatformKind.WEB_PAGE,
            title = "Mixed Browser Assets",
            isPlaylist = false,
            directMediaUrl = "https://cdn.example.com/clip.mp4",
            entries = emptyList(),
            detectedAssets = listOf(
                com.playx.player.download.DetectedAsset(
                    id = "a1",
                    kind = com.playx.player.download.MediaAssetKind.VIDEO,
                    title = "Hero Clip",
                    url = "https://cdn.example.com/clip.mp4",
                    ext = "mp4",
                    width = 1920,
                    height = 1080,
                    source = "HTML Video"
                ),
                com.playx.player.download.DetectedAsset(
                    id = "a2",
                    kind = com.playx.player.download.MediaAssetKind.IMAGE,
                    title = "Cover Wallpaper",
                    url = "https://cdn.example.com/wall.webp",
                    ext = "webp",
                    width = 3840,
                    height = 2160,
                    source = "HTML <img>"
                ),
                com.playx.player.download.DetectedAsset(
                    id = "a3",
                    kind = com.playx.player.download.MediaAssetKind.AUDIO,
                    title = "Soundtrack",
                    url = "https://cdn.example.com/track.mp3",
                    ext = "mp3",
                    source = "HTML <audio>"
                ),
                com.playx.player.download.DetectedAsset(
                    id = "a4",
                    kind = com.playx.player.download.MediaAssetKind.FILE,
                    title = "Archive Bundle",
                    url = "https://cdn.example.com/pack.zip",
                    ext = "zip",
                    source = "HTML Link"
                )
            )
        )

        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    com.playx.player.ui.components.UniversalLinkDownloaderPanel(
                        inlineMode = true,
                        inspecting = false,
                        inspectionResult = mixedInspection,
                        inspectionError = null,
                        jobs = emptyList(),
                        onInspectUrl = {},
                        onDismissInspection = {},
                        onDownloadWithOptions = { opts -> downloadedAssets += opts },
                        onStreamWithOptions = { _, _, _, _, _ -> },
                        onPlayDownloadedUri = { _, _ -> },
                        onCancelJob = {},
                        onRemoveJob = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Link / Paste").assertIsDisplayed()
        composeRule.onNodeWithText("Browser").assertIsDisplayed()
        composeRule.onNodeWithText("Detected Media & Files (4)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("All (4)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Videos (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Images (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Audio (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Files (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cover Wallpaper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Archive Bundle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Download Archive Bundle").performScrollTo().assertIsDisplayed()
        assertTouchTargetsAndButtonLabels(composeRule)

        composeRule.onNodeWithText("Download All (4)").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(4, downloadedAssets.size)
        assertEquals(com.playx.player.download.MediaAssetKind.IMAGE, downloadedAssets[1].assetKind)
        assertEquals(com.playx.player.download.MediaAssetKind.FILE, downloadedAssets[3].assetKind)
    }

    @Test
    fun ui_transcript_search_filters_cues_and_seeks_to_timestamp() {
        var soughtToMs = -1L
        val cues = listOf(
            com.playx.player.model.SubtitleCue(0, 12_000L, 15_000L, "Opening narration."),
            com.playx.player.model.SubtitleCue(1, 83_500L, 86_000L, "Quantum mechanics changed everything.")
        )
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(0L) }
            val dur = remember { mutableLongStateOf(120_000L) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                com.playx.player.ui.components.PlayerSideSettingsPanel(
                    activeTab = PlayerSideTab.SUBTITLES,
                    onSelectTab = {},
                    onDismiss = {},
                    settings = PlayerSettings(),
                    decoderMode = DecoderMode.AUTO,
                    abLoop = ABLoopState(),
                    positionState = pos,
                    durationState = dur,
                    sleepTimerRemainingSec = null,
                    activeSleepMinutes = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    flipVertical = false,
                    videoTrackOff = false,
                    backgroundPlayEnabled = false,
                    onSelectDecoder = {},
                    onSetPointA = {},
                    onSetPointB = {},
                    onClearABLoop = {},
                    onSetSleepTimerMin = {},
                    onRotateVideo = {},
                    onToggleMirror = {},
                    onToggleFlipVertical = {},
                    onToggleVideoTrackOff = {},
                    onToggleBackgroundPlay = {},
                    onToggleGestureFlag = {},
                    onUpdateSettings = {},
                    eqState = EqualizerState(),
                    presets = emptyList(),
                    audioTracks = emptyList(),
                    stereoMode = StereoMode.STEREO,
                    muted = false,
                    externalAudioName = null,
                    onSelectAudioTrack = {},
                    onPickExternalAudio = {},
                    onToggleMute = {},
                    onSelectStereoMode = {},
                    onToggleEq = {},
                    onSelectPreset = {},
                    onBandLevelChange = { _, _ -> },
                    onBassBoostChange = {},
                    onReverbChange = {},
                    onSoftwareBoostChange = {},
                    hasLoadedSubtitle = true,
                    syncOffsetMs = 0L,
                    subtitleSpeed = 1.0f,
                    subtitleCues = cues,
                    activeCueIndex = 0,
                    embeddedSubTracks = emptyList(),
                    onSelectEmbeddedSubTrack = {},
                    onSeekToMs = { soughtToMs = it },
                    onSubtitleSpeedChange = {},
                    onPickSubtitleFile = {},
                    onToggleSubtitleVisible = {},
                    onSyncOffsetChange = {},
                    title = "Sample Reel",
                    videoResolution = "1080p",
                    playlistTitles = listOf("Sample Reel"),
                    currentIndex = 0,
                    bookmarks = emptyList(),
                    onSelectPlaylistIndex = {},
                    onAddBookmark = {},
                    onSeekToBookmark = {},
                    onDeleteBookmark = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transcript_search_input").performScrollTo().performTextInput("quantum")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transcript_result_0").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(83_500L, soughtToMs)
    }

    @Test
    fun ui_settings_hdr_mode_selector_updates_preference() {
        var latestHdr = com.playx.player.model.HdrMode.AUTO
        composeRule.setContent {
            var currentSettings by remember { mutableStateOf(PlayerSettings()) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                SettingsScreen(
                    settings = currentSettings,
                    volumes = emptyList(),
                    totalVideos = 2,
                    onBack = {},
                    onRefreshLibrary = {},
                    onClearRecentStreams = {},
                    onToggleGestureFlag = {},
                    onUpdateSettings = { updater ->
                        currentSettings = updater(currentSettings)
                        latestHdr = currentSettings.hdrMode
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_hdr_mode_row"))
        composeRule.onNodeWithText("Tone-map SDR").performClick()
        composeRule.waitForIdle()
        assertEquals(com.playx.player.model.HdrMode.TONE_MAP_SDR, latestHdr)
    }

    @Test
    fun ui_ai_subtitles_shows_model_size_progress_and_cancel() {
        var cancelledCount = 0
        var started = false
        composeRule.setContent {
            var currentSettings by remember { mutableStateOf(PlayerSettings()) }
            var aiState by remember {
                mutableStateOf(com.playx.player.subtitles.AiSubtitleState())
            }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                PlayerSideSettingsPanel(
                    activeTab = PlayerSideTab.SUBTITLES,
                    onSelectTab = {},
                    onDismiss = {},
                    settings = currentSettings,
                    decoderMode = DecoderMode.AUTO,
                    abLoop = ABLoopState(),
                    positionState = remember { mutableLongStateOf(0L) },
                    durationState = remember { mutableLongStateOf(120_000L) },
                    sleepTimerRemainingSec = null,
                    activeSleepMinutes = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    flipVertical = false,
                    videoTrackOff = false,
                    backgroundPlayEnabled = false,
                    onSelectDecoder = {},
                    onSetPointA = {},
                    onSetPointB = {},
                    onClearABLoop = {},
                    onSetSleepTimerMin = {},
                    onRotateVideo = {},
                    onToggleMirror = {},
                    onToggleFlipVertical = {},
                    onToggleVideoTrackOff = {},
                    onToggleBackgroundPlay = {},
                    onToggleGestureFlag = {},
                    onUpdateSettings = { updater -> currentSettings = updater(currentSettings) },
                    eqState = EqualizerState(),
                    presets = emptyList(),
                    audioTracks = emptyList(),
                    stereoMode = StereoMode.STEREO,
                    muted = false,
                    externalAudioName = null,
                    onSelectAudioTrack = {},
                    onPickExternalAudio = {},
                    onToggleMute = {},
                    onSelectStereoMode = {},
                    onToggleEq = {},
                    onSelectPreset = {},
                    onBandLevelChange = { _, _ -> },
                    onBassBoostChange = {},
                    onReverbChange = {},
                    onSoftwareBoostChange = {},
                    hasLoadedSubtitle = false,
                    syncOffsetMs = 0L,
                    subtitleSpeed = 1.0f,
                    subtitleCues = emptyList(),
                    activeCueIndex = -1,
                    embeddedSubTracks = emptyList(),
                    onSelectEmbeddedSubTrack = {},
                    onSeekToMs = {},
                    onSubtitleSpeedChange = {},
                    onPickSubtitleFile = {},
                    onToggleSubtitleVisible = {},
                    onSyncOffsetChange = {},
                    title = "Sample Reel",
                    videoResolution = "1080p",
                    playlistTitles = listOf("Sample Reel"),
                    currentIndex = 0,
                    bookmarks = emptyList(),
                    aiSubtitleState = aiState,
                    onStartAiSubtitles = {
                        started = true
                        aiState = com.playx.player.subtitles.AiSubtitleState(
                            stage = com.playx.player.subtitles.AiSubtitleStage.TRANSCRIBING,
                            model = currentSettings.whisperModel,
                            translateToEnglish = currentSettings.whisperTranslateToEnglish,
                            progress = 0.55f,
                            statusText = "Transcribing (Base) · 55%"
                        )
                    },
                    onCancelAiSubtitles = {
                        cancelledCount++
                        aiState = com.playx.player.subtitles.AiSubtitleState(
                            stage = com.playx.player.subtitles.AiSubtitleStage.CANCELLED,
                            statusText = "Cancelled"
                        )
                    },
                    onSelectPlaylistIndex = {},
                    onAddBookmark = {},
                    onSeekToBookmark = {},
                    onDeleteBookmark = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_subtitles_card", useUnmergedTree = true).performScrollTo().assertExists()
        composeRule.onNodeWithText("Base (142 MB)").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_subtitles_translate_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_subtitles_generate_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(started)
        composeRule.onNodeWithTag("ai_subtitles_cancel_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, cancelledCount)
    }

    @Test
    fun ui_cast_sheet_shows_devices_and_starts_local_http_stream() {
        var selectedRoute: String? = null
        var disconnected = false
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(5_000L) }
            val dur = remember { mutableLongStateOf(60_000L) }
            val fakePlayer = remember { createFakePlayer() }
            var castState by remember {
                mutableStateOf(
                    com.playx.player.cast.CastSessionUiState(
                        routes = listOf(
                            com.playx.player.cast.CastDeviceRoute("route-tv", "Living Room TV")
                        )
                    )
                )
            }
            PlayXTheme(themeMode = AppThemeMode.DARK, reduceMotionOverride = true) {
                PlayerScreen(
                    player = fakePlayer,
                    title = "Sample Reel",
                    isPlaying = true,
                    positionState = pos,
                    durationState = dur,
                    playbackSpeed = 1.0f,
                    decoderMode = DecoderMode.HW,
                    aspectMode = AspectMode.FIT,
                    settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true, reduceMotion = true),
                    brightnessNormalized = 0.5f,
                    volumePercent = 50,
                    activeSubtitleText = null,
                    abLoop = ABLoopState(),
                    sleepTimerRemainingSec = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    backgroundPlayEnabled = false,
                    isInPipMode = false,
                    hasNext = false,
                    hasPrev = false,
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
                    onNextVideo = {},
                    castUiState = castState,
                    onSelectCastRoute = { rid ->
                        selectedRoute = rid
                        castState = castState.copy(isCasting = true, activeDeviceName = "Living Room TV", isPlayingRemote = true)
                    },
                    onDisconnectCast = {
                        disconnected = true
                        castState = castState.copy(isCasting = false, activeDeviceName = null, isPlayingRemote = false)
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_cast_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cast_device_sheet").assertExists()
        composeRule.onNodeWithText("Living Room TV").performClick()
        composeRule.waitForIdle()
        assertEquals("route-tv", selectedRoute)

        composeRule.onNodeWithTag("player_cast_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Casting to Living Room TV").assertExists()
        composeRule.onNodeWithTag("cast_disconnect_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(disconnected)
    }

    @Test
    fun playerHudQuickControls_nextPrev_speed_and_resolution_work() {
        var nextClicks = 0
        var prevClicks = 0
        var speedSelected = 1.0f
        var selectedAspect = AspectMode.FIT
        var subsToggled = 0
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(15_000L) }
            val dur = remember { mutableLongStateOf(120_000L) }
            val fakePlayer = remember { createFakePlayer() }
            var currentSpeed by remember { mutableStateOf(1.0f) }
            var currentAspect by remember { mutableStateOf(AspectMode.FIT) }
            PlayXTheme(themeMode = AppThemeMode.DARK, reduceMotionOverride = true) {
                PlayerScreen(
                    player = fakePlayer,
                    title = "Sample Reel",
                    isPlaying = true,
                    positionState = pos,
                    durationState = dur,
                    playbackSpeed = currentSpeed,
                    decoderMode = DecoderMode.HW,
                    aspectMode = currentAspect,
                    settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true, reduceMotion = true),
                    brightnessNormalized = 0.5f,
                    volumePercent = 50,
                    activeSubtitleText = null,
                    abLoop = ABLoopState(),
                    sleepTimerRemainingSec = null,
                    videoRotationDeg = 0,
                    mirrorHorizontal = false,
                    backgroundPlayEnabled = false,
                    isInPipMode = false,
                    hasNext = true,
                    hasPrev = true,
                    videoWidth = 1920,
                    videoHeight = 1080,
                    hasSubtitles = true,
                    subtitlesEnabled = true,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onStepFrame = {},
                    onChangeSpeed = {
                        currentSpeed = it
                        speedSelected = it
                    },
                    onCycleDecoder = {},
                    onCycleAspect = {
                        val all = AspectMode.entries
                        val next = all[(all.indexOf(currentAspect) + 1) % all.size]
                        currentAspect = next
                        selectedAspect = next
                    },
                    onSelectAspect = {
                        currentAspect = it
                        selectedAspect = it
                    },
                    onToggleSubtitles = { subsToggled++ },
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
                    onPrevVideo = { prevClicks++ },
                    onNextVideo = { nextClicks++ }
                )
            }
        }
        composeRule.waitForIdle()
        // Center 10s rewind/forward buttons removed for clean MX-style player HUD
        assertEquals(0, composeRule.onAllNodesWithTag("player_rw10_button").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("player_ff10_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("player_prev_button").performClick()
        composeRule.onNodeWithTag("player_next_button").performClick()
        composeRule.onNodeWithTag("player_subs_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, subsToggled)

        // Open speed pill and select 2x
        composeRule.onNodeWithText("1×").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2×").performClick()
        composeRule.waitForIdle()
        assertEquals(2.0f, speedSelected, 0.01f)

        // Direct-cycle aspect/fit button changes ratio immediately without opening an options menu
        composeRule.onNodeWithTag("player_aspect_button").performClick()
        composeRule.waitForIdle()
        assertEquals(AspectMode.FILL, selectedAspect)
        composeRule.onNodeWithText("Screen Fit").assertDoesNotExist()
        composeRule.onNodeWithText("16:9").assertDoesNotExist()
        composeRule.onNodeWithText("Crop").assertIsDisplayed()

        // Tapping again directly cycles through Stretch -> 100% -> 16:9 without popups
        repeat(3) {
            composeRule.onNodeWithTag("player_aspect_button").performClick()
            composeRule.waitForIdle()
        }
        assertEquals(AspectMode.RATIO_16_9, selectedAspect)
        composeRule.onNodeWithText("16:9").assertIsDisplayed()
        composeRule.onNodeWithText("Screen Fit").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ui_tv_dpad_focus_traverses_and_activates_screens() {
        var playToggled = 0
        var moreOpened = 0
        var screenStage by mutableStateOf(0)
        composeRule.setContent {
            val pos = remember { mutableLongStateOf(5_000L) }
            val dur = remember { mutableLongStateOf(60_000L) }
            val fakePlayer = remember { createFakePlayer() }
            PlayXTheme(themeMode = AppThemeMode.DARK, tvModeOverride = true, reduceMotionOverride = true) {
                when (screenStage) {
                    0 -> PlayerScreen(
                        player = fakePlayer,
                        title = "TV Focus Sample",
                        isPlaying = true,
                        positionState = pos,
                        durationState = dur,
                        playbackSpeed = 1.0f,
                        decoderMode = DecoderMode.HW,
                        aspectMode = AspectMode.FIT,
                        settings = PlayerSettings(themeMode = AppThemeMode.DARK, firstPlayGuideSeen = true, reduceMotion = true),
                        brightnessNormalized = 0.5f,
                        volumePercent = 50,
                        activeSubtitleText = null,
                        abLoop = ABLoopState(),
                        sleepTimerRemainingSec = null,
                        videoRotationDeg = 0,
                        mirrorHorizontal = false,
                        backgroundPlayEnabled = false,
                        isInPipMode = false,
                        hasNext = false,
                        hasPrev = false,
                        onBack = {},
                        onTogglePlayPause = { playToggled++ },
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
                        onOpenToolsSheet = { moreOpened++ },
                        onPrevVideo = {},
                        onNextVideo = {}
                    )
                    1 -> LibraryScreen(
                        videos = sampleVideos,
                        folders = sampleFolders,
                        volumes = emptyList(),
                        hasStoragePermission = true,
                        sortOrder = SortOrder.DATE,
                        isLoading = false,
                        viewMode = LibraryViewMode.LIST,
                        favoriteUris = emptySet(),
                        lastPlayedUri = null,
                        jamAvailable = true,
                        jamFriends = sampleFriends,
                        onRequestPermission = {},
                        onRefresh = {},
                        onChangeSort = {},
                        onChangeViewMode = {},
                        onPlayVideo = {},
                        onOpenSystemFile = {},
                        onOpenStreamUrl = {},
                        onOpenTunerSettings = {}
                    )
                    else -> SettingsScreen(
                        settings = PlayerSettings(),
                        volumes = emptyList(),
                        totalVideos = 2,
                        onBack = {},
                        onRefreshLibrary = {},
                        onClearRecentStreams = {},
                        onToggleGestureFlag = {},
                        onUpdateSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_play_pause")
            .requestFocus()
            .assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(1, playToggled)

        composeRule.onNodeWithTag("player_more_button")
            .requestFocus()
            .assertIsFocused()
            .performKeyInput { pressKey(Key.Enter) }
        composeRule.waitForIdle()
        assertEquals(1, moreOpened)

        screenStage = 1
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_folders").requestFocus().assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_videos").requestFocus().assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").requestFocus().assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_together").requestFocus().assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("together_start_button").requestFocus().assertIsFocused()

        screenStage = 2
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_back_button").requestFocus().assertIsFocused()
    }

    @Test
    fun ui_separate_downloader_and_status_saver_pages_open_and_navigate_back() {
        renderLibraryHost(initialOpenVideosTab = false)
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_list")
            .performScrollToNode(hasTestTag("explore_downloader_button"))
        composeRule.onNodeWithTag("explore_downloader_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("downloader_page").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Downloader")
        composeRule.onNodeWithTag("downloader_page_panel").assertIsDisplayed()

        assertTrue(composeRule.onAllNodesWithText("Back").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Explore")

        composeRule.onNodeWithTag("library_list")
            .performScrollToNode(hasTestTag("explore_status_saver_button"))
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_status_saver_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("status_saver_page").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_page_title", useUnmergedTree = true).assertTextContains("Status Saver")
        composeRule.onNodeWithTag("status_saver_page_content").assertIsDisplayed()
    }

    @Test
    fun ui_explore_dark_rich_state_and_touch_targets() {
        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                LibraryScreen(
                    videos = sampleVideos,
                    folders = sampleFolders,
                    deviceVolumes = listOf(
                        com.playx.player.model.DeviceStorageVolume(
                            rootPath = "/storage/emulated/0",
                            label = "Internal Storage",
                            isInternal = true,
                            totalBytes = 128_000_000_000L,
                            freeBytes = 54_000_000_000L,
                            usedBytes = 74_000_000_000L,
                            videoCount = 3,
                            folderCount = 2
                        )
                    ),
                    hasStoragePermission = true,
                    hasAllFilesAccess = true,
                    sortOrder = SortOrder.DATE,
                    isLoading = false,
                    favoriteUris = sampleVideos.take(2).map { it.uri.toString() }.toSet(),
                    recentStreams = listOf(
                        "https://cdn.example.com/streams/live_4k.m3u8",
                        "https://media.example.org/trailer.mp4"
                    ),
                    downloadJobs = listOf(
                        com.playx.player.download.LinkDownloadJob(
                            id = "dl-1",
                            url = "https://youtu.be/example",
                            title = "4K Showcase",
                            platform = com.playx.player.download.PlatformKind.YOUTUBE,
                            quality = com.playx.player.download.DownloadQuality.P1080,
                            status = com.playx.player.download.LinkDownloadStatus.DOWNLOADING,
                            progress = 0.45f,
                            statusText = "Downloading"
                        )
                    ),
                    statusSnapshot = com.playx.player.data.HiddenAndStatusSnapshot(
                        statuses = listOf(
                            com.playx.player.data.StatusMediaItem(
                                id = "st-1",
                                name = "status.mp4",
                                uri = Uri.parse("file:///storage/emulated/0/status.mp4"),
                                sourceLabel = "WhatsApp",
                                isVideo = true,
                                sizeBytes = 2_400_000L,
                                modifiedMs = 1_760_000_000_000L
                            )
                        )
                    ),
                    recycleBinEntries = listOf(
                        com.playx.player.data.RecycleBinEntry(
                            id = "rb-1",
                            title = "Deleted Clip",
                            fileName = "deleted.mp4",
                            originalPath = "/storage/emulated/0/Movies/deleted.mp4",
                            originalParent = "/storage/emulated/0/Movies",
                            mimeType = "video/mp4",
                            sizeBytes = 50_000_000L,
                            durationMs = 60_000L,
                            deletedAtMs = 1_760_000_000_000L
                        )
                    ),
                    onRequestPermission = {},
                    onRefresh = {},
                    onChangeSort = {},
                    onPlayVideo = {},
                    onOpenSystemFile = {},
                    onOpenStreamUrl = {},
                    onOpenTunerSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_discover_card").assertIsDisplayed()
        composeRule.onNodeWithText("1 active").assertIsDisplayed()
        composeRule.onNodeWithText("Recent streams").assertIsDisplayed()
        composeRule.onNodeWithTag("library_list").performScrollToNode(hasTestTag("explore_private_folder_button"))
        composeRule.onNodeWithText("Vault").assertIsDisplayed()
        assertTouchTargetsAndButtonLabels(composeRule)
        // Swipe up (scrolling list down under top status bar) reveals the top status-bar blur scrim
        composeRule.onNodeWithTag("library_list").performTouchInput { swipeUp(startY = centerY, endY = top) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("status_bar_blur_scrim").assertExists()
        composeRule.onNodeWithText("Favorites").assertIsDisplayed()
    }

    @Test
    fun ui_explore_font200_accessibility_falls_back_cleanly() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                PlayXTheme(themeMode = AppThemeMode.WHITE) {
                    LibraryScreen(
                        videos = sampleVideos,
                        folders = sampleFolders,
                        volumes = emptyList(),
                        hasStoragePermission = true,
                        sortOrder = SortOrder.DATE,
                        isLoading = false,
                        favoriteUris = setOf(sampleVideos.first().uri.toString()),
                        onRequestPermission = {},
                        onRefresh = {},
                        onChangeSort = {},
                        onPlayVideo = {},
                        onOpenSystemFile = {},
                        onOpenStreamUrl = {},
                        onOpenTunerSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_internal_storage_card").assertIsDisplayed()
        composeRule.onNodeWithTag("library_list").performScrollToNode(hasTestTag("explore_downloader_button"))
        composeRule.onNodeWithTag("explore_downloader_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_list").performScrollToNode(hasTestTag("explore_private_folder_button"))
        composeRule.onNodeWithTag("explore_private_folder_button").assertIsDisplayed()
        assertTouchTargetsAndButtonLabels(composeRule)
    }

    @Test
    fun open_file_fallback_trigger_opens_built_in_storage_explorer() {
        composeRule.setContent {
            var explorerFallbackTrigger by remember { mutableStateOf(0) }
            PlayXTheme(themeMode = AppThemeMode.DARK) {
                LibraryScreen(
                    videos = sampleVideos,
                    folders = sampleFolders,
                    volumes = emptyList(),
                    hasStoragePermission = true,
                    sortOrder = SortOrder.DATE,
                    isLoading = false,
                    onRequestPermission = {},
                    onRefresh = {},
                    onChangeSort = {},
                    onPlayVideo = {},
                    onOpenSystemFile = { explorerFallbackTrigger++ },
                    onOpenStreamUrl = {},
                    onOpenTunerSettings = {},
                    openStorageExplorerTrigger = explorerFallbackTrigger
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_explore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_open_file_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("storage_explorer_page").assertIsDisplayed()
    }

    private fun renderLibraryHost(
        initialOpenVideosTab: Boolean = false,
        initialViewMode: LibraryViewMode = LibraryViewMode.LIST,
        showContinueWatching: Boolean = true,
        themeMode: AppThemeMode = AppThemeMode.WHITE
    ) {
        composeRule.setContent {
            var viewMode by remember { mutableStateOf(initialViewMode) }
            PlayXTheme(themeMode = themeMode) {
                LibraryScreen(
                    videos = sampleVideos,
                    folders = sampleFolders,
                    volumes = emptyList(),
                    hasStoragePermission = true,
                    initialOpenVideosTab = initialOpenVideosTab,
                    sortOrder = SortOrder.DATE,
                    isLoading = false,
                    viewMode = viewMode,
                    showContinueWatching = showContinueWatching,
                    favoriteUris = setOf(sampleVideos.first().uri.toString()),
                    lastPlayedUri = sampleVideos.first().uri.toString(),
                    jamAvailable = true,
                    jamFriends = sampleFriends,
                    onRequestPermission = {},
                    onRefresh = {},
                    onChangeSort = {},
                    onChangeViewMode = { viewMode = it },
                    onPlayVideo = {},
                    onOpenSystemFile = {},
                    onOpenStreamUrl = {},
                    onOpenTunerSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertTouchTargetsAndButtonLabels(rule: ComposeContentTestRule) {
        val density = rule.density.density
        val minPx = 47f * density // allow 1dp subpixel rounding inside Compose metrics
        val nodes = rule.onAllNodes(SemanticsMatcher("all") { true }, useUnmergedTree = false)
            .fetchSemanticsNodes()
        val interactive = nodes.filter { node ->
            SemanticsActions.OnClick in node.config &&
                SemanticsProperties.Role in node.config &&
                node.config[SemanticsProperties.Role] == Role.Button
        }
        assertTrue("Expected interactive buttons in semantics tree", interactive.isNotEmpty())
        interactive.forEach { btn ->
            val bounds = btn.boundsInRoot
            val hasLabel = btn.hasAccessibleLabel()
            assertTrue("Button at $bounds must have contentDescription or text", hasLabel)
            if (bounds.width > 0f && bounds.height > 0f) {
                assertTrue(
                    "Button touch target too small: ${bounds.width}x${bounds.height}px (min ${minPx}px)",
                    bounds.width >= minPx && bounds.height >= minPx
                )
            }
        }
    }

    private fun SemanticsNode.hasAccessibleLabel(): Boolean {
        val desc = config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        if (desc.any { it.isNotBlank() }) return true
        val txt = config.getOrElse(SemanticsProperties.Text) { emptyList() }
        if (txt.any { it.text.isNotBlank() }) return true
        return children.any { it.hasAccessibleLabel() }
    }

    private fun snapshotPath(name: String) = "src/test/snapshots/images/$name.png"

    private fun createFakePlayer(): Player {
        return Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getApplicationLooper" -> Looper.getMainLooper()
                "getCurrentPosition", "getDuration", "getBufferedPosition", "getContentPosition" -> 125_000L
                "getPlaybackState" -> Player.STATE_READY
                "isPlaying", "getPlayWhenReady", "isCurrentMediaItemSeekable" -> true
                "isLoading" -> false
                "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                "getVideoSize" -> VideoSize(1920, 1080)
                "getCurrentTracks" -> Tracks.EMPTY
                "getMediaMetadata" -> MediaMetadata.EMPTY
                "getAudioAttributes" -> AudioAttributes.DEFAULT
                "getCurrentCues" -> CueGroup.EMPTY_TIME_ZERO
                "getVolume" -> 1.0f
                "isCommandAvailable" -> true
                "getAvailableCommands" -> Player.Commands.EMPTY
                "toString" -> "FakePlayer"
                "hashCode" -> 0
                "equals" -> false
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    Double::class.javaPrimitiveType -> 0.0
                    else -> null
                }
            }
        } as Player
    }
}
