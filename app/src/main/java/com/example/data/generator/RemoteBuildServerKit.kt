package com.example.data.generator

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a self-hosted Linux Docker + Node.js Express server kit with OpenJDK 21,
 * Android SDK 36.1, Build-Tools 36.0.0, Gradle 9.3.1, and automatic release signing
 * matching XD AI Studio's REST API (/health, /api/build, /api/builds/:id).
 */
object RemoteBuildServerKit {

    fun exportServerKitZip(outputStream: OutputStream) {
        val files = generateKitFiles()
        ZipOutputStream(outputStream).use { zos ->
            files.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }

    fun generateKitFiles(): Map<String, String> = linkedMapOf(
        "Dockerfile" to DOCKERFILE,
        "package.json" to PACKAGE_JSON,
        "server.js" to SERVER_JS,
        "README.md" to README_MD
    )

    private val DOCKERFILE = """
        FROM eclipse-temurin:21-jdk-jammy

        ENV DEBIAN_FRONTEND=noninteractive
        ENV ANDROID_SDK_ROOT=/opt/android-sdk
        ENV ANDROID_HOME=/opt/android-sdk
        ENV GRADLE_HOME=/opt/gradle/gradle-9.3.1
        ENV JAVA_TOOL_OPTIONS="-Djava.awt.headless=true"
        ENV PATH="${'$'}{GRADLE_HOME}/bin:${'$'}{ANDROID_SDK_ROOT}/cmdline-tools/latest/bin:${'$'}{ANDROID_SDK_ROOT}/platform-tools:${'$'}{PATH}"

        RUN apt-get update && apt-get install -y --no-install-recommends \
            curl unzip ca-certificates git gnupg && \
            curl -fsSL https://deb.nodesource.com/setup_20.x | bash - && \
            apt-get install -y --no-install-recommends nodejs && \
            rm -rf /var/lib/apt/lists/*

        # Install Gradle 9.3.1
        RUN mkdir -p /opt/gradle && \
            curl -fsSL https://services.gradle.org/distributions/gradle-9.3.1-bin.zip -o /tmp/gradle.zip && \
            unzip -q /tmp/gradle.zip -d /opt/gradle && \
            rm -f /tmp/gradle.zip

        # Install Android Command-Line Tools & SDK 36.1 + 35
        RUN mkdir -p ${'$'}{ANDROID_SDK_ROOT}/cmdline-tools && \
            curl -fsSL https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -o /tmp/cmdline.zip && \
            unzip -q /tmp/cmdline.zip -d ${'$'}{ANDROID_SDK_ROOT}/cmdline-tools && \
            mv ${'$'}{ANDROID_SDK_ROOT}/cmdline-tools/cmdline-tools ${'$'}{ANDROID_SDK_ROOT}/cmdline-tools/latest && \
            rm -f /tmp/cmdline.zip && \
            yes | sdkmanager --licenses > /dev/null && \
            sdkmanager "platforms;android-36.1" "platforms;android-35" "build-tools;36.0.0" "platform-tools"

        WORKDIR /app
        COPY package.json ./
        RUN npm install --production
        COPY server.js ./

        # Pre-generate shared fallback upload & debug keystores
        RUN mkdir -p /app/keystores && \
            keytool -genkeypair -noprompt -keystore /app/keystores/debug.keystore \
              -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
              -dname "CN=Android Debug,O=Android,C=US" && \
            keytool -genkeypair -noprompt -keystore /app/keystores/upload.jks \
              -storepass android -alias upload -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
              -dname "CN=XDAIStudio,OU=Mobile,O=XDAIStudio,C=US"

        EXPOSE 8080
        CMD ["node", "server.js"]
    """.trimIndent()

    private val PACKAGE_JSON = """
        {
          "name": "xd-ai-studio-build-server",
          "version": "1.0.0",
          "description": "Remote Linux Android Gradle APK compiler for XD AI Studio",
          "main": "server.js",
          "scripts": {
            "start": "node server.js"
          },
          "dependencies": {
            "adm-zip": "^0.5.16",
            "express": "^4.21.1",
            "multer": "^1.4.5-lts.1",
            "uuid": "^11.0.3"
          }
        }
    """.trimIndent()

    private val SERVER_JS = """
        const express = require('express');
        const multer = require('multer');
        const AdmZip = require('adm-zip');
        const { execFile } = require('child_process');
        const fs = require('fs');
        const path = require('path');
        const { v4: uuidv4 } = require('uuid');

        const app = express();
        const PORT = process.env.PORT || 8080;
        const API_KEY = (process.env.BUILD_API_KEY || '').trim();
        const WORK_ROOT = '/tmp/xdai-builds';
        fs.mkdirSync(WORK_ROOT, { recursive: true });

        const upload = multer({
          dest: path.join(WORK_ROOT, 'uploads'),
          limits: { fileSize: 150 * 1024 * 1024 }
        });

        const jobs = new Map();

        function checkAuth(req, res, next) {
          if (!API_KEY) return next();
          const auth = req.headers.authorization || '';
          if (auth === `Bearer ${'$'}{API_KEY}` || req.headers['x-api-key'] === API_KEY) {
            return next();
          }
          return res.status(401).json({ error: 'Unauthorized: invalid API key' });
        }

        function findFilesRecursive(dir, ext, results = []) {
          if (!fs.existsSync(dir)) return results;
          for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
            const full = path.join(dir, entry.name);
            if (entry.isDirectory()) {
              findFilesRecursive(full, ext, results);
            } else if (entry.name.toLowerCase().endsWith(ext)) {
              results.push(full);
            }
          }
          return results;
        }

        app.get('/health', (req, res) => {
          res.json({ ok: true, service: 'XD AI Studio Remote Gradle Compiler', sdk: 'android-36.1' });
        });

        app.post('/api/build', checkAuth, upload.single('projectZip'), (req, res) => {
          if (!req.file) {
            return res.status(400).json({ error: 'Missing projectZip file' });
          }

          const jobId = uuidv4();
          const jobDir = path.join(WORK_ROOT, jobId);
          fs.mkdirSync(jobDir, { recursive: true });

          try {
            const zip = new AdmZip(req.file.path);
            zip.extractAllTo(jobDir, true);
            fs.unlinkSync(req.file.path);
          } catch (e) {
            return res.status(400).json({ error: `Invalid ZIP: ${'$'}{e.message}` });
          }

          // Unwrap single nested root directory if present
          let projectRoot = jobDir;
          const entries = fs.readdirSync(jobDir);
          if (entries.length === 1) {
            const nested = path.join(jobDir, entries[0]);
            if (fs.statSync(nested).isDirectory() && fs.existsSync(path.join(nested, 'settings.gradle.kts')) || fs.existsSync(path.join(nested, 'settings.gradle'))) {
              projectRoot = nested;
            }
          }

          // Copy fallback keystores into projectRoot
          fs.copyFileSync('/app/keystores/debug.keystore', path.join(projectRoot, 'debug.keystore'));
          fs.copyFileSync('/app/keystores/upload.jks', path.join(projectRoot, 'my-upload-key.jks'));

          const target = (req.body.buildTarget || 'RELEASE_APK').toUpperCase();
          const task = target === 'DEBUG_APK' ? ':app:assembleDebug' : ':app:assembleRelease';

          jobs.set(jobId, { id: jobId, status: 'building', message: 'Compiling with Gradle & SDK 36.1...' });

          const useWrapper = fs.existsSync(path.join(projectRoot, 'gradlew'));
          const cmd = useWrapper ? './gradlew' : 'gradle';
          if (useWrapper) fs.chmodSync(path.join(projectRoot, 'gradlew'), 0o755);

          const args = [
            task,
            '--no-daemon',
            '--no-parallel',
            '--max-workers=2',
            '--no-configuration-cache',
            '-Dkotlin.compiler.execution.strategy=in-process',
            '-Pksp.incremental=false',
            '-Dorg.gradle.jvmargs=-Xmx2560m -Djava.awt.headless=true -Dfile.encoding=UTF-8',
            '-Pandroid.injected.signing.store.file=/app/keystores/upload.jks',
            '-Pandroid.injected.signing.store.password=android',
            '-Pandroid.injected.signing.key.alias=upload',
            '-Pandroid.injected.signing.key.password=android'
          ];

          const env = {
            ...process.env,
            JAVA_TOOL_OPTIONS: '-Djava.awt.headless=true',
            KEYSTORE_PATH: '/app/keystores/upload.jks',
            STORE_PASSWORD: 'android',
            KEY_PASSWORD: 'android'
          };

          execFile(cmd, args, { cwd: projectRoot, env, maxBuffer: 20 * 1024 * 1024 }, (err, stdout, stderr) => {
            if (err) {
              jobs.set(jobId, {
                id: jobId,
                status: 'failed',
                error: (stderr || stdout || err.message).slice(-2000)
              });
              return;
            }
            const apks = findFilesRecursive(path.join(projectRoot, 'app', 'build', 'outputs', 'apk'), '.apk');
            if (!apks.length) {
              jobs.set(jobId, { id: jobId, status: 'failed', error: 'Gradle finished but no .apk found' });
              return;
            }
            const chosenApk = apks.find(p => !p.includes('unsigned')) || apks[0];
            jobs.set(jobId, {
              id: jobId,
              status: 'success',
              apkPath: chosenApk,
              fileName: path.basename(chosenApk),
              apkUrl: `/api/builds/${'$'}{jobId}/download`
            });
          });

          res.status(202).json({
            jobId,
            status: 'building',
            statusUrl: `/api/builds/${'$'}{jobId}`,
            apkUrl: `/api/builds/${'$'}{jobId}/download`
          });
        });

        app.get('/api/builds/:id', checkAuth, (req, res) => {
          const job = jobs.get(req.params.id);
          if (!job) return res.status(404).json({ error: 'Build job not found' });
          res.json({ id: job.id, status: job.status, message: job.message, error: job.error, apkUrl: job.apkUrl });
        });

        app.get('/api/builds/:id/download', checkAuth, (req, res) => {
          const job = jobs.get(req.params.id);
          if (!job || job.status !== 'success' || !job.apkPath || !fs.existsSync(job.apkPath)) {
            return res.status(404).json({ error: 'APK not ready or not found' });
          }
          res.download(job.apkPath, job.fileName || 'app-release.apk');
        });

        app.listen(PORT, () => console.log(`XD AI Studio Build Server listening on :${'$'}{PORT}`));
    """.trimIndent()

    private val README_MD = """
        # XD AI Studio — Remote Linux Android Build Server

        Compile any Native Kotlin/Jetpack Compose Android Gradle `.zip` (like `floatdesk.zip`) on your own Linux server without GitHub.

        ## Quick Deploy (Docker / Railway / Render / Fly.io / VPS)
        1. Upload these 3 files (`Dockerfile`, `package.json`, `server.js`) to a new repository or VPS.
        2. Deploy with Docker (port `8080`, recommended RAM: 4 GB).
        3. Optional security: set environment variable `BUILD_API_KEY=your-secret-key`.
        4. Open **XD AI Studio** on your phone -> **Account** (or **Remote Cloud Builder**) -> paste your Server URL (e.g. `https://your-app.onrender.com`) and optional API key!
    """.trimIndent()
}
