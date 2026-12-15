package com.playx.player.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.playx.player.BuildConfig

/**
 * Exact gesture bitmask flags extracted from MX Player (`uao.a`, `lhh.p`, `SkinViewInflater`).
 */
object GestureFlags {
    const val ZOOM = 1 shl 0                     // 1
    const val PAN = 1 shl 1                      // 2
    const val ZOOM_PAN = 1 shl 2                 // 4
    const val SEEK = 1 shl 3                     // 8
    const val VOLUME = 1 shl 4                   // 16
    const val BRIGHTNESS = 1 shl 5               // 32
    const val DOUBLE_TAP_PLAY_PAUSE = 1 shl 6    // 64
    const val SUBTITLE_SCROLL = 1 shl 7          // 128
    const val SUBTITLE_ZOOM = 1 shl 8            // 256
    const val SUBTITLE_UP_DOWN = 1 shl 9         // 512
    const val DOUBLE_TAP_ZOOM = 1 shl 10         // 1024
    const val PLAYBACK_SPEED = 1 shl 11          // 2048
    const val DOUBLE_TAP_FF_RW = 1 shl 12        // 4096
    const val LONG_PRESS_FAST_SPEED = 1 shl 13   // 8192

    const val DEFAULT = 13049                    // 1|8|16|32|128|512|4096|8192 (PLAYBACK_SPEED & SUBTITLE_ZOOM off by default)
}

enum class LibraryCategory(val label: String) {
    ALL("All"),
    WATCHING("Watching"),
    FAVORITES("Favorites")
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    WHITE("White"),
    DARK("Black")
}

enum class ProfileAvatarStyle(val label: String) {
    INITIALS("Initials"),
    CINEMA("Cinema"),
    AUDIO("Audio"),
    STAR("Star"),
    SPARK("Spark"),
    BOLT("Bolt")
}

enum class DecoderMode(val label: String, val description: String) {
    AUTO("AUTO", "Automatic HW with SW fallback"),
    HW("HW", "Hardware MediaCodec decoder"),
    HW_PLUS("HW+", "Hardware+ with enhanced audio boost"),
    SW("SW", "Software decoder preference")
}

enum class HdrMode(val label: String) {
    AUTO("Auto"),
    PASSTHROUGH("Passthrough"),
    TONE_MAP_SDR("Tone-map SDR")
}

enum class WhisperModelOption(
    val id: String,
    val label: String,
    val sizeLabel: String,
    val sizeBytes: Long,
    val filename: String
) {
    TINY("tiny", "Tiny", "75 MB", 77_704_715L, "ggml-tiny.bin"),
    BASE("base", "Base", "142 MB", 147_951_465L, "ggml-base.bin");

    val pickerLabel: String get() = "$label ($sizeLabel)"
}

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Crop"),
    STRETCH("Stretch"),
    ORIGINAL("100%"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    RATIO_21_9("21:9")
}

enum class ScreenOrientationMode(val label: String) {
    AUTO("Auto"),
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait")
}

enum class StereoMode(val code: Int, val label: String) {
    STEREO(0, "Stereo"),
    MONO(1, "Mono"),
    REVERSE_STEREO(2, "Reverse L/R")
}

@Immutable
data class VideoChapter(
    val startMs: Long,
    val endMs: Long,
    val title: String
)

private val INTRO_OP_TOKEN_REGEX = Regex("""^op\d*$""")
private val NON_WORD_SPLIT_REGEX = Regex("""[^a-z0-9]+""")

/**
 * Matches chapters whose title indicates an opening / intro sequence (`intro`, `opening`, or `OP`).
 */
fun isIntroChapterTitle(title: String): Boolean {
    val norm = title.trim().lowercase()
    if (norm.isEmpty()) return false
    if (norm.contains("intro") || norm.contains("opening")) return true
    return norm.split(NON_WORD_SPLIT_REGEX).any { token ->
        token.isNotEmpty() && INTRO_OP_TOKEN_REGEX.matches(token)
    }
}

fun activeIntroChapter(
    chapters: List<VideoChapter>,
    positionMs: Long,
    durationMs: Long
): VideoChapter? {
    if (chapters.isEmpty() || positionMs < 0L) return null
    for (idx in chapters.indices) {
        val ch = chapters[idx]
        val nextStart = chapters.getOrNull(idx + 1)?.startMs
        val effectiveEnd = when {
            ch.endMs > ch.startMs -> ch.endMs
            nextStart != null && nextStart > ch.startMs -> nextStart
            durationMs > ch.startMs -> durationMs
            else -> ch.startMs
        }
        if (effectiveEnd <= ch.startMs + 300L) continue
        if (positionMs in ch.startMs until effectiveEnd && isIntroChapterTitle(ch.title)) {
            return ch.copy(endMs = effectiveEnd)
        }
    }
    return null
}

