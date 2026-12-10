package com.playx.player.jam.friends

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.playx.player.MainActivity
import com.playx.player.R
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.PendingFriendInvite
import com.playx.player.jam.domain.PresenceHeartbeatPayload
import com.playx.player.jam.domain.ScheduledPartyPayload
import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.net.JamLogger
import com.playx.player.jam.net.ScheduledWatchParty
import com.playx.player.jam.net.ScheduledWatchPartyManager
import com.playx.player.jam.net.SupabaseSignaling
import com.playx.player.jam.net.fromB64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Shared in-process bus for incoming decrypted friend Jam invites (60 s accept/decline dialog).
 */
object JamInviteBus {
    private val _pendingInvite = MutableStateFlow<PendingFriendInvite?>(null)
    val pendingInvite: StateFlow<PendingFriendInvite?> = _pendingInvite.asStateFlow()

    private val _onlineFriends = MutableStateFlow<Map<String, Long>>(emptyMap())
    val onlineFriends: StateFlow<Map<String, Long>> = _onlineFriends.asStateFlow()

    fun markFriendOnline(friendId: String, seenAtMs: Long = System.currentTimeMillis()) {
        val cleanId = friendId.trim()
        if (cleanId.isEmpty()) return
        _onlineFriends.value = _onlineFriends.value.toMutableMap().apply {
            this[cleanId] = seenAtMs
        }
    }

    fun markFriendOffline(friendId: String) {
        val cleanId = friendId.trim()
        if (cleanId in _onlineFriends.value) {
            _onlineFriends.value = _onlineFriends.value.toMutableMap().apply {
                remove(cleanId)
            }
        }
    }

    fun pruneStalePresence(nowMs: Long = System.currentTimeMillis()) {
        val filtered = _onlineFriends.value.filterValues { ts ->
            FriendInviteValidator.isPresenceOnline(ts, nowMs)
        }
        if (filtered.size != _onlineFriends.value.size) {
            _onlineFriends.value = filtered
        }
    }

    fun isOnline(friendId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val ts = _onlineFriends.value[friendId] ?: return false
        return FriendInviteValidator.isPresenceOnline(ts, nowMs)
    }

    fun clearOnlinePresence() {
        _onlineFriends.value = emptyMap()
    }

    fun publish(invite: PendingFriendInvite) {
        _pendingInvite.value = invite
    }

    fun clear(inviteId: String? = null) {
        if (inviteId == null || _pendingInvite.value?.inviteId == inviteId) {
            _pendingInvite.value = null
        }
    }
}

/**
 * Receives data-only FCM notifications (`type = gx_jam_invite`, `inviteId`), fetches the sealed
 * ciphertext via Supabase `fetch-invite`, opens & verifies Ed25519 signature inside Rust, and
 * posts a heads-up notification on `"GX Jam invites"` + publishes to [JamInviteBus].
 */
class JamFirebaseMessagingService : FirebaseMessagingService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        scope.launch {
            registerDeviceMailbox(applicationContext, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val type = message.data["type"] ?: return
        if (type != "gx_jam_invite") return
        val inviteId = message.data["inviteId"]?.trim().orEmpty()
        if (inviteId.isBlank()) return

        scope.launch {
            fetchDecryptAndNotify(applicationContext, inviteId)
        }
    }

