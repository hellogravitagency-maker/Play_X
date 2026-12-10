package com.playx.player.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment as GlanceAlignment
import androidx.glance.layout.Box as GlanceBox
import androidx.glance.layout.Column as GlanceColumn
import androidx.glance.layout.Row as GlanceRow
import androidx.glance.layout.Spacer as GlanceSpacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth as glanceFillMaxWidth
import androidx.glance.layout.height as glanceHeight
import androidx.glance.layout.padding as glancePadding
import androidx.glance.text.FontWeight as GlanceFontWeight
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import com.playx.player.MainActivity
import com.playx.player.PlayerActivity
import com.playx.player.data.MediaRepository
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class ContinueWidgetItem(
    val uri: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long = 0L
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

object ContinueWatchingWidgetStore {
    private const val PREFS_NAME = "playx_widget_continue"
    private const val KEY_ITEMS_JSON = "items_json"
    private const val MAX_ITEMS = 3
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recordPlaybackProgress(
        context: Context,
        uriKey: String,
        title: String?,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = readStoredItems(prefs.getString(KEY_ITEMS_JSON, null)).toMutableList()
        current.removeAll { it.uri == uriKey }

        val finished = durationMs > 0L && positionMs >= durationMs - 2500L
        if (!finished && positionMs > 1000L) {
            val resolvedTitle = title?.trim()?.takeIf { it.isNotEmpty() }
                ?: Uri.parse(uriKey).lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.ifBlank { "Video" }
                ?: "Video"
            current.add(
                0,
                ContinueWidgetItem(
                    uri = uriKey,
                    title = resolvedTitle,
                    positionMs = positionMs,
                    durationMs = durationMs.coerceAtLeast(0L),
                    updatedAtMs = nowMs
                )
            )
        }
        val trimmed = current
            .sortedByDescending { it.updatedAtMs }
            .take(MAX_ITEMS)
        prefs.edit().putString(KEY_ITEMS_JSON, encodeItems(trimmed)).apply()
    }

    fun getTopItems(context: Context, limit: Int = MAX_ITEMS): List<ContinueWidgetItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = readStoredItems(prefs.getString(KEY_ITEMS_JSON, null))
            .filter { it.positionMs > 1000L && it.uri.isNotBlank() }
            .sortedByDescending { it.updatedAtMs }
            .take(limit)
        if (stored.size >= limit) return stored

        val merged = LinkedHashMap<String, ContinueWidgetItem>()
        stored.forEach { merged[it.uri] = it }

        // Backfill from indexed MediaRepository snapshot if fewer than 3 entries were recorded directly
        val repoItems = kotlinx.coroutines.runBlocking {
            runCatching {
                MediaRepository(
                    context,
                    com.playx.player.data.SettingsRepository(context)
                ).loadCachedSnapshot()
            }.getOrDefault(emptyList())
        }
        repoItems
            .asSequence()
            .filter { it.resumePositionMs > 1000L }
            .sortedByDescending { it.dateModifiedSec }
            .forEach { video ->
                val uriStr = video.uri.toString()
                if (!merged.containsKey(uriStr) && merged.size < limit) {
                    merged[uriStr] = ContinueWidgetItem(
                        uri = uriStr,
                        title = video.title,
                        positionMs = video.resumePositionMs,
                        durationMs = video.durationMs,
                        updatedAtMs = video.dateModifiedSec * 1000L
                    )
                }
            }
        return merged.values.take(limit)
    }

    fun buildResumeIntent(context: Context, item: ContinueWidgetItem): Intent =
        Intent(context, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(item.uri)
            putExtra(PlayerActivity.EXTRA_URI, item.uri)
            putExtra(PlayerActivity.EXTRA_TITLE, item.title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun enqueueRefresh(context: Context) {
        val appCtx = context.applicationContext
        widgetScope.launch {
            runCatching {
                ContinueWatchingWidget().updateAll(appCtx)
            }
        }
    }

    internal fun encodeItems(items: List<ContinueWidgetItem>): String {
        val arr = JSONArray()
        items.take(MAX_ITEMS).forEach { it ->
            arr.put(
                JSONObject().apply {
                    put("uri", it.uri)
                    put("title", it.title)
                    put("pos", it.positionMs)
                    put("dur", it.durationMs)
                    put("ts", it.updatedAtMs)
                }
            )
        }
        return arr.toString()
    }

    internal fun readStoredItems(raw: String?): List<ContinueWidgetItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<ContinueWidgetItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uri = o.optString("uri")
                val title = o.optString("title")
                val pos = o.optLong("pos", 0L)
                val dur = o.optLong("dur", 0L)
                val ts = o.optLong("ts", 0L)
                if (uri.isNotBlank() && pos > 1000L) {
                    list.add(ContinueWidgetItem(uri, title.ifBlank { "Video" }, pos, dur, ts))
                }
            }
            list
        }.getOrDefault(emptyList())
    }
}

class ContinueWatchingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = ContinueWatchingWidgetStore.getTopItems(context, limit = 3)
        provideContent {
            ContinueWatchingGlanceContent(context = context, items = items)
        }
    }
}

class ContinueWatchingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ContinueWatchingWidget()
}

