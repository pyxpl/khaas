package com.khaas.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "com.khaas.player"

/** Open the app once, grant access and let it scan before running these, so the lists have content. */
@RunWith(AndroidJUnit4::class)
class KhaasBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun coldStart() = rule.measureRepeated(
        packageName = APP, metrics = listOf(StartupTimingMetric()), compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD, iterations = 8
    ) { startActivityAndWait() }

    /** Scrolls whichever tab the app opens on. Set Settings > start page to Home, then to Library, and run it for each. */
    @Test fun scrollStartPage() = rule.measureRepeated(
        packageName = APP, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM, iterations = 6,
        setupBlock = { startActivityAndWait(); Thread.sleep(2_500) }      // past the welcome animation
    ) {
        val list = device.findObject(By.scrollable(true)) ?: error("nothing to scroll; is the library empty?")
        list.setGestureMargin(device.displayWidth / 5)
        repeat(3) { list.fling(Direction.DOWN); device.waitForIdle() }
        repeat(3) { list.fling(Direction.UP); device.waitForIdle() }
    }
}