@Immutable
data class VideoBookmark(
    val positionMs: Long,
    val label: String
)

enum class LibraryViewMode(val label: String) {
    LIST("List"),
    GRID("Grid")
}

enum class SortOrder(val label: String) {
    TITLE("Name"),
    DATE("Date"),
    SIZE("Size"),
    DURATION("Duration");

    fun directionLabels(): Pair<String, String> = when (this) {
        TITLE -> "A → Z" to "Z → A"
        DATE -> "Newest" to "Oldest"
        SIZE -> "Largest" to "Smallest"
        DURATION -> "Longest" to "Shortest"
    }
}

@Immutable
data class StorageVolumeSummary(
    val rootPath: String,
    val label: String,
    val folderCount: Int,
    val videoCount: Int,
    val totalSizeBytes: Long,
    val hasNew: Boolean
)

@Immutable
data class ExplorerSubfolder(
    val path: String,
    val name: String,
    val nestedFolderCount: Int,
    val videoCount: Int,
    val totalSizeBytes: Long,
    val latestModifiedSec: Long,
    val hasNew: Boolean,
    val childCount: Int = nestedFolderCount + videoCount,
    val isHidden: Boolean = false
)

enum class ExplorerFileKind(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGE("Image"),
    SUBTITLE("Subtitle"),
    DOCUMENT("Document"),
    ARCHIVE("Archive"),
    APK("Installer"),
    OTHER("File")
}

@Immutable
data class ExplorerFileItem(
    val path: String,
    val name: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedSec: Long,
    val kind: ExplorerFileKind,
    val isHidden: Boolean = false,
    val matchedVideo: VideoItem? = null
)

@Immutable
data class ExplorerDirectorySnapshot(
    val dirPath: String,
    val subfolders: List<ExplorerSubfolder>,
    val files: List<ExplorerFileItem>,
    val isReadable: Boolean,
    val totalEntries: Int
)

@Immutable
data class DeviceStorageVolume(
    val rootPath: String,
    val label: String,
    val isInternal: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val videoCount: Int = 0,
    val folderCount: Int = 0
)

enum class LoopMode(val label: String) {
    OFF("Loop Off"),
    ONE("Loop One"),
    ALL("Loop All")
}

enum class ReverbPreset(val presetId: Short, val label: String) {
    NONE(0, "None"),
    SMALL_ROOM(1, "Small Room"),
    MEDIUM_ROOM(2, "Medium Room"),
    LARGE_ROOM(3, "Large Room"),
    MEDIUM_HALL(4, "Medium Hall"),
    LARGE_HALL(5, "Large Hall"),
    PLATE(6, "Plate")
}

object LockTarget {
    const val TOUCH = 1
    const val ROTATION = 2
    const val BOTH = TOUCH or ROTATION
}

@Immutable
data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

enum class SubtitleAlignment(val code: Int, val label: String) {
    LEFT(1, "Left"),
    CENTER(3, "Center"),
    RIGHT(5, "Right")
}

@Immutable
data class VideoItem(
    val id: Long,
    val title: String,
    val displayName: String,
    val uri: Uri,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateModifiedSec: Long,
    val mimeType: String,
    val subtitleUri: Uri? = null,
    val resumePositionMs: Long = 0L,
    val isBuiltInSample: Boolean = false
) {
    val resolutionLabel: String
        get() = when {
            height >= 2160 || width >= 3840 -> "4K"
            height >= 1440 -> "1440p"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 480 -> "480p"
            width > 0 && height > 0 -> "${height}p"
            else -> "HD"
        }
}

@Immutable
data class VideoFolder(
    val name: String,
    val path: String,
    val videos: List<VideoItem>,
    val totalDurationMs: Long = videos.sumOf { it.durationMs },
    val totalSizeBytes: Long = videos.sumOf { it.sizeBytes },
    val latestModifiedSec: Long = videos.maxOfOrNull { it.dateModifiedSec } ?: 0L,
    val hasNew: Boolean = false
)