@Composable
fun ContinueWatchingGlanceContent(
    context: Context,
    items: List<ContinueWidgetItem>
) {
    val bg = ColorProvider(day = GxTokens.Colors.Light.surface, night = GxTokens.Colors.Dark.surface)
    val rowBg = ColorProvider(day = GxTokens.Colors.Light.background, night = GxTokens.Colors.Dark.elevatedSurface)
    val label = ColorProvider(day = GxTokens.Colors.Light.label, night = GxTokens.Colors.Dark.label)
    val secondary = ColorProvider(day = GxTokens.Colors.Light.secondaryLabel, night = GxTokens.Colors.Dark.secondaryLabel)
    val track = ColorProvider(day = GxTokens.Colors.Light.separator, night = GxTokens.Colors.Dark.separator)

    GlanceColumn(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(GxTokens.Radius.card)
            .glancePadding(GxTokens.Spacing.s16)
    ) {
        GlanceRow(
            modifier = GlanceModifier.glanceFillMaxWidth(),
            verticalAlignment = GlanceAlignment.CenterVertically
        ) {
            GlanceText(
                text = "Continue watching",
                style = GlanceTextStyle(
                    color = label,
                    fontSize = GxTokens.Type.headlineSize,
                    fontWeight = GlanceFontWeight.Bold
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1
            )
            if (items.isNotEmpty()) {
                GlanceText(
                    text = "${items.size}",
                    style = GlanceTextStyle(
                        color = secondary,
                        fontSize = GxTokens.Type.footnoteSize,
                        fontWeight = GlanceFontWeight.Medium
                    )
                )
            }
        }

        GlanceSpacer(GlanceModifier.glanceHeight(GxTokens.Spacing.s8))

        if (items.isEmpty()) {
            val openLibraryIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            GlanceBox(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(rowBg)
                    .cornerRadius(GxTokens.Radius.chip)
                    .clickable(actionStartActivity(openLibraryIntent))
                    .glancePadding(GxTokens.Spacing.s12),
                contentAlignment = GlanceAlignment.CenterStart
            ) {
                GlanceText(
                    text = "No videos in progress. Open library",
                    style = GlanceTextStyle(
                        color = secondary,
                        fontSize = GxTokens.Type.subheadSize
                    )
                )
            }
        } else {
            items.take(3).forEachIndexed { idx, item ->
                val resumeIntent = ContinueWatchingWidgetStore.buildResumeIntent(context, item)
                GlanceColumn(
                    modifier = GlanceModifier
                        .glanceFillMaxWidth()
                        .background(rowBg)
                        .cornerRadius(GxTokens.Radius.chip)
                        .clickable(actionStartActivity(resumeIntent))
                        .glancePadding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                ) {
                    GlanceRow(
                        modifier = GlanceModifier.glanceFillMaxWidth(),
                        verticalAlignment = GlanceAlignment.CenterVertically
                    ) {
                        GlanceText(
                            text = item.title,
                            style = GlanceTextStyle(
                                color = label,
                                fontSize = GxTokens.Type.subheadSize,
                                fontWeight = GlanceFontWeight.Medium
                            ),
                            modifier = GlanceModifier.defaultWeight(),
                            maxLines = 1
                        )
                        val progressText = if (item.durationMs > 0L) {
                            "${formatTimeMs(item.positionMs)} · ${item.progressPercent}%"
                        } else {
                            formatTimeMs(item.positionMs)
                        }
                        GlanceText(
                            text = progressText,
                            style = GlanceTextStyle(
                                color = secondary,
                                fontSize = GxTokens.Type.captionSize
                            ),
                            maxLines = 1
                        )
                    }
                    GlanceSpacer(GlanceModifier.glanceHeight(GxTokens.Spacing.s4))
                    LinearProgressIndicator(
                        progress = item.progressFraction,
                        modifier = GlanceModifier
                            .glanceFillMaxWidth()
                            .glanceHeight(GxTokens.Size.progressBar),
                        color = label,
                        backgroundColor = track
                    )
                }
                if (idx < items.take(3).lastIndex) {
                    GlanceSpacer(GlanceModifier.glanceHeight(GxTokens.Spacing.s6))
                }
            }
        }
    }
}

/**
 * In-app Jetpack Compose preview card matching the Continue watching home-screen widget layout,
 * rendered inside the debug Component Gallery.
 */
@Composable
fun ContinueWatchingWidgetPreviewCard(
    items: List<ContinueWidgetItem>,
    onResumeItem: (ContinueWidgetItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    GravitBentoCard(cornerRadius = GxTokens.Radius.card, modifier = modifier.testTag("widget_preview_card")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GxTokens.Spacing.s16),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Continue watching", style = GxType.Headline, color = GravitTextPrimary)
                Text("${items.take(3).size}", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
            }
            if (items.isEmpty()) {
                Text(
                    text = "No videos in progress. Open library",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible
                )
            } else {
                items.take(3).forEachIndexed { idx, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(RoundedCornerShape(GxTokens.Radius.chip))
                            .background(GravitElevated)
                            .clickable { onResumeItem(item) }
                            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                            .testTag("widget_preview_item_$idx"),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.title,
                                style = GxType.Subhead,
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (item.durationMs > 0L) "${formatTimeMs(item.positionMs)} · ${item.progressPercent}%" else formatTimeMs(item.positionMs),
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(GxTokens.Size.progressBar)
                                .clip(CircleShape)
                                .background(GravitBorderSubtle)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(item.progressFraction.coerceAtLeast(0.02f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(GravitTextPrimary)
                            )
                        }
                    }
                }
            }
        }
    }
}
