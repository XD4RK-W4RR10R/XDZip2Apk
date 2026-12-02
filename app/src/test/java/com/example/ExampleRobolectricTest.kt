package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.generator.OnDeviceApkBuilder
import com.example.data.generator.WebBundlePreparer
import com.example.data.local.AppDatabase
import com.example.data.local.BuildRecordEntity
import com.example.data.model.AppBuildConfig
import com.example.data.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("XD AI Studio", appName)
    }

    @Test
    fun `zip inspection auto detects name icon permissions and prepares runtime apk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Create a real 64x64 PNG icon
        val iconBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        iconBmp.eraseColor(0xFF00D084.toInt())
        val iconPng = ByteArrayOutputStream().use { baos ->
            iconBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            baos.toByteArray()
        }
        iconBmp.recycle()

        // Create a sample AI Studio React + TypeScript ZIP bundle wrapped inside a folder
        val zipFile = File(context.cacheDir, "ai_studio_sample.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun addEntry(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            addEntry(
                "my-project/metadata.json",
                """{"name":"Smart Scanner","requestFramePermissions":["camera"]}""".toByteArray()
            )
            addEntry(
                "my-project/package.json",
                """{"name":"smart-scanner","dependencies":{"react":"19.0.0","react-dom":"19.0.0","lucide-react":"0.400.0"}}""".toByteArray()
            )
            addEntry(
                "my-project/index.html",
                """<!DOCTYPE html><html><head><title>Vite + React + TS</title></head><body><div id="root"></div><script type="module" src="/src/main.tsx"></script></body></html>""".toByteArray()
            )
            addEntry(
                "my-project/src/main.tsx",
                """import React from 'react'; import { createRoot } from 'react-dom/client'; import App from './App'; createRoot(document.getElementById('root')!).render(<App />);""".toByteArray()
            )
            addEntry(
                "my-project/src/App.tsx",
                """export default function App() { navigator.vibrate(40); return <div className="p-4">Smart Scanner</div>; }""".toByteArray()
            )
            addEntry("my-project/public/icon.png", iconPng)
        }

        val analysis = WebBundlePreparer.inspectAndCacheZip(
            context = context,
            uri = Uri.fromFile(zipFile),
            displayName = "ai_studio_sample.zip"
        )

        assertEquals("Smart Scanner", analysis.detectedAppName)
        assertTrue(analysis.isNodeProject)
        assertNotNull(analysis.detectedIconUriString)
        assertTrue(analysis.detectedPermissions.camera)
        assertTrue(analysis.detectedPermissions.vibrate)
        assertFalse(analysis.detectedPermissions.microphone)
        assertFalse(analysis.detectedPermissions.location)

        val config = AppBuildConfig(
            appName = analysis.detectedAppName!!,
            packageName = "com.xdaistudio.smartscanner",
            versionName = "1.2.0",
            versionCode = 7,
            sourceType = SourceType.PROJECT_ZIP,
            zipFileName = "ai_studio_sample.zip",
            zipFileUriString = analysis.cachedZipUriString,
            zipEntryCount = analysis.entryCount,
            zipIsNodeProject = analysis.isNodeProject,
            iconUriString = analysis.detectedIconUriString.orEmpty(),
            permCamera = analysis.detectedPermissions.camera,
            permVibrate = analysis.detectedPermissions.vibrate,
            permMicrophone = analysis.detectedPermissions.microphone,
            permLocation = analysis.detectedPermissions.location
        )

        val prepared = WebBundlePreparer.prepareWebAssetsForRuntime(context, config)
        assertTrue(prepared.containsKey("index.html"))
        assertTrue(prepared.containsKey("__xd_boot.js"))
        assertTrue(prepared.containsKey("src/App.tsx"))
        val bootHtml = prepared.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(bootHtml.contains("window.__XD_BOOT_META__"))
        assertTrue(bootHtml.contains("__xd_boot.js"))

        val result = OnDeviceApkBuilder.buildInstantApk(context, config)
        assertTrue(result.apkBytes.isNotEmpty())
        assertEquals("com.xdaistudio.smartscanner", result.packageName)
        assertTrue(File(result.localApkPath).exists())

        // Verify APK contains assets/www/__xd_boot.js and assets/www/src/App.tsx
        val apkEntryNames = mutableSetOf<String>()
        ZipInputStream(result.apkBytes.inputStream()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                apkEntryNames += e.name
                e = zis.nextEntry
            }
        }
        assertTrue(apkEntryNames.contains("assets/www/index.html"))
        assertTrue(apkEntryNames.contains("assets/www/__xd_boot.js"))
        assertTrue(apkEntryNames.contains("assets/www/src/App.tsx"))

        // Write for external apksigner/aapt2 check
        File("/tmp/xdaistudio_verified_test.apk").writeBytes(result.apkBytes)
    }

    @Test
    fun `buildRecordDao persists built apk records on device`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dao = db.buildRecordDao()
        val id = dao.insertBuild(
            BuildRecordEntity(
                appName = "Smart Scanner",
                packageName = "com.xdaistudio.smartscanner",
                versionName = "1.0.0",
                versionCode = 1,
                sourceTypeName = "PROJECT_ZIP",
                sourceLabel = "scanner.zip",
                buildMode = "INSTANT_LOCAL",
                status = "SUCCESS",
                apkFileName = "smart-scanner-v1.0.0.apk",
                fileSizeBytes = 123456L,
                permissionsSummary = "Internet, Camera"
            )
        )
        val records = dao.observeAllBuilds().first()
        assertEquals(1, records.size)
        assertEquals(id, records.first().id)
        assertEquals("Smart Scanner", records.first().appName)
        db.close()
    }

    @Test
    fun `native android gradle zip is auto detected and preserved without web wrapping`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zipFile = File(context.cacheDir, "native_android_sample.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun addEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addEntry("MyNativeRepo/settings.gradle.kts", """rootProject.name = "Turbo Calc"""")
            addEntry(
                "MyNativeRepo/app/build.gradle.kts",
                """
                android {
                    namespace = "com.example.turbocalc"
                    defaultConfig {
                        applicationId = "com.turbo.calculator"
                    }
                }
                """.trimIndent()
            )
            addEntry(
                "MyNativeRepo/app/src/main/AndroidManifest.xml",
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <uses-permission android:name="android.permission.CAMERA" />
                    <application android:label="@string/app_name" />
                </manifest>
                """.trimIndent()
            )
            addEntry(
                "MyNativeRepo/app/src/main/res/values/strings.xml",
                """<resources><string name="app_name">Turbo Calc</string></resources>"""
            )
            addEntry(
                "MyNativeRepo/app/src/main/java/com/turbo/calculator/MainActivity.kt",
                """package com.turbo.calculator; class MainActivity {}"""
            )
        }

        val analysis = WebBundlePreparer.inspectAndCacheZip(
            context = context,
            uri = Uri.fromFile(zipFile),
            displayName = "native_android_sample.zip"
        )

        assertTrue(analysis.isNativeAndroid)
        assertFalse(analysis.isNodeProject)
        assertFalse(analysis.hasPrebuiltApk)
        assertEquals("Turbo Calc", analysis.detectedAppName)
        assertEquals("com.turbo.calculator", analysis.detectedPackageName)
        assertTrue(analysis.detectedPermissions.camera)

        val config = AppBuildConfig(
            appName = "Turbo Calc Pro",
            packageName = analysis.detectedPackageName!!,
            sourceType = SourceType.PROJECT_ZIP,
            zipFileName = "native_android_sample.zip",
            zipFileUriString = analysis.cachedZipUriString,
            zipEntryCount = analysis.entryCount,
            zipIsNativeAndroid = true
        )

        val generated = com.example.data.generator.AndroidProjectGenerator.generateProjectFiles(context, config)
        val paths = generated.map { it.path }.toSet()
        assertTrue(paths.contains(".github/workflows/apkforge-release.yml"))
        assertTrue(paths.contains("app/src/main/java/com/turbo/calculator/MainActivity.kt"))
        assertTrue(paths.contains("app/build.gradle.kts"))
        assertFalse(paths.any { it.startsWith("web-src/") })
        val stringsContent = generated.first { it.path == "app/src/main/res/values/strings.xml" }
            .bytes.toString(Charsets.UTF_8)
        assertTrue(stringsContent.contains("Turbo Calc Pro"))

        val previewAssets = WebBundlePreparer.prepareWebAssetsForRuntime(context, config)
        val previewHtml = previewAssets["index.html"]?.toString(Charsets.UTF_8).orEmpty()
        assertTrue(previewHtml.contains("NATIVE ANDROID PROJECT"))
        assertTrue(previewHtml.contains("Turbo Calc Pro"))

        // Verify raw native Kotlin source ZIP gives clear guidance if Instant Web mode is clicked
        var caughtGuidance = false
        try {
            OnDeviceApkBuilder.buildInstantApk(context, config)
        } catch (e: IllegalStateException) {
            caughtGuidance = e.message?.contains("GitHub Release") == true
        }
        assertTrue(caughtGuidance)
    }

    @Test
    fun `zip containing prebuilt apk is extracted and auto signed on device`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baseApkFile = File("/tmp/xdaistudio_verified_test.apk")
        val baseApkBytes = if (baseApkFile.exists()) {
            baseApkFile.readBytes()
        } else {
            OnDeviceApkBuilder.buildInstantApk(context, AppBuildConfig(appName = "Seed")).apkBytes
        }

        val zipWithApk = File(context.cacheDir, "prebuilt_bundle.zip")
        ZipOutputStream(FileOutputStream(zipWithApk)).use { zos ->
            zos.putNextEntry(ZipEntry("release/app-unsigned.apk"))
            zos.write(baseApkBytes)
            zos.closeEntry()
        }

        val analysis = WebBundlePreparer.inspectAndCacheZip(
            context = context,
            uri = Uri.fromFile(zipWithApk),
            displayName = "prebuilt_bundle.zip"
        )
        assertTrue(analysis.hasPrebuiltApk)

        val result = OnDeviceApkBuilder.buildInstantApk(
            context = context,
            config = AppBuildConfig(
                appName = "Prebuilt Native",
                packageName = "com.xdaistudio.prebuilt",
                sourceType = SourceType.PROJECT_ZIP,
                zipFileName = "prebuilt_bundle.zip",
                zipFileUriString = analysis.cachedZipUriString,
                zipIsNativeAndroid = true,
                zipHasPrebuiltApk = analysis.hasPrebuiltApk
            )
        )
        assertTrue(result.apkBytes.isNotEmpty())
        assertTrue(File(result.localApkPath).exists())
        File("/tmp/xdaistudio_resigned_test.apk").writeBytes(result.apkBytes)
    }
}