@Immutable
data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Immutable
data class SubtitleStyle(
    val textSizeSp: Float = 20f,
    val scale: Float = 1.0f,
    val bottomPaddingDp: Float = 36f,
    val textColorArgb: Long = 0xFFFFFFFF,
    val backgroundEnabled: Boolean = false,
    val backgroundColorArgb: Long = 0xAA0A0A0F,
    val borderEnabled: Boolean = true,
    val alignment: SubtitleAlignment = SubtitleAlignment.CENTER,
    val fadeOut: Boolean = true
)

@Immutable
data class PlayerSettings(
    val gestureFlags: Int = GestureFlags.DEFAULT,
    val dragSeekSpeedSecPerCm: Float = 10.0f,
    val doubleTapSeekSeconds: Int = 10,
    val longPressFastSpeed: Float = 2.0f,
    val autoHideDelayMs: Int = 3000,
    val resumeEnabled: Boolean = true,
    val showRemainingTime: Boolean = false,
    val audioBoostEnabled: Boolean = true,
    val softwareBoostPercent: Int = 100,
    val nightModeEnabled: Boolean = false,
    val nightModeStrength: Float = 0.28f,
    val defaultDecoderMode: DecoderMode = DecoderMode.HW,
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val preferredSubtitleLanguage: String = "",
    val loopMode: LoopMode = LoopMode.OFF,
    val shuffleEnabled: Boolean = false,
    val lockTarget: Int = LockTarget.TOUCH,
    val eqEnabled: Boolean = false,
    val eqPresetName: String = "Flat",
    val eqBandLevelsMb: List<Short> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val reverbPreset: ReverbPreset = ReverbPreset.NONE,
    val sleepFinishCurrentVideo: Boolean = false,
    val shortcutsEnabled: Boolean = true,
    val stereoMode: StereoMode = StereoMode.STEREO,
    val httpUserAgent: String = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
    val libraryViewMode: LibraryViewMode = LibraryViewMode.LIST,
    val customFolders: Set<String> = emptySet(),
    val showHiddenFiles: Boolean = false,
    val sortOrder: SortOrder = SortOrder.DATE,
    val sortReversed: Boolean = false,
    val foldersFirst: Boolean = true,
    val recentStreams: List<String> = emptyList(),
    val favoriteUris: Set<String> = emptySet(),
    val lastPlayedUri: String? = null,
    val reduceMotion: Boolean = false,
    val reduceTransparency: Boolean = false,
    val ambientGlowEnabled: Boolean = true,
    val autoRotateToVideo: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val jamDisplayName: String = "Android",
    val profileBio: String = "",
    val profileAvatarStyle: ProfileAvatarStyle = ProfileAvatarStyle.INITIALS,
    val profileColorArgb: Long = 0L,
    val accentColorArgb: Long = 0L,
    val jamRelayOnly: Boolean = false,
    val jamHostStreamEnabled: Boolean = true,
    val jamAutoStreamOnWifi: Boolean = false,
    val jamDefaultHostOnly: Boolean = false,
    val jamPauseOnBuffer: Boolean = true,
    val jamTightSync: Boolean = false,
    val jamShowReactions: Boolean = true,
    val jamShowHudChip: Boolean = true,
    val jamCopyrightNoticeAck: Boolean = false,
    val jamPresenceEnabled: Boolean = false,
    val continueOnOtherDeviceEnabled: Boolean = false,
    val hdrMode: HdrMode = HdrMode.AUTO,
    val whisperModel: WhisperModelOption = WhisperModelOption.TINY,
    val whisperTranslateToEnglish: Boolean = false,
    val firstPlayGuideSeen: Boolean = false,
    val showContinueWatching: Boolean = true,
    val recycleBinEnabled: Boolean = true,
    val recycleBinRetentionDays: Int = 30,
    val excludedFolderPaths: Set<String> = emptySet(),
    val statusFolderTreeUris: Set<String> = emptySet()
)

@Immutable
data class ABLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val enabled: Boolean = false
) {
    val isActive: Boolean get() = enabled && pointAMs != null && pointBMs != null && pointBMs > pointAMs
}

@Immutable
data class EqualizerPreset(
    val name: String,
    val bandLevelsMb: List<Short>
)

@Immutable
data class EqualizerState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val bandCount: Int = 5,
    val minBandLevelMb: Short = -1500,
    val maxBandLevelMb: Short = 1500,
    val centerFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val bandLevelsMb: List<Short> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val reverbPreset: ReverbPreset = ReverbPreset.NONE,
    val softwareBoostPercent: Int = 100,
    val selectedPreset: String = "Flat"
)
