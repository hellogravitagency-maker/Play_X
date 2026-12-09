package com.playx.player.jam.friends

import android.content.Context
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamIdentityStore
import com.playx.player.jam.crypto.JamPublicIdentity
import com.playx.player.jam.crypto.hexToByteArray
import kotlinx.coroutines.flow.Flow

/**
 * Local encrypted friend store (Room + SQLCipher) paired with Keystore-wrapped Ed25519/X25519 identity.
 */
class FriendRepository(context: Context) {
    val identityStore = JamIdentityStore(context.applicationContext)
    private val db: FriendsDatabase by lazy {
        FriendsDatabase.getInstance(context, identityStore)
    }
    private val dao: FriendDao get() = db.friendDao()

    fun observeActiveFriends(): Flow<List<FriendEntity>> = dao.observeActiveFriends()

    fun observeAllFriends(): Flow<List<FriendEntity>> = dao.observeAllFriends()

    fun getPublicIdentity(): JamPublicIdentity = identityStore.getPublicIdentity()

    suspend fun getFriendById(friendId: String): FriendEntity? = dao.getById(friendId)

    suspend fun getFriendByEdPub(edPubHex: String): FriendEntity? =
        dao.getByEdPub(edPubHex.trim().lowercase())

    suspend fun saveMutualFriend(
        displayName: String,
        edPubHex: String,
        xPubHex: String
    ): FriendEntity {
        val cleanEdHex = edPubHex.trim().lowercase()
        val cleanXHex = xPubHex.trim().lowercase()
        val edBytes = cleanEdHex.hexToByteArray()
        val xBytes = cleanXHex.hexToByteArray()
        require(edBytes.size == 32 && xBytes.size == 32) { "Invalid peer public key length" }

        val friendId = JamCrypto.friendId(edBytes)
        val mailboxId = JamCrypto.mailboxId(edBytes)
        val existing = dao.getById(friendId)
        val entity = FriendEntity(
            friendId = friendId,
            displayName = displayName.trim().ifBlank { existing?.displayName ?: "Friend" }.take(32),
            edPubHex = cleanEdHex,
            xPubHex = cleanXHex,
            mailboxId = mailboxId,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            verified = existing?.verified ?: false,
            blocked = existing?.blocked ?: false
        )
        dao.upsert(entity)
        return entity
    }

    fun computeFormattedSafetyNumber(friendEdPubHex: String): String {
        val myEd = identityStore.getPublicIdentity().edPub
        val peerEd = friendEdPubHex.hexToByteArray()
        val raw = JamCrypto.safetyNumber(myEd, peerEd) // 30 digits
        return raw.chunked(5).joinToString(" ")
    }

    fun buildVerificationQrPayload(): String {
        val pub = identityStore.getPublicIdentity()
        return "gxplayer://verify#${pub.edPubHex}:${pub.xPubHex}"
    }

    suspend fun verifyByQrPayload(friendId: String, scannedQr: String): Boolean {
        val friend = dao.getById(friendId) ?: return false
        val fragment = scannedQr.trim().substringAfter("#", "")
        val scannedEdHex = fragment.substringBefore(":").trim().lowercase()
        if (scannedEdHex.isBlank() || scannedEdHex != friend.edPubHex.lowercase()) {
            return false
        }
        dao.setVerified(friendId, true)
        return true
    }

    suspend fun setVerified(friendId: String, verified: Boolean) = dao.setVerified(friendId, verified)

    suspend fun renameFriend(friendId: String, newName: String) {
        val clean = newName.trim().take(32)
        if (clean.isNotEmpty()) dao.rename(friendId, clean)
    }

    suspend fun setBlocked(friendId: String, blocked: Boolean) = dao.setBlocked(friendId, blocked)

    suspend fun removeFriend(friendId: String) {
        dao.deleteWatchHistoryForFriend(friendId)
        dao.deleteById(friendId)
    }

    fun observeWatchHistory(friendId: String): Flow<List<FriendWatchHistoryEntity>> =
        dao.observeWatchHistory(friendId)

    suspend fun listWatchHistory(friendId: String): List<FriendWatchHistoryEntity> =
        dao.listWatchHistory(friendId)

    suspend fun recordWatchedTogether(
        friendEdPubKeys: List<String>,
        videoTitle: String,
        videoUri: String,
        durationMs: Long,
        watchedAtMs: Long = System.currentTimeMillis()
    ) {
        val cleanTitle = videoTitle.trim().take(120)
        if (cleanTitle.isEmpty()) return
        for (rawEd in friendEdPubKeys.distinct()) {
            val friend = dao.getByEdPub(rawEd.trim().lowercase()) ?: continue
            val keyTitle = cleanTitle.lowercase()
            val entryId = "${friend.friendId}:$keyTitle"
            dao.upsertWatchHistory(
                FriendWatchHistoryEntity(
                    entryId = entryId,
                    friendId = friend.friendId,
                    videoTitle = cleanTitle,
                    videoUri = videoUri,
                    durationMs = durationMs.coerceAtLeast(0L),
                    watchedAtMs = watchedAtMs
                )
            )
        }
    }
}
