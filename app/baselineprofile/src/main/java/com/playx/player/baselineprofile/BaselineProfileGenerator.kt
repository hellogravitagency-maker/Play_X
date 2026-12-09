package com.playx.player.baselineprofile

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupProfile() {
        rule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true
        ) {
            grantMediaPermission()
            pressHome()
            startActivityAndWait()
            device.wait(Until.hasObject(By.res("library_list")), 10_000)
            device.waitForIdle()
        }
    }

    @Test
    fun generateUserJourneysBaselineProfile() {
        rule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = false
        ) {
            grantMediaPermission()
            pressHome()
            startActivityAndWait(seedIntent(seedCount = 500, openVideosTab = true))
            val list = device.wait(Until.findObject(By.res("library_list")), 15_000)
                ?: error("library_list not found")
            device.wait(Until.hasObject(By.res("library_video_item")), 15_000)
            list.setGestureMargin(device.displayWidth / 6)
            repeat(3) {
                list.fling(Direction.DOWN)
                device.waitForIdle()
            }
            repeat(2) {
                list.fling(Direction.UP)
                device.waitForIdle()
            }

            var row = device.findObject(By.res("library_video_item"))
            if (row == null) {
                list.scroll(Direction.DOWN, 0.85f)
                device.waitForIdle()
                row = device.wait(Until.findObject(By.res("library_video_item")), 5_000)
            }
            val targetRow = row ?: error("library_video_item not found")
            targetRow.click()
            device.wait(Until.hasObject(By.res("player_root")), 10_000)
            SystemClock.sleep(1_000L)

            val scrubber = ensurePlayerScrubber()
            val bounds = scrubber.visibleBounds
            device.click(bounds.left + ((bounds.width() * 3) / 4), bounds.centerY())
            SystemClock.sleep(300L)
            ensurePlayerScrubber().let { s2 ->
                val b2 = s2.visibleBounds
                device.drag(
                    b2.left + (b2.width() / 4),
                    b2.centerY(),
                    b2.left + ((b2.width() * 4) / 5),
                    b2.centerY(),
                    12
                )
            }
            SystemClock.sleep(300L)
            device.pressBack()
            device.wait(Until.hasObject(By.res("library_list")), 5_000)
        }
    }

    private fun MacrobenchmarkScope.grantMediaPermission() {
        runCatching {
            device.executeShellCommand("pm grant $PACKAGE_NAME android.permission.READ_MEDIA_VIDEO")
        }
        runCatching {
            device.executeShellCommand("pm grant $PACKAGE_NAME android.permission.POST_NOTIFICATIONS")
        }
    }

    private fun MacrobenchmarkScope.ensurePlayerScrubber(): androidx.test.uiautomator.UiObject2 {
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
        error("player_scrubber did not appear in baseline profile generator")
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
    }
}
