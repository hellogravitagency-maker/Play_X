package com.playx.player

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.StrictMode
import android.util.Log
import androidx.metrics.performance.FrameData
import androidx.metrics.performance.JankStats
import java.util.Locale
import java.util.WeakHashMap

/**
 * Application entry point enabling debug-only StrictMode (disk/network on main thread)
 * and JankStats frame telemetry without runtime overhead in benchmark or release builds.
 */
class GxPlayerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (!shouldEnableDebugMonitors(BuildConfig.DEBUG)) return
        installDebugStrictMode()
        installDebugJankStats()
    }

    private fun installDebugStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )
    }

    private fun installDebugJankStats() {
        val trackers = WeakHashMap<Activity, JankStats>()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

            override fun onActivityStarted(activity: Activity) {}

            override fun onActivityResumed(activity: Activity) {
                val tracker = trackers[activity] ?: runCatching {
                    val window = activity.window ?: return@runCatching null
                    // Ensure DecorView exists before JankStats attaches OnFrameMetricsAvailableListener.
                    window.decorView
                    JankStats.createAndTrack(window) { frameData ->
                        if (frameData.isJank) {
                            Log.w(TAG_JANK, formatJankLog(activity.javaClass.simpleName, frameData))
                        }
                    }.also { trackers[activity] = it }
                }.getOrNull()
                tracker?.isTrackingEnabled = true
            }

            override fun onActivityPaused(activity: Activity) {
                trackers[activity]?.isTrackingEnabled = false
            }

            override fun onActivityStopped(activity: Activity) {}

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {
                trackers.remove(activity)?.isTrackingEnabled = false
            }
        })
    }

    companion object {
        internal const val TAG_JANK = "GXJankStats"

        internal fun shouldEnableDebugMonitors(isDebugBuild: Boolean): Boolean = isDebugBuild

        internal fun formatJankLog(activityName: String, frameData: FrameData): String {
            val uiMs = frameData.frameDurationUiNanos / 1_000_000.0
            val states = if (frameData.states.isEmpty()) {
                "none"
            } else {
                frameData.states.joinToString(separator = ",") { "${it.key}=${it.value}" }
            }
            return String.format(
                Locale.US,
                "Jank in %s ui=%.2fms states=[%s]",
                activityName,
                uiMs,
                states
            )
        }
    }
}
