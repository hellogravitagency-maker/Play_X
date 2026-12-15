package com.playx.player.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.playx.player.data.PrivateVaultEntry
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType

@Composable
fun PrivateFolderPreviewCard(
    locked: Boolean,
    itemCount: Int,
    onUnlockOrLockClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GxTokens.Spacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            Icon(
                imageVector = if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint = GravitTextPrimary,
                modifier = Modifier.size(GxTokens.Size.iconMedium)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Private folder",
                    style = GxType.Headline,
                    color = GravitTextPrimary
                )
                Text(
                    text = if (locked) "Locked · $itemCount hidden videos" else "Unlocked · $itemCount hidden videos",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible
                )
            }
            GravitPillButton(
                text = if (locked) "Unlock" else "Lock",
                primary = locked,
                onClick = onUnlockOrLockClick
            )
        }
    }
}

@Composable
fun PrivateFolderSheet(
    unlocked: Boolean,
    authError: String?,
    entries: List<PrivateVaultEntry>,
    onAuthenticate: () -> Unit,
    onLock: () -> Unit,
    onLoadThumbnailBytes: (String) -> ByteArray?,
    onPlayEntry: (PrivateVaultEntry) -> Unit,
    onRestoreEntry: (String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = {
            onLock()
            onDismiss()
        },
        title = "Private folder",
        subtitle = if (unlocked) {
            "Stored privately in app storage with encrypted thumbnails"
        } else {
            "Authenticate with biometrics or screen lock to open"
        }
    ) {
        PrivateFolderContent(
            unlocked = unlocked,
            authError = authError,
            entries = entries,
            onAuthenticate = onAuthenticate,
            onLock = onLock,
            onLoadThumbnailBytes = onLoadThumbnailBytes,
            onPlayEntry = onPlayEntry,
            onRestoreEntry = onRestoreEntry,
            onDeleteEntry = onDeleteEntry
        )
    }
}

@Composable
fun PrivateFolderContent(
    unlocked: Boolean,
    authError: String?,
    entries: List<PrivateVaultEntry>,
    onAuthenticate: () -> Unit,
    onLock: () -> Unit,
    onLoadThumbnailBytes: (String) -> ByteArray?,
    onPlayEntry: (PrivateVaultEntry) -> Unit,
    onRestoreEntry: (String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    cardFill: androidx.compose.ui.graphics.Color = GravitElevated,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag("private_folder_sheet"),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        if (!unlocked) {
            GravitBentoCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("private_folder_locked_card"),
                fillColor = cardFill
            ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GxTokens.Spacing.s16),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.touchTargetDesktop)
                        )
                        Text(
                            text = "Private folder is locked",
                            style = GxType.Headline,
                            color = GravitTextPrimary
                        )
                        if (authError != null) {
                            Text(
                                text = authError,
                                style = GxType.Footnote,
                                color = GravitSystemRed
                            )
                        }
                        GravitPillButton(
                            text = "Unlock",
                            icon = Icons.Outlined.LockOpen,
                            primary = true,
                            modifier = Modifier.testTag("unlock_private_folder_button"),
                            onClick = onAuthenticate
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${entries.size} ${if (entries.size == 1) "video" else "videos"}",
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextSecondaryAccessible
                    )
                    GravitPillButton(
                        text = "Lock",
                        icon = Icons.Outlined.Lock,
                        primary = false,
                        modifier = Modifier.testTag("lock_private_folder_button"),
                        onClick = onLock
                    )
                }

                if (entries.isEmpty()) {
                    Text(
                        text = "Use Move to Private folder on any video in Library to hide it here.",
                        style = GxType.Subhead,
                        color = GravitTextSecondaryAccessible
                    )
                } else {
                    entries.forEach { entry ->
                        val imgBitmap = remember(entry.id, unlocked) {
                            onLoadThumbnailBytes(entry.id)?.let { raw ->
                                runCatching {
                                    BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap()
                                }.getOrNull()
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(RoundedCornerShape(GxTokens.Radius.card))
                                .background(cardFill)
                                .clickable { onPlayEntry(entry) }
                                .padding(GxTokens.Spacing.s10),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                        ) {
                            if (imgBitmap != null) {
                                Image(
                                    bitmap = imgBitmap,
                                    contentDescription = entry.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(
                                            width = GxTokens.Size.thumbListWidth,
                                            height = GxTokens.Size.thumbListHeight
                                        )
                                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Movie,
                                    contentDescription = null,
                                    tint = GravitTextPrimary,
                                    modifier = Modifier.size(GxTokens.Size.iconMedium)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.Medium),
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatTimeMs(entry.durationMs),
                                    style = GxType.Footnote,
                                    color = GravitTextSecondaryAccessible
                                )
                            }
                            IconButton(
                                onClick = { onRestoreEntry(entry.id) },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                    minHeight = GxTokens.Size.touchTargetAndroid
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.RestoreFromTrash,
                                    contentDescription = "Restore ${entry.title}",
                                    tint = GravitTextPrimary
                                )
                            }
                            IconButton(
                                onClick = { onDeleteEntry(entry.id) },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                    minHeight = GxTokens.Size.touchTargetAndroid
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete ${entry.title}",
                                    tint = GravitSystemRed
                                )
                            }
                        }
                    }
                }
        }
    }
}
