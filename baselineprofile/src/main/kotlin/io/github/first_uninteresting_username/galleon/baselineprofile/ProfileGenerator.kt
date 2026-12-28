package io.github.first_uninteresting_username.galleon.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which code matters for starting and scrolling, so that Android compiles it on
 * installation. Only looks at photos and never changes them.
 */
@RunWith(AndroidJUnit4::class)
class ProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val appId =
        checkNotNull(InstrumentationRegistry.getArguments().getString("targetAppId"))

    @Test
    fun start() = rule.collect(appId, includeInStartupProfile = true) { openGallery() }

    @Test
    fun browse() = rule.collect(appId) {
        openGallery()
        val grid = find(By.scrollable(true))
        // Away from the edges, where a swipe would go back.
        grid.setGestureMarginPercentage(0.2f)
        repeat(3) { grid.fling(Direction.DOWN) }
        repeat(3) { grid.fling(Direction.UP) }

        find(By.text("Albums")).click()
        find(By.text("Favorites"))
        find(By.text("Photos")).click()

        find(By.descStartsWith("Photo, ")).click()
        find(By.desc("Edit")).click()
        find(By.desc("Close editor"))
        for (mode in listOf("Crop", "Adjust", "Filters", "Markup")) {
            find(By.text(mode)).click()
            device.waitForIdle()
        }
        find(By.desc("Close editor")).click()
        find(By.desc("Edit"))
        device.pressBack()
        find(By.text("Albums"))
    }

    private fun MacrobenchmarkScope.openGallery() {
        pressHome()
        startActivityAndWait()
        find(By.descStartsWith("Photo, "))
    }

    private fun MacrobenchmarkScope.find(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), 10_000)) { "Can't find $selector" }
}
