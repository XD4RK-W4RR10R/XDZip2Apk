package com.example

import com.example.data.generator.AndroidProjectGenerator
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun sanitizePackageName_producesValidId() {
        assertEquals("com.myapp.test", AndroidProjectGenerator.sanitizePackageName("Com.MyApp.Test!"))
        assertEquals("com.apkforge.demo", AndroidProjectGenerator.sanitizePackageName("demo"))
        assertEquals("com.apkforge.a123", AndroidProjectGenerator.sanitizePackageName("123"))
    }

    @Test
    fun buildWorkflowYaml_includesReleaseActionAndBuildCommand() {
        val config = AppBuildConfig(
            appName = "Test Web",
            packageName = "com.example.testweb",
            versionName = "2.1.0",
            buildTarget = BuildTarget.RELEASE_APK,
            releaseTag = "v2.1.0"
        )
        val yaml = AndroidProjectGenerator.buildWorkflowYaml(config)
        assertTrue(yaml.contains("gradle assembleRelease --no-daemon"))
        assertTrue(yaml.contains("softprops/action-gh-release@v2"))
        assertTrue(yaml.contains("contents: write"))
        assertTrue(yaml.contains("tag_name: v2.1.0-b"))
    }
}
