package com.playx.player.jam.friends

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FriendDao {
    @Query("SELECT * FROM friends WHERE blocked = 0 ORDER BY verified DESC, displayName COLLATE NOCASE ASC")
    fun observeActiveFriends(): Flow<List<FriendEntity>>

    @Query("SELECT * FROM friends ORDER BY blocked ASC, displayName COLLATE NOCASE ASC")
    fun observeAllFriends(): Flow<List<FriendEntity>>

    @Query("SELECT * FROM friends WHERE friendId = :friendId LIMIT 1")
    suspend fun getById(friendId: String): FriendEntity?

    @Query("SELECT * FROM friends WHERE edPubHex = :edPubHex LIMIT 1")
    suspend fun getByEdPub(edPubHex: String): FriendEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(friend: FriendEntity)

    @Query("UPDATE friends SET displayName = :displayName WHERE friendId = :friendId")
    suspend fun rename(friendId: String, displayName: String)

    @Query("UPDATE friends SET verified = :verified WHERE friendId = :friendId")
    suspend fun setVerified(friendId: String, verified: Boolean)

    @Query("UPDATE friends SET blocked = :blocked WHERE friendId = :friendId")
    suspend fun setBlocked(friendId: String, blocked: Boolean)

    @Query("DELETE FROM friends WHERE friendId = :friendId")
    suspend fun deleteById(friendId: String)

    @Query("SELECT * FROM friend_watch_history WHERE friendId = :friendId ORDER BY watchedAtMs DESC LIMIT 50")
    fun observeWatchHistory(friendId: String): Flow<List<FriendWatchHistoryEntity>>

    @Query("SELECT * FROM friend_watch_history WHERE friendId = :friendId ORDER BY watchedAtMs DESC LIMIT 50")
    suspend fun listWatchHistory(friendId: String): List<FriendWatchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchHistory(entry: FriendWatchHistoryEntity)

    @Query("DELETE FROM friend_watch_history WHERE friendId = :friendId")
    suspend fun deleteWatchHistoryForFriend(friendId: String)
}