    companion object {
        const val CHANNEL_ID = "gx_jam_invites"
        const val CHANNEL_NAME = "GX Jam invites"
        const val ACTION_ACCEPT_INVITE = "com.playx.player.ACTION_ACCEPT_JAM_INVITE"
        const val ACTION_DECLINE_INVITE = "com.playx.player.ACTION_DECLINE_JAM_INVITE"
        const val EXTRA_INVITE_ID = "extra_invite_id"
        private const val INVITE_NOTIFICATION_ID = 4102

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "End-to-end encrypted GX Jam friend invites"
                }
                nm.createNotificationChannel(ch)
            }
        }

        fun syncCurrentFcmTokenAndRegisterMailbox(context: Context, signaling: SupabaseSignaling = SupabaseSignaling()) {
            if (!JamCrypto.isAvailable || !signaling.isConfigured) return
            val appCtx = context.applicationContext
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            registerDeviceMailbox(appCtx, token.orEmpty(), signaling)
                        }
                    }
                    .addOnFailureListener {
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            registerDeviceMailbox(appCtx, "", signaling)
                        }
                    }
            }.onFailure {
                // Firebase not configured (e.g., no google-services.json yet): register mailbox with empty FCM token for in-app polling
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    registerDeviceMailbox(appCtx, "", signaling)
                }
            }
        }

        suspend fun registerDeviceMailbox(
            context: Context,
            fcmToken: String,
            signaling: SupabaseSignaling = SupabaseSignaling()
        ) {
            if (!JamCrypto.isAvailable || !signaling.isConfigured) return
            runCatching {
                val repo = FriendRepository(context)
                val id = repo.identityStore.getOrCreateIdentity()
                val pub = repo.getPublicIdentity()
                val uid = signaling.ensureSignedIn()
                val ts = System.currentTimeMillis()
                val challenge = "gx-jam-mailbox-v1|${pub.mailboxId}|$uid|$fcmToken|$ts".encodeToByteArray()
                val sigHex = JamCrypto.sign(id.edPriv, challenge).toHexString()
                signaling.registerMailbox(
                    mailboxId = pub.mailboxId,
                    edPubHex = pub.edPubHex,
                    fcmToken = fcmToken,
                    signatureHex = sigHex,
                    timestampMs = ts
                )
            }.onFailure { err ->
                JamLogger.w("Mailbox registration deferred", err)
            }
        }

        suspend fun fetchDecryptAndNotify(
            context: Context,
            inviteId: String? = null,
            signaling: SupabaseSignaling = SupabaseSignaling()
        ): PendingFriendInvite? {
            if (!JamCrypto.isAvailable || !signaling.isConfigured) return null
            val item = runCatching { signaling.fetchInvite(inviteId) }.getOrNull() ?: return null
            val repo = FriendRepository(context)
            val myId = repo.identityStore.getOrCreateIdentity()
            val opened = runCatching {
                JamCrypto.openFriendInvite(myId.xPriv, item.ciphertext.fromB64())
            }.getOrNull() ?: return null

            val inviterEdHex = opened.inviterEdPub.toHexString()
            val friend = repo.getFriendByEdPub(inviterEdHex)
            val isSelf = inviterEdHex.equals(repo.getPublicIdentity().edPubHex, ignoreCase = true)
            if ((friend == null && !isSelf) || friend?.blocked == true) {
                return null
            }

            val now = System.currentTimeMillis()
            if (com.playx.player.data.ResumeSyncStore.tryHandleIncomingPayload(context, opened.payload, inviterEdHex, now)) {
                return null
            }
            if (friend == null) return null
            val maybeFrame = runCatching { JamCborCodec.decodeFrame(opened.payload) }.getOrNull()
            if (maybeFrame?.type == JamFrameType.SCHEDULED_INVITE) {
                val sched = runCatching {
                    JamCborCodec.decodePayload<ScheduledPartyPayload>(maybeFrame.payload)
                }.getOrNull() ?: return null
                val ok = FriendInviteValidator.validateScheduled(
                    payload = sched,
                    authenticatedInviterEdHex = inviterEdHex,
                    nonceStore = FriendInviteValidator.PrefsNonceStore(context),
                    nowMs = now
                )
                if (!ok) return null
                ScheduledWatchPartyManager.saveAndScheduleReminder(
                    context = context,
                    party = ScheduledWatchParty(
                        partyId = sched.partyId,
                        hostName = friend.displayName,
                        videoTitle = sched.videoTitle,
                        scheduledStartEpochMs = sched.scheduledStartEpochMs,
                        reminderTriggerMs = ScheduledWatchPartyManager.computeReminderTriggerMs(sched.scheduledStartEpochMs, now)
                            ?: sched.scheduledStartEpochMs,
                        friendNames = listOf(friend.displayName),
                        isHost = false
                    ),
                    nowMs = now
                )
                return null
            }
            if (maybeFrame?.type == JamFrameType.PRESENCE_HEARTBEAT) {
                val hb = runCatching {
                    JamCborCodec.decodePayload<PresenceHeartbeatPayload>(maybeFrame.payload)
                }.getOrNull() ?: return null
                val ok = FriendInviteValidator.validatePresence(
                    payload = hb,
                    authenticatedInviterEdHex = inviterEdHex,
                    nonceStore = FriendInviteValidator.PrefsNonceStore(context),
                    nowMs = now
                )
                if (!ok) return null
                if (hb.online) {
                    JamInviteBus.markFriendOnline(friend.friendId, now)
                } else {
                    JamInviteBus.markFriendOffline(friend.friendId)
                }
                return null
            }

            val payload = runCatching {
                JamCborCodec.decodePayload<SealedFriendInvitePayload>(opened.payload)
            }.getOrNull() ?: return null

            val valid = FriendInviteValidator.validate(
                payload = payload,
                authenticatedInviterEdHex = inviterEdHex,
                nonceStore = FriendInviteValidator.PrefsNonceStore(context),
                nowMs = now
            )
            if (!valid) {
                JamLogger.w("Rejected stale or replayed friend invite from $inviterEdHex")
                return null
            }

            val pending = PendingFriendInvite(
                inviteId = item.inviteId,
                friendId = friend.friendId,
                friendName = friend.displayName,
                nameplate = payload.nameplate,
                hostUid = payload.hostUid,
                hostEdPubHex = payload.hostEdPubHex,
                hostXPubHex = payload.hostXPubHex,
                videoTitle = payload.videoTitle,
                receivedAtMs = now,
                expiresAtMs = now + 60_000L
            )
            JamInviteBus.publish(pending)
            postHeadsUpInviteNotification(context, pending)
            return pending
        }

        fun dismissInviteNotification(context: Context) {
            NotificationManagerCompat.from(context).cancel(INVITE_NOTIFICATION_ID)
        }

        private fun postHeadsUpInviteNotification(context: Context, invite: PendingFriendInvite) {
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

            val acceptIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_ACCEPT_INVITE
                putExtra(EXTRA_INVITE_ID, invite.inviteId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val acceptPi = PendingIntent.getActivity(
                context,
                1,
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_DECLINE_INVITE
                putExtra(EXTRA_INVITE_ID, invite.inviteId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val declinePi = PendingIntent.getActivity(
                context,
                2,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val text = if (invite.videoTitle.isNotBlank()) {
                "${invite.friendName} invited you to watch ${invite.videoTitle}"
            } else {
                "${invite.friendName} invited you to a GX Jam"
            }

            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("GX Jam Invite")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setAutoCancel(true)
                .setTimeoutAfter(60_000L)
                .setContentIntent(acceptPi)
                .addAction(0, "Accept", acceptPi)
                .addAction(0, "Decline", declinePi)
                .build()

            NotificationManagerCompat.from(context).notify(INVITE_NOTIFICATION_ID, notif)
        }
    }
}
