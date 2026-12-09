package com.playx.player.jam.friends

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "friends")
data class FriendEntity(
    @PrimaryKey val friendId: String,
    val displayName: String,
    val edPubHex: String,
    val xPubHex: String,
    val mailboxId: String,
    val addedAt: Long,
    val verified: Boolean = false,
    val blocked: Boolean = false
)
