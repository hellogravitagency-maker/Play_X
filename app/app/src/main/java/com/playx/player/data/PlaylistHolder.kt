package com.playx.player.data

import java.util.concurrent.atomic.AtomicReference

/**
 * In-process handoff for large playlists between Library and PlayerActivity,
 * avoiding Android Binder Intent extra limits (`TransactionTooLargeException`) and IPC serialization lag.
 */
object PlaylistHolder {
    data class Payload(
        val uris: List<String>,
        val titles: List<String>,
        val startIndex: Int
    )

    private val current = AtomicReference<Payload?>(null)

    fun set(uris: List<String>, titles: List<String>, startIndex: Int) {
        current.set(Payload(uris.toList(), titles.toList(), startIndex))
    }

    fun getOrFallback(
        intentUris: List<String>?,
        intentTitles: List<String>?,
        fallbackUri: String,
        fallbackTitle: String,
        startIndex: Int
    ): Payload {
        if (!intentUris.isNullOrEmpty()) {
            val titles = intentUris.indices.map { i -> intentTitles?.getOrNull(i) ?: fallbackTitle }
            return Payload(intentUris, titles, startIndex.coerceIn(0, intentUris.lastIndex))
        }
        val stored = current.get()
        if (stored != null && stored.uris.isNotEmpty()) {
            val idx = startIndex.coerceIn(0, stored.uris.lastIndex)
            if (stored.uris[idx] == fallbackUri) {
                return stored.copy(startIndex = idx)
            }
        }
        return Payload(listOf(fallbackUri), listOf(fallbackTitle), 0)
    }
}
