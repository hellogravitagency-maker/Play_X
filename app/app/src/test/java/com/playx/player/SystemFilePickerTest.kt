package com.playx.player

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.player.SystemFilePicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SystemFilePickerTest {

    @Test
    fun `buildPickerIntents for wildcard produces OPEN_DOCUMENT then GET_CONTENT`() {
        val intents = SystemFilePicker.buildPickerIntents(arrayOf("*/*"))
        assertEquals(2, intents.size)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intents[0].action)
        assertEquals("*/*", intents[0].type)
        assertTrue(intents[0].hasCategory(Intent.CATEGORY_OPENABLE))
        assertNull(intents[0].getStringArrayExtra(Intent.EXTRA_MIME_TYPES))

        assertEquals(Intent.ACTION_GET_CONTENT, intents[1].action)
        assertEquals("*/*", intents[1].type)
        assertTrue(intents[1].hasCategory(Intent.CATEGORY_OPENABLE))
    }

    @Test
    fun `buildPickerIntents for video mime adds wildcard fallbacks`() {
        val intents = SystemFilePicker.buildPickerIntents(arrayOf("video/*"))
        assertEquals(4, intents.size)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT to "video/*", intents[0].action to intents[0].type)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT to "*/*", intents[1].action to intents[1].type)
        assertEquals(Intent.ACTION_GET_CONTENT to "video/*", intents[2].action to intents[2].type)
        assertEquals(Intent.ACTION_GET_CONTENT to "*/*", intents[3].action to intents[3].type)
    }

    @Test
    fun `launchWithFallback falls back from ActivityNotFoundException to GET_CONTENT`() {
        val intents = SystemFilePicker.buildPickerIntents(arrayOf("*/*"))
        val attempted = mutableListOf<String?>()
        var unavailableCalled = false

        val ok = SystemFilePicker.launchWithFallback(
            intents = intents,
            launchIntent = { intent ->
                attempted += intent.action
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                    throw ActivityNotFoundException("No DocumentsUI")
                }
            },
            onAllUnavailable = { unavailableCalled = true }
        )

        assertTrue(ok)
        assertFalse(unavailableCalled)
        assertEquals(
            listOf(Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT),
            attempted
        )
    }

    @Test
    fun `launchWithFallback invokes onAllUnavailable instead of crashing when no picker exists`() {
        val intents = SystemFilePicker.buildPickerIntents(arrayOf("*/*"))
        var unavailableCount = 0

        val ok = SystemFilePicker.launchWithFallback(
            intents = intents,
            launchIntent = { intent ->
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                    throw ActivityNotFoundException("Missing")
                }
                throw SecurityException("Blocked")
            },
            onAllUnavailable = { unavailableCount++ }
        )

        assertFalse(ok)
        assertEquals(1, unavailableCount)
    }

    @Test
    fun `extractUriFromActivityResult reads data or first clipData item`() {
        val directUri = Uri.parse("content://media/external/video/media/12")
        val directIntent = Intent().setData(directUri)
        assertEquals(directUri, SystemFilePicker.extractUriFromActivityResult(directIntent))

        val clipUri = Uri.parse("content://media/external/video/media/99")
        val clipIntent = Intent().apply {
            clipData = ClipData.newRawUri("", clipUri)
        }
        assertEquals(clipUri, SystemFilePicker.extractUriFromActivityResult(clipIntent))
        assertNull(SystemFilePicker.extractUriFromActivityResult(null))
    }

    @Test
    fun `PlayerActivity createIntent grants read permission and clipData for content uri`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val contentUri = Uri.parse("content://com.android.providers.downloads.documents/document/42")
        val contentIntent = PlayerActivity.createIntent(context, contentUri, "Clip")
        assertTrue((contentIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertEquals(contentUri, contentIntent.clipData?.getItemAt(0)?.uri)

        val httpIntent = PlayerActivity.createIntent(
            context,
            Uri.parse("https://example.com/stream.m3u8"),
            "Stream"
        )
        assertNull(httpIntent.clipData)
    }
}
