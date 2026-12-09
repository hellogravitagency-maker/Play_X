package com.playx.player.util

import androidx.tracing.Trace
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

object PerfTrace {
    private const val SECTION_TAP_TO_FIRST_FRAME = "GXTapToFirstFrame"
    private const val SECTION_LOCAL_SEEK_TO_FRAME = "GXLocalSeekToFrame"

    private data class SeekTraceState(
        val cookie: Int,
        val fromMs: Long,
        val targetMs: Long,
        @Volatile var discontinuitySeen: Boolean = false
    )

    private val cookieGen = AtomicInteger(0)
    private val activeTapCookie = AtomicReference<Int?>(null)
    private val activeSeek = AtomicReference<SeekTraceState?>(null)
    private val suppressNextSeek = java.util.concurrent.atomic.AtomicBoolean(false)

    fun beginTapToFirstFrame() {
        activeTapCookie.getAndSet(null)?.let { prev ->
            Trace.endAsyncSection(SECTION_TAP_TO_FIRST_FRAME, prev)
        }
        val next = cookieGen.incrementAndGet()
        activeTapCookie.set(next)
        Trace.beginAsyncSection(SECTION_TAP_TO_FIRST_FRAME, next)
    }

    fun endTapToFirstFrame() {
        val cookie = activeTapCookie.getAndSet(null) ?: return
        Trace.endAsyncSection(SECTION_TAP_TO_FIRST_FRAME, cookie)
    }

    fun suppressNextSeek() {
        suppressNextSeek.set(true)
    }

    fun beginLocalSeekToFrame(fromMs: Long, targetMs: Long) {
        if (suppressNextSeek.getAndSet(false)) return
        activeSeek.getAndSet(null)?.let { prev ->
            Trace.endAsyncSection(SECTION_LOCAL_SEEK_TO_FRAME, prev.cookie)
        }
        val next = cookieGen.incrementAndGet()
        val state = SeekTraceState(cookie = next, fromMs = fromMs, targetMs = targetMs)
        activeSeek.set(state)
        Trace.beginAsyncSection(SECTION_LOCAL_SEEK_TO_FRAME, next)
    }

    fun onSeekDiscontinuity() {
        activeSeek.get()?.discontinuitySeen = true
    }

    fun onVideoFrameRendered(presentationTimeUs: Long) {
        val state = activeSeek.get() ?: return
        val ptsMs = presentationTimeUs / 1000L
        val largeJump = abs(state.targetMs - state.fromMs) >= 1_000L
        val matchesTargetWindow = abs(ptsMs - state.targetMs) <= 2_500L && abs(ptsMs - state.fromMs) >= 800L
        if (state.discontinuitySeen || (largeJump && matchesTargetWindow)) {
            if (activeSeek.compareAndSet(state, null)) {
                Trace.endAsyncSection(SECTION_LOCAL_SEEK_TO_FRAME, state.cookie)
            }
        }
    }

    fun reset() {
        endTapToFirstFrame()
        activeSeek.getAndSet(null)?.let { prev ->
            Trace.endAsyncSection(SECTION_LOCAL_SEEK_TO_FRAME, prev.cookie)
        }
    }
}
