package com.nuvio.baselineprofile

import android.content.Intent
import android.graphics.Rect
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET_PACKAGE = "com.anivio.app.benchmark"
private const val MAIN_ACTIVITY = "com.nuvio.app.MainActivity"
private const val HOME_FEED_ID = "anivio_home_feed"
private const val HOME_TIMEOUT_MS = 25_000L

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun coldStart() {
        rule.collect(packageName = TARGET_PACKAGE, includeInStartupProfile = true) {
            launchHome()
        }
    }

    @Test
    fun homeScroll() {
        rule.collect(packageName = TARGET_PACKAGE) {
            launchHome()
            scrollHome()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class HomePerformanceBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartAndHomeScroll() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
            measureBlock = {
                launchHome()
                scrollHome()
            },
        )
    }
}

private fun MacrobenchmarkScope.launchHome() {
    startActivityAndWait(Intent().setClassName(TARGET_PACKAGE, MAIN_ACTIVITY))
    check(device.wait(Until.hasObject(By.res(HOME_FEED_ID)), HOME_TIMEOUT_MS)) {
        "Home did not open. Complete setup and select a profile in the benchmark app before running."
    }
}

private fun MacrobenchmarkScope.scrollHome() {
    val feed = checkNotNull(device.wait(Until.findObject(By.res(HOME_FEED_ID).scrollable(true)), HOME_TIMEOUT_MS)) {
        "Home has no scrollable rows. Open Home with catalog rows available before running."
    }
    val bounds: Rect = feed.visibleBounds
    val x = bounds.centerX()
    val top = bounds.top + bounds.height() / 4
    val bottom = bounds.bottom - bounds.height() / 4
    repeat(4) { device.swipe(x, bottom, x, top, 25) }
    repeat(4) { device.swipe(x, top, x, bottom, 25) }
    device.waitForIdle()
}
