package com.playx.player.jam.net

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.playx.player.MainActivity
import com.playx.player.R
import com.playx.player.jam.friends.JamFirebaseMessagingService
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList

@Immutable
@Serializable
data class ScheduledWatchParty(
    val partyId: String,
    val hostName: String,
    val videoTitle: String,
    val scheduledStartEpochMs: Long,
    val reminderTriggerMs: Long,
    val friendNames: List<String> = emptyList(),
    val isHost: Boolean = false
)

object ScheduledWatchPartyManager {
    const val REMINDER_LEAD_MS: Long = 10L * 60L * 1000L
    const val ACTION_SHOW_REMINDER = "com.playx.player.ACTION_SCHEDULED_PARTY_REMINDER"
    const val EXTRA_PARTY_ID = "extra_party_id"
    const val EXTRA_PARTY_TITLE = "extra_party_title"
    const val EXTRA_PARTY_HOST = "extra_party_host"
    private const val PREFS_NAME = "gx_jam_scheduled_parties"
    private const val KEY_LIST = "parties_json"

    private val json = Json { ignoreUnknownKeys = true }

    fun computeReminderTriggerMs(scheduledStartEpochMs: Long, nowMs: Long = System.currentTimeMillis()): Long? {
        if (scheduledStartEpochMs <= nowMs) return null
        return (scheduledStartEpochMs - REMINDER_LEAD_MS).coerceAtLeast(nowMs)
    }

    fun listScheduledParties(context: Context, nowMs: Long = System.currentTimeMillis()): List<ScheduledWatchParty> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LIST, null) ?: return emptyList()
        val parsed = runCatching { json.decodeFromString<List<ScheduledWatchParty>>(raw) }.getOrDefault(emptyList())
        val active = parsed.filter { it.scheduledStartEpochMs + 3_600_000L >= nowMs }.sortedBy { it.scheduledStartEpochMs }
        if (active.size != parsed.size) {
            prefs.edit().putString(KEY_LIST, json.encodeToString(active)).apply()
        }
        return active
    }

    fun saveAndScheduleReminder(
        context: Context,
        party: ScheduledWatchParty,
        nowMs: Long = System.currentTimeMillis()
    ): ScheduledWatchParty {
        val triggerMs = computeReminderTriggerMs(party.scheduledStartEpochMs, nowMs) ?: party.scheduledStartEpochMs
        val updated = party.copy(reminderTriggerMs = triggerMs)
        val current = CopyOnWriteArrayList(listScheduledParties(context, nowMs).filterNot { it.partyId == updated.partyId })
        current.add(updated)
        val sorted = current.sortedBy { it.scheduledStartEpochMs }.take(24)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, json.encodeToString(sorted))
            .apply()

        scheduleAlarm(context.applicationContext, updated, triggerMs)
        return updated
    }

    private fun scheduleAlarm(context: Context, party: ScheduledWatchParty, triggerMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ScheduledWatchPartyReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
            putExtra(EXTRA_PARTY_ID, party.partyId)
            putExtra(EXTRA_PARTY_TITLE, party.videoTitle)
            putExtra(EXTRA_PARTY_HOST, party.hostName)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            party.partyId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            am.set(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }
}

class ScheduledWatchPartyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ScheduledWatchPartyManager.ACTION_SHOW_REMINDER) return
        val partyId = intent.getStringExtra(ScheduledWatchPartyManager.EXTRA_PARTY_ID) ?: return
        val title = intent.getStringExtra(ScheduledWatchPartyManager.EXTRA_PARTY_TITLE).orEmpty().ifBlank { "Watch party" }
        val host = intent.getStringExtra(ScheduledWatchPartyManager.EXTRA_PARTY_HOST).orEmpty()

        JamFirebaseMessagingService.ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            partyId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = if (host.isNotBlank()) {
            "Starts in 10 minutes with $host: $title"
        } else {
            "Starts in 10 minutes: $title"
        }
        val notif = NotificationCompat.Builder(context, JamFirebaseMessagingService.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Watch party reminder")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(4200 + (partyId.hashCode() and 0xFF), notif)
    }
}
