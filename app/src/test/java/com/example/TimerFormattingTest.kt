package com.example

import com.example.service.OverlayTimerController
import org.junit.Assert.assertEquals
import org.junit.Test

class TimerFormattingTest {

    @Test
    fun `formats stopwatch and countdown durations accurately`() {
        assertEquals("00:00.0", OverlayTimerController.formatStopwatch(0L))
        assertEquals("01:05.3", OverlayTimerController.formatStopwatch(65_340L))
        assertEquals("05:00", OverlayTimerController.formatCountdown(300_000L))
        assertEquals("00:01", OverlayTimerController.formatCountdown(400L))
        assertEquals("01:30", OverlayTimerController.formatCompact(90_000L))
    }
}
