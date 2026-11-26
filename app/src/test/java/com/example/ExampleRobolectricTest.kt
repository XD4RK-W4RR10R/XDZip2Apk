package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.service.OverlayTimerController
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches FloatDesk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("FloatDesk", appName)
    }

    @Test
    fun `timer formatting formats stopwatch and countdown cleanly`() {
        assertEquals("00:00.0", OverlayTimerController.formatStopwatch(0L))
        assertEquals("01:05.3", OverlayTimerController.formatStopwatch(65_340L))
        assertEquals("05:00", OverlayTimerController.formatCountdown(300_000L))
        assertEquals("00:01", OverlayTimerController.formatCountdown(400L))
    }
}
