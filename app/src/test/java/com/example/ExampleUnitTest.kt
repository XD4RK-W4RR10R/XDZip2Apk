package com.example

import com.example.data.generator.AndroidProjectGenerator
import com.example.data.generator.WebBundlePreparer
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun sanitizePackageName_producesValidId() {
        assertEquals("com.myapp.test", AndroidProjectGenerator.sanitizePackageName("Com.MyApp.Test!"))
        assertEquals("com.xdaistudio.demo", AndroidProjectGenerator.sanitizePackageName("demo"))
        assertEquals("com.xdaistudio.a123", AndroidProjectGenerator.sanitizePackageName("123"))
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

    @Test
    fun buildWorkflowYaml_supportsNativeAndroidZipWithAutoSigning() {
        val config = AppBuildConfig(
            appName = "Native App",
            packageName = "com.native.sample",
            versionName = "1.0.0",
            sourceType = com.example.data.model.SourceType.PROJECT_ZIP,
            zipIsNativeAndroid = true,
            buildTarget = BuildTarget.RELEASE_APK,
            releaseTag = "v1.0.0"
        )
        val yaml = AndroidProjectGenerator.buildWorkflowYaml(config)
        assertTrue(yaml.contains("actions/checkout@v5"))
        assertTrue(yaml.contains("gradle/actions/setup-gradle@v6"))
        assertTrue(yaml.contains("platforms;android-36.1"))
        assertTrue(yaml.contains("my-upload-key.jks"))
        assertTrue(yaml.contains("debug.keystore"))
        assertTrue(yaml.contains("-alias \"upload\""))
        assertTrue(yaml.contains("JAVA_TOOL_OPTIONS: \"-Djava.awt.headless=true\""))
        assertTrue(yaml.contains("-Pksp.incremental=false"))
        assertTrue(yaml.contains("-Pandroid.injected.signing.store.file="))
        assertTrue(yaml.contains("Dkotlin.compiler.execution.strategy=in-process"))
        assertTrue(yaml.contains("softprops/action-gh-release@v2"))
    }

    @Test
    fun detectPermissionsFromHtml_detectsCameraMicLocationVibrateAndNotifications() {
        val html = """
            <script>
              navigator.mediaDevices.getUserMedia({ video: true, audio: true });
              navigator.geolocation.getCurrentPosition(() => {});
              navigator.vibrate(100);
              Notification.requestPermission();
            </script>
        """.trimIndent()
        val perms = WebBundlePreparer.detectPermissionsFromHtml(html)
        assertTrue(perms.camera)
        assertTrue(perms.microphone)
        assertTrue(perms.location)
        assertTrue(perms.vibrate)
        assertTrue(perms.notifications)

        val plain = WebBundlePreparer.detectPermissionsFromHtml("<html><body><h1>Hello</h1></body></html>")
        assertFalse(plain.camera)
        assertFalse(plain.microphone)
        assertFalse(plain.location)
        assertFalse(plain.vibrate)
        assertFalse(plain.notifications)
    }

    @Test
    fun remoteBuildServerKit_generatesCompleteLinuxCompilerBundle() {
        val files = com.example.data.generator.RemoteBuildServerKit.generateKitFiles()
        assertTrue(files.containsKey("Dockerfile"))
        assertTrue(files.containsKey("package.json"))
        assertTrue(files.containsKey("server.js"))
        assertTrue(files["Dockerfile"]!!.contains("platforms;android-36.1"))
        assertTrue(files["Dockerfile"]!!.contains("gradle-9.3.1"))
        assertTrue(files["server.js"]!!.contains("/api/build"))
        assertTrue(files["server.js"]!!.contains("-Pksp.incremental=false"))
    }
}
