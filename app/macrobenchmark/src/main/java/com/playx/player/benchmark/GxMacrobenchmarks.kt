package com.playx.player.benchmark

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class GxMacrobenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartToInteractiveLibrary() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(StartupTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.COLD,
            compilationMode = DEFAULT_BENCHMARK_COMPILATION,
            setupBlock = {
                grantMediaPermission()
                pressHome()
            }
        ) {
            startActivityAndWait()
            device.wait(Until.hasObject(By.res("library_list")), 10_000)
        }
    }

    @Test
    fun scrollLibrary500Items() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            compilationMode = DEFAULT_BENCHMARK_COMPILATION,
            setupBlock = {
                grantMediaPermission()
                pressHome()
                startActivityAndWait(seedIntent(seedCount = 500, openVideosTab = true))
                device.wait(Until.hasObject(By.res("library_video_item")), 15_000)
                device.waitForIdle()
                SystemClock.sleep(400L)
            }
        ) {
            val list = device.wait(Until.findObject(By.res("library_list")), 5_000)
                ?: error("library_list not found")
            list.setGestureMargin(device.displayWidth / 6)
            repeat(5) {
                list.fling(Direction.DOWN)
                device.waitForIdle()
            }
            repeat(3) {
                list.fling(Direction.UP)
                device.waitForIdle()
            }
        }
    }

    @Test
    fun openPlayerTapToFirstFrame() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(
                TraceSectionMetric("GXTapToFirstFrame", TraceSectionMetric.Mode.Sum),
                FrameTimingMetric()
            ),
            iterations = 5,
            compilationMode = DEFAULT_BENCHMARK_COMPILATION,
            setupBlock = {
                grantMediaPermission()
                killProcess()
                pressHome()
                startActivityAndWait(seedIntent(seedCount = 1, openVideosTab = true))
                device.wait(Until.hasObject(By.res("library_video_item")), 15_000)
                SystemClock.sleep(300L)
            }
        ) {
            val row = device.wait(Until.findObject(By.res("library_video_item")), 5_000)
                ?: error("library_video_item not found")
            row.click()
            device.wait(Until.hasObject(By.res("player_root")), 10_000)
            SystemClock.sleep(900L)
        }
    }

    @Test
    fun scrubbingLocalSeekToFrame() {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(
                TraceSectionMetric("GXLocalSeekToFrame", TraceSectionMetric.Mode.Average),
                FrameTimingMetric()
            ),
            iterations = 5,
            compilationMode = DEFAULT_BENCHMARK_COMPILATION,
            setupBlock = {
                grantMediaPermission()
                killProcess()
                pressHome()
                startActivityAndWait(seedIntent(seedCount = 1, openVideosTab = true))
                val row = device.wait(Until.findObject(By.res("library_video_item")), 15_000)
                    ?: error("library_video_item not found")
                row.click()
                device.wait(Until.hasObject(By.res("player_root")), 10_000)
                SystemClock.sleep(200L)
            }
        ) {
            val scrubber = ensurePlayerScrubber()
            val bounds = scrubber.visibleBounds
            val y = bounds.centerY()
            val x75 = bounds.left + ((bounds.width() * 3) / 4)

            device.click(x75, y)
            SystemClock.sleep(300L)

            val scrubber2 = ensurePlayerScrubber()
            val b2 = scrubber2.visibleBounds
            device.click(b2.left + (b2.width() / 4), b2.centerY())
            SystemClock.sleep(300L)

            val scrubber3 = ensurePlayerScrubber()
            val b3 = scrubber3.visibleBounds
            device.drag(
                b3.left + (b3.width() / 3),
                b3.centerY(),
                b3.left + ((b3.width() * 4) / 5),
                b3.centerY(),
                12
            )
            SystemClock.sleep(350L)
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.grantMediaPermission() {
        runCatching {
            device.executeShellCommand("pm grant $PACKAGE_NAME android.permission.READ_MEDIA_VIDEO")
        }
        runCatching {
            device.executeShellCommand("pm grant $PACKAGE_NAME android.permission.POST_NOTIFICATIONS")
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.ensurePlayerScrubber(): androidx.test.uiautomator.UiObject2 {
        repeat(3) {
            device.findObject(By.res("player_scrubber"))?.let { return it }
            SystemClock.sleep(60L)
        }
        repeat(2) {
            device.click(device.displayWidth / 2, device.displayHeight / 5)
            SystemClock.sleep(420L)
            repeat(15) {
                device.findObject(By.res("player_scrubber"))?.let { return it }
                SystemClock.sleep(50L)
            }
        }
        error("player_scrubber did not appear after tap (window=${device.currentPackageName})")
    }

    private fun seedIntent(seedCount: Int, openVideosTab: Boolean): Intent {
        return Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(PACKAGE_NAME, "$PACKAGE_NAME.MainActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("extra_benchmark_seed_count", seedCount)
            putExtra("extra_benchmark_open_videos_tab", openVideosTab)
        }
    }

    companion object {
        const val PACKAGE_NAME = "com.playx.player"
        val DEFAULT_BENCHMARK_COMPILATION = CompilationMode.None()
    }
}
