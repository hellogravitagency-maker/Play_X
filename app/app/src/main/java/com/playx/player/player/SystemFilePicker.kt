package com.playx.player.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log

/**
 * Builds and launches system document/content picker intents with progressive fallbacks
 * so tapping "Open File" never crashes the app when `DocumentsUI` (`ACTION_OPEN_DOCUMENT`)
 * is unavailable, disabled, or rejects MIME filters on a device or emulator.
 */
object SystemFilePicker {

    fun buildPickerIntents(mimeTypes: Array<String>): List<Intent> {
        val cleaned = mimeTypes
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val primary = cleaned.singleOrNull() ?: "*/*"
        val candidates = ArrayList<Intent>(4)

        // 1. Standard Storage Access Framework picker (`ACTION_OPEN_DOCUMENT`)
        candidates += Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            type = primary
            if (cleaned.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, cleaned.toTypedArray())
            }
        }

        // 2. Wildcard `ACTION_OPEN_DOCUMENT` without `EXTRA_MIME_TYPES` for restrictive providers
        if (primary != "*/*" || cleaned.size > 1) {
            candidates += Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                type = "*/*"
            }
        }

        // 3. `ACTION_GET_CONTENT` fallback for devices/ROMs without `DocumentsUI`
        candidates += Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            type = primary
            if (cleaned.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, cleaned.toTypedArray())
            }
        }

        // 4. Wildcard `ACTION_GET_CONTENT` fallback
        if (primary != "*/*" || cleaned.size > 1) {
            candidates += Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                type = "*/*"
            }
        }

        return candidates
    }

    fun launchWithFallback(
        intents: List<Intent>,
        launchIntent: (Intent) -> Unit,
        onAllUnavailable: () -> Unit
    ): Boolean {
        for (intent in intents) {
            val launched = try {
                launchIntent(intent)
                true
            } catch (e: ActivityNotFoundException) {
                runCatching { Log.w("SystemFilePicker", "No activity for ${intent.action} (${intent.type})", e) }
                false
            } catch (e: SecurityException) {
                runCatching { Log.w("SystemFilePicker", "SecurityException for ${intent.action} (${intent.type})", e) }
                false
            } catch (e: IllegalArgumentException) {
                runCatching { Log.w("SystemFilePicker", "IllegalArgumentException for ${intent.action} (${intent.type})", e) }
                false
            } catch (e: IllegalStateException) {
                runCatching { Log.w("SystemFilePicker", "IllegalStateException for ${intent.action} (${intent.type})", e) }
                false
            }
            if (launched) {
                return true
            }
        }
        onAllUnavailable()
        return false
    }

    fun extractUriFromActivityResult(data: Intent?): Uri? {
        if (data == null) return null
        data.data?.let { return it }
        val clip = data.clipData ?: return null
        return if (clip.itemCount > 0) clip.getItemAt(0)?.uri else null
    }

    fun resolveDisplayTitle(
        context: Context,
        uri: Uri,
        fallback: String = "Local Video"
    ): String {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        val cleanQueried = queried?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanQueried != null) return cleanQueried

        val rawName = uri.lastPathSegment ?: return fallback
        return rawName.substringAfterLast('/').substringAfterLast(':').ifBlank { fallback }
    }
}
