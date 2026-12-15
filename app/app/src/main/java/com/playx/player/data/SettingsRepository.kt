package com.playx.player.data

import android.content.Context
import android.content.SharedPreferences
import com.playx.player.BuildConfig
import com.playx.player.model.AppThemeMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.HdrMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.ReverbPreset
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.StereoMode
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.SubtitleStyle
import com.playx.player.model.VideoBookmark
import com.playx.player.model.WhisperModelOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists player tuner preferences, gesture flags, subtitle styling, favorites, and per-video resume state.
 */
class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("playx_preferences", Context.MODE_PRIVATE)
    private val resumePrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences("playx_resume_positions", Context.MODE_PRIVATE)
    }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<PlayerSettings> = _settings.asStateFlow()

    private fun loadSettings(): PlayerSettings {
        if (!prefs.getBoolean("subtitle_borderless_v1", false)) {
            prefs.edit()
                .putBoolean("subtitle_bkcolor_enabled", false)
                .putBoolean("subtitle_borderless_v1", true)
                .apply()
        }
        val alignCode = prefs.getInt("subtitle_alignment", SubtitleAlignment.CENTER.code)
        val alignment = SubtitleAlignment.entries.firstOrNull { it.code == alignCode }
            ?: SubtitleAlignment.CENTER
        val decoderName = prefs.getString("default_decoder", DecoderMode.HW.name) ?: DecoderMode.HW.name
        val decoder = DecoderMode.entries.firstOrNull { it.name == decoderName } ?: DecoderMode.HW
        val loopName = prefs.getString("loop_mode", LoopMode.OFF.name) ?: LoopMode.OFF.name
        val loopMode = LoopMode.entries.firstOrNull { it.name == loopName } ?: LoopMode.OFF
        val reverbName = prefs.getString("reverb_preset", ReverbPreset.NONE.name) ?: ReverbPreset.NONE.name
        val reverbPreset = ReverbPreset.entries.firstOrNull { it.name == reverbName } ?: ReverbPreset.NONE
        val stereoCode = prefs.getInt("stereo_mode", StereoMode.STEREO.code)
        val stereoMode = StereoMode.entries.firstOrNull { it.code == stereoCode } ?: StereoMode.STEREO
        val streams = prefs.getString("recent_streams", null)
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val favorites = prefs.getStringSet("favorite_uris", null)?.toSet() ?: emptySet()
        val eqBands = prefs.getString("eq_band_levels", null)
            ?.split(',')
            ?.mapNotNull { it.trim().toShortOrNull() }
            ?.takeIf { it.size == 5 }
            ?: listOf<Short>(0, 0, 0, 0, 0)

        val defaultUa = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)"
        val savedUa = prefs.getString("http_user_agent", defaultUa)
        val resolvedUa = when {
            savedUa.isNullOrBlank() -> defaultUa
            savedUa == "PlayX/2.0 (Android)" || savedUa == "GXPlayer/2.0 (Android)" -> defaultUa
            else -> savedUa
        }

        val rawGestureFlags = prefs.getInt("gestures", GestureFlags.DEFAULT)
        val migratedGestureFlags = if (!prefs.getBoolean("gesture_defaults_v2_migrated", false)) {
            val resolved = if (rawGestureFlags == 13305) {
                GestureFlags.DEFAULT
            } else {
                rawGestureFlags
            }
            prefs.edit()
                .putInt("gestures", resolved)
                .putBoolean("gesture_defaults_v2_migrated", true)
                .apply()
            resolved
        } else {
            rawGestureFlags
        }

        val rawAutoHideDelay = prefs.getInt("interface_auto_hide_delay", 3000)
        val migratedAutoHideDelay = if (!prefs.getBoolean("hud_auto_hide_v2_migrated", false)) {
            val resolved = if (rawAutoHideDelay == 2000) 3000 else rawAutoHideDelay
            prefs.edit()
                .putInt("interface_auto_hide_delay", resolved)
                .putBoolean("hud_auto_hide_v2_migrated", true)
                .apply()
            resolved
        } else {
            rawAutoHideDelay
        }

        return PlayerSettings(
            gestureFlags = migratedGestureFlags,
            dragSeekSpeedSecPerCm = prefs.getFloat("drag_seek_speed", 10.0f),
            doubleTapSeekSeconds = prefs.getInt("navi_move_interval", 10),
            longPressFastSpeed = prefs.getFloat("player_fast_speed", 2.0f),
            autoHideDelayMs = migratedAutoHideDelay,
            resumeEnabled = prefs.getBoolean("resume_enabled", true),
            showRemainingTime = prefs.getBoolean("show_left_time", false),
            audioBoostEnabled = prefs.getBoolean("audio_boost_enabled", true),
            softwareBoostPercent = prefs.getInt("software_boost_percent", 100).coerceIn(0, 200),
            nightModeEnabled = prefs.getBoolean("night_mode_enabled", false),
            nightModeStrength = prefs.getFloat("night_mode_strength", 0.28f),
            defaultDecoderMode = decoder,
            subtitleStyle = SubtitleStyle(
                textSizeSp = prefs.getFloat("subtitle_text_size", 20f).coerceIn(16f, 60f),
                scale = prefs.getFloat("subtitle_scale", 1.0f).coerceIn(0.5f, 5.5f),
                bottomPaddingDp = prefs.getFloat("subtitle_bottom_padding", 36f).coerceIn(0f, 400f),
                textColorArgb = prefs.getLong("subtitle_text_color", 0xFFFFFFFF),
                backgroundEnabled = prefs.getBoolean("subtitle_bkcolor_enabled", false),
                backgroundColorArgb = prefs.getLong("subtitle_bkcolor", 0xAA0A0A0F),
                borderEnabled = prefs.getBoolean("subtitle_border_enabled", true),
                alignment = alignment,
                fadeOut = prefs.getBoolean("subtitle_fadeout", true)
            ),
            preferredSubtitleLanguage = prefs.getString("preferred_subtitle_lang", "") ?: "",
            loopMode = loopMode,
            shuffleEnabled = prefs.getBoolean("shuffle", false),
            lockTarget = prefs.getInt("lock_target", LockTarget.TOUCH),
            eqEnabled = prefs.getBoolean("audio_effects_enabled", false),
            eqPresetName = prefs.getString("eq_preset_name", "Flat") ?: "Flat",
            eqBandLevelsMb = eqBands,
            bassBoostStrength = prefs.getInt("bassboost_strength", 0).coerceIn(0, 1000),
            virtualizerStrength = prefs.getInt("virtualizer_strength", 0).coerceIn(0, 1000),
            reverbPreset = reverbPreset,
            sleepFinishCurrentVideo = prefs.getBoolean("sleep_finish_last_media", false),
            shortcutsEnabled = prefs.getBoolean("shortcuts_enabled", true),
            stereoMode = stereoMode,
            httpUserAgent = resolvedUa,
            libraryViewMode = when (val raw = prefs.getString("library_view_mode", null)) {
                "DETAILS" -> {
                    prefs.edit().putString("library_view_mode", LibraryViewMode.LIST.name).apply()
                    LibraryViewMode.LIST
                }
                "FLEX" -> {
                    prefs.edit().putString("library_view_mode", LibraryViewMode.GRID.name).apply()
                    LibraryViewMode.GRID
                }
                null -> if (prefs.getBoolean("list_grid", false)) LibraryViewMode.GRID else LibraryViewMode.LIST
                else -> LibraryViewMode.entries.firstOrNull { it.name == raw } ?: LibraryViewMode.LIST
            },
            customFolders = prefs.getStringSet("custom_folders", emptySet())?.toSet() ?: emptySet(),
            showHiddenFiles = prefs.getBoolean("show_hidden_files", false),
            sortOrder = when (prefs.getString("sort_order", SortOrder.DATE.name)) {
                "TITLE", "TYPE", "DRIVE_PATH" -> SortOrder.TITLE
                "SIZE", "RESOLUTION" -> SortOrder.SIZE
                "DURATION", "COUNT" -> SortOrder.DURATION
                else -> SortOrder.DATE
            },
            sortReversed = prefs.getBoolean("sort_reversed", false),
            foldersFirst = prefs.getBoolean("folders_first", true),
            recentStreams = streams,
            favoriteUris = favorites,
            lastPlayedUri = prefs.getString("last_played_uri", null),
            reduceMotion = prefs.getBoolean("reduce_motion", false),
            reduceTransparency = prefs.getBoolean("reduce_transparency", false),
            firstPlayGuideSeen = prefs.getBoolean("first_play_guide_seen", false),
            showContinueWatching = prefs.getBoolean("show_continue_watching", true),
            ambientGlowEnabled = prefs.getBoolean("ambient_glow_enabled", true),
            autoRotateToVideo = prefs.getBoolean("auto_rotate_to_video", true),
            themeMode = AppThemeMode.entries.firstOrNull {
                it.name == prefs.getString("theme_mode", AppThemeMode.DARK.name)
            } ?: AppThemeMode.DARK,
            jamDisplayName = prefs.getString("jam_display_name", "Android")?.takeIf { it.isNotBlank() } ?: "Android",
            profileBio = prefs.getString("profile_bio", "")?.take(40) ?: "",
            profileAvatarStyle = ProfileAvatarStyle.entries.firstOrNull {
                it.name == prefs.getString("profile_avatar_style", ProfileAvatarStyle.INITIALS.name)
            } ?: ProfileAvatarStyle.INITIALS,
            profileColorArgb = prefs.getLong("profile_color_argb", 0L),
            accentColorArgb = prefs.getLong("accent_color_argb", 0L),
            jamRelayOnly = prefs.getBoolean("jam_relay_only", false),
            jamHostStreamEnabled = prefs.getBoolean("jam_host_stream_enabled", true),
            jamAutoStreamOnWifi = prefs.getBoolean("jam_auto_stream_on_wifi", false),
            jamDefaultHostOnly = prefs.getBoolean("jam_default_host_only", false),
            jamPauseOnBuffer = prefs.getBoolean("jam_pause_on_buffer", true),
            jamTightSync = prefs.getBoolean("jam_tight_sync", false),
            jamShowReactions = prefs.getBoolean("jam_show_reactions", true),
            jamShowHudChip = prefs.getBoolean("jam_show_hud_chip", true),
            jamCopyrightNoticeAck = prefs.getBoolean("jam_copyright_notice_ack", false),
            jamPresenceEnabled = prefs.getBoolean("jam_presence_enabled", false),
            continueOnOtherDeviceEnabled = prefs.getBoolean("continue_other_device", false),
            recycleBinEnabled = prefs.getBoolean("recycle_bin_enabled", true),
            recycleBinRetentionDays = prefs.getInt("recycle_bin_retention_days", 30).coerceIn(0, 365),
            excludedFolderPaths = prefs.getStringSet("excluded_folder_paths", emptySet())?.toSet() ?: emptySet(),
            statusFolderTreeUris = prefs.getStringSet("status_folder_tree_uris", emptySet())?.toSet() ?: emptySet(),
            hdrMode = runCatching {
                HdrMode.valueOf(prefs.getString("hdr_mode", HdrMode.AUTO.name) ?: HdrMode.AUTO.name)
            }.getOrDefault(HdrMode.AUTO),
            whisperModel = runCatching {
                WhisperModelOption.valueOf(
                    prefs.getString("whisper_model", WhisperModelOption.TINY.name)
                        ?: WhisperModelOption.TINY.name
                )
            }.getOrDefault(WhisperModelOption.TINY),
            whisperTranslateToEnglish = prefs.getBoolean("whisper_translate_english", false)
        )
    }

    fun updateSettings(transform: (PlayerSettings) -> PlayerSettings) {
        val current = _settings.value
        val updated = transform(current)
        if (updated == current) return
        _settings.value = updated
        prefs.edit().apply {
            putInt("gestures", updated.gestureFlags)
            putFloat("drag_seek_speed", updated.dragSeekSpeedSecPerCm)
            putInt("navi_move_interval", updated.doubleTapSeekSeconds)
            putFloat("player_fast_speed", updated.longPressFastSpeed)
            putInt("interface_auto_hide_delay", updated.autoHideDelayMs)
            putBoolean("hud_auto_hide_v2_migrated", true)
            putBoolean("gesture_defaults_v2_migrated", true)
            putBoolean("resume_enabled", updated.resumeEnabled)
            putBoolean("show_left_time", updated.showRemainingTime)
            putBoolean("audio_boost_enabled", updated.audioBoostEnabled)
            putInt("software_boost_percent", updated.softwareBoostPercent.coerceIn(0, 200))
            putBoolean("night_mode_enabled", updated.nightModeEnabled)
            putFloat("night_mode_strength", updated.nightModeStrength)
            putString("default_decoder", updated.defaultDecoderMode.name)
            putFloat("subtitle_text_size", updated.subtitleStyle.textSizeSp)
            putFloat("subtitle_scale", updated.subtitleStyle.scale)
            putFloat("subtitle_bottom_padding", updated.subtitleStyle.bottomPaddingDp)
            putLong("subtitle_text_color", updated.subtitleStyle.textColorArgb)
            putBoolean("subtitle_bkcolor_enabled", updated.subtitleStyle.backgroundEnabled)
            putLong("subtitle_bkcolor", updated.subtitleStyle.backgroundColorArgb)
            putBoolean("subtitle_border_enabled", updated.subtitleStyle.borderEnabled)
            putInt("subtitle_alignment", updated.subtitleStyle.alignment.code)
            putBoolean("subtitle_fadeout", updated.subtitleStyle.fadeOut)
            putString("preferred_subtitle_lang", updated.preferredSubtitleLanguage)
            putString("loop_mode", updated.loopMode.name)
            putBoolean("shuffle", updated.shuffleEnabled)
            putInt("lock_target", updated.lockTarget)
            putBoolean("audio_effects_enabled", updated.eqEnabled)
            putString("eq_preset_name", updated.eqPresetName)
            putString("eq_band_levels", updated.eqBandLevelsMb.joinToString(","))
            putInt("bassboost_strength", updated.bassBoostStrength)
            putInt("virtualizer_strength", updated.virtualizerStrength)
            putString("reverb_preset", updated.reverbPreset.name)
            putBoolean("sleep_finish_last_media", updated.sleepFinishCurrentVideo)
            putBoolean("shortcuts_enabled", updated.shortcutsEnabled)
            putInt("stereo_mode", updated.stereoMode.code)
            putString("http_user_agent", updated.httpUserAgent)
            putString("library_view_mode", updated.libraryViewMode.name)
            putStringSet("custom_folders", updated.customFolders)
            putBoolean("list_grid", updated.libraryViewMode == LibraryViewMode.GRID)
            putBoolean("show_hidden_files", updated.showHiddenFiles)
            putString("sort_order", updated.sortOrder.name)
            putBoolean("sort_reversed", updated.sortReversed)
            putBoolean("folders_first", updated.foldersFirst)
            putString("recent_streams", updated.recentStreams.take(12).joinToString("\n"))
            putStringSet("favorite_uris", updated.favoriteUris)
            putString("last_played_uri", updated.lastPlayedUri)
            putBoolean("reduce_motion", updated.reduceMotion)
            putBoolean("reduce_transparency", updated.reduceTransparency)
            putBoolean("first_play_guide_seen", updated.firstPlayGuideSeen)
            putBoolean("show_continue_watching", updated.showContinueWatching)
            putBoolean("ambient_glow_enabled", updated.ambientGlowEnabled)
            putBoolean("auto_rotate_to_video", updated.autoRotateToVideo)
            putString("theme_mode", updated.themeMode.name)
            putString("jam_display_name", updated.jamDisplayName.trim().ifBlank { "Android" })
            putString("profile_bio", updated.profileBio.trim().take(40))
            putString("profile_avatar_style", updated.profileAvatarStyle.name)
            putLong("profile_color_argb", updated.profileColorArgb)
            putLong("accent_color_argb", updated.accentColorArgb)
            putBoolean("jam_relay_only", updated.jamRelayOnly)
            putBoolean("jam_host_stream_enabled", updated.jamHostStreamEnabled)
            putBoolean("jam_auto_stream_on_wifi", updated.jamAutoStreamOnWifi)
            putBoolean("jam_default_host_only", updated.jamDefaultHostOnly)
            putBoolean("jam_pause_on_buffer", updated.jamPauseOnBuffer)
            putBoolean("jam_tight_sync", updated.jamTightSync)
            putBoolean("jam_show_reactions", updated.jamShowReactions)
            putBoolean("jam_show_hud_chip", updated.jamShowHudChip)
            putBoolean("jam_copyright_notice_ack", updated.jamCopyrightNoticeAck)
            putBoolean("jam_presence_enabled", updated.jamPresenceEnabled)
            putBoolean("continue_other_device", updated.continueOnOtherDeviceEnabled)
            putString("hdr_mode", updated.hdrMode.name)
            putString("whisper_model", updated.whisperModel.name)
            putBoolean("whisper_translate_english", updated.whisperTranslateToEnglish)
            putBoolean("recycle_bin_enabled", updated.recycleBinEnabled)
            putInt("recycle_bin_retention_days", updated.recycleBinRetentionDays)
            putStringSet("excluded_folder_paths", updated.excludedFolderPaths)
            putStringSet("status_folder_tree_uris", updated.statusFolderTreeUris)
            apply()
        }
    }

    fun toggleFavorite(uriKey: String) {
        updateSettings { cur ->
            val next = if (uriKey in cur.favoriteUris) cur.favoriteUris - uriKey else cur.favoriteUris + uriKey
            cur.copy(favoriteUris = next)
        }
    }

    fun addCustomFolder(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        updateSettings { cur ->
            cur.copy(customFolders = cur.customFolders + clean)
        }
    }

    fun removeCustomFolder(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        updateSettings { cur ->
            cur.copy(customFolders = cur.customFolders - clean)
        }
    }

    fun addRecentStream(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        updateSettings { cur ->
            cur.copy(recentStreams = (listOf(clean) + cur.recentStreams.filterNot { it == clean }).take(12))
        }
    }

    fun clearRecentStreams() {
        updateSettings { it.copy(recentStreams = emptyList()) }
    }

    fun getBookmarks(uriKey: String): List<VideoBookmark> {
        val raw = resumePrefs.getString("bm_$uriKey", null) ?: return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val sep = line.indexOf('|')
            if (sep <= 0) return@mapNotNull null
            val pos = line.substring(0, sep).toLongOrNull() ?: return@mapNotNull null
            val label = line.substring(sep + 1)
            VideoBookmark(pos, label)
        }.sortedBy { it.positionMs }
    }

    fun saveBookmarks(uriKey: String, bookmarks: List<VideoBookmark>) {
        val encoded = bookmarks.sortedBy { it.positionMs }.joinToString("\n") { "${it.positionMs}|${it.label.replace("\n", " ")}" }
        resumePrefs.edit().putString("bm_$uriKey", encoded).apply()
    }

    fun toggleGestureFlag(flag: Int) {
        updateSettings { current ->
            val nextFlags = current.gestureFlags xor flag
            current.copy(gestureFlags = nextFlags)
        }
    }

    fun setLastPlayedUri(uriKey: String) {
        if (uriKey.isBlank()) return
        if (_settings.value.lastPlayedUri == uriKey) return
        updateSettings { it.copy(lastPlayedUri = uriKey) }
    }

    fun syncLastPlayedFromPreferences() {
        val latest = prefs.getString("last_played_uri", null)
        if (_settings.value.lastPlayedUri != latest) {
            _settings.value = _settings.value.copy(lastPlayedUri = latest)
        }
    }

    fun saveResumePosition(uriKey: String, positionMs: Long, durationMs: Long, title: String? = null) {
        val persisted = if (durationMs > 0L && positionMs >= durationMs - 2500L) 0L else positionMs.coerceAtLeast(0L)
        resumePrefs.edit().apply {
            if (persisted == 0L) remove(uriKey) else putLong(uriKey, persisted)
        }.apply()
        if (_settings.value.lastPlayedUri != uriKey) {
            setLastPlayedUri(uriKey)
        }
        com.playx.player.widget.ContinueWatchingWidgetStore.recordPlaybackProgress(
            context = appContext,
            uriKey = uriKey,
            title = title,
            positionMs = persisted,
            durationMs = durationMs
        )
        com.playx.player.widget.ContinueWatchingWidgetStore.enqueueRefresh(appContext)
    }

    fun getResumePosition(uriKey: String): Long = resumePrefs.getLong(uriKey, 0L)

    fun getAllResumePositions(): Map<String, Long> {
        val raw = resumePrefs.all
        if (raw.isEmpty()) return emptyMap()
        val out = HashMap<String, Long>(raw.size)
        for ((k, v) in raw) {
            if (v is Long && v > 0L) {
                out[k] = v
            }
        }
        return out
    }

    companion object {
        /**
         * Piecewise auto-hide delay mapping matching MX Player `uao.c(int)`.
         */
        fun autoHideMsForStep(step: Int): Int {
            val s = step.coerceIn(0, 23)
            return when {
                s <= 8 -> s * 500 + 1000
                s - 8 <= 5 -> (s - 8) * 1000 + 5000
                else -> (s - 13) * 5000 + 10000
            }
        }

        fun stepForAutoHideMs(ms: Int): Int {
            return when {
                ms <= 5000 -> ((ms - 1000) / 500).coerceIn(0, 8)
                ms <= 10000 -> (((ms - 5000) / 1000) + 8).coerceIn(9, 13)
                else -> (((ms - 10000) / 5000) + 13).coerceIn(14, 23)
            }
        }
    }
}
