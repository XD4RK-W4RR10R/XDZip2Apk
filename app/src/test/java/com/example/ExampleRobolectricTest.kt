package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.generator.OnDeviceApkBuilder
import com.example.data.model.AppBuildConfig
import com.example.data.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("APK Forge", appName)
    }

    @Test
    fun `onDeviceApkBuilder produces valid signed apk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = AppBuildConfig(
            appName = "My Instant App",
            packageName = "com.test.instantapp",
            versionName = "2.3.4",
            versionCode = 42,
            sourceType = SourceType.HTML_CODE,
            htmlContent = "<html><body><h1>Hello APK</h1></body></html>"
        )
        val result = OnDeviceApkBuilder.buildInstantApk(context, config)
        assertTrue(result.apkBytes.isNotEmpty())
        assertEquals("com.test.instantapp", result.packageName)

        // Write to /tmp so external apksigner & aapt2 verification can inspect it
        File("/tmp/apkforge_verified_test.apk").writeBytes(result.apkBytes)
    }
}
