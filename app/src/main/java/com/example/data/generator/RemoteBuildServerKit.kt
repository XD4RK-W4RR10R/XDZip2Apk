package com.example.data.generator

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a self-hosted Linux Docker + Node.js Express server kit with OpenJDK 21,
 * Android SDK 36.1, Build-Tools 36.0.0, Gradle 9.7.0, and automatic release signing
 * matching XD AI Studio's REST API (/health, /api/build, /api/convert-aab, /api/builds/:id).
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
        ENV GRADLE_HOME=/opt/gradle/gradle-9.7.0
        ENV JAVA_TOOL_OPTIONS="-Djava.awt.headless=true"
        ENV BUNDLETOOL_JAR=/opt/bundletool.jar
        ENV PATH="${'$'}{GRADLE_HOME}/bin:${'$'}{ANDROID_SDK_ROOT}/cmdline-tools/latest/bin:${'$'}{ANDROID_SDK_ROOT}/platform-tools:${'$'}{PATH}"

        RUN apt-get update && apt-get install -y --no-install-recommends \
            curl unzip ca-certificates git gnupg && \
            curl -fsSL https://deb.nodesource.com/setup_20.x | bash - && \
            apt-get install -y --no-install-recommends nodejs && \
            rm -rf /var/lib/apt/lists/*

        # Install Gradle 9.7.0
        RUN mkdir -p /opt/gradle && \
            curl -fsSL https://services.gradle.org/distributions/gradle-9.7.0-bin.zip -o /tmp/gradle.zip && \
            unzip -q /tmp/gradle.zip -d /opt/gradle && \
            rm -f /tmp/gradle.zip

        # Install bundletool 1.18.1 (AAB -> universal APK conversion, runs on the JDK above)
        RUN curl -fsSL https://github.com/google/bundletool/releases/download/1.18.1/bundletool-all-1.18.1.jar -o /opt/bundletool.jar && \
            java -jar /opt/bundletool.jar version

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
        if (!API_KEY) {
          console.error('BUILD_API_KEY is required: set a strong BUILD_API_KEY environment variable before starting the build server.');
          process.exit(1);
        }
        const WORK_ROOT = '/tmp/xdai-builds';
        const BUILD_TIMEOUT_MS = parseInt(process.env.BUILD_TIMEOUT_MS || '', 10) > 0
          ? parseInt(process.env.BUILD_TIMEOUT_MS, 10)
          : 20 * 60 * 1000;
        const CONVERT_TIMEOUT_MS = parseInt(process.env.CONVERT_TIMEOUT_MS || '', 10) > 0
          ? parseInt(process.env.CONVERT_TIMEOUT_MS, 10)
          : 5 * 60 * 1000;
        const BUNDLETOOL_JAR = process.env.BUNDLETOOL_JAR || '/opt/bundletool.jar';
        const JOB_RETENTION_MS = parseInt(process.env.JOB_RETENTION_MS || '', 10) > 0
          ? parseInt(process.env.JOB_RETENTION_MS, 10)
          : 24 * 60 * 60 * 1000;
        fs.mkdirSync(path.join(WORK_ROOT, 'uploads'), { recursive: true });

        const upload = multer({
          dest: path.join(WORK_ROOT, 'uploads'),
          limits: { fileSize: 150 * 1024 * 1024 }
        });

        const jobs = new Map();

        function cleanupOldJobs() {
          const now = Date.now();
          for (const [id, job] of jobs.entries()) {
            if (job.status !== 'building' && job.status !== 'converting' && now - (job.createdAt || 0) > JOB_RETENTION_MS) {
              jobs.delete(id);
              if (job.jobDir) fs.rmSync(job.jobDir, { recursive: true, force: true });
            }
          }
          try {
            for (const entry of fs.readdirSync(WORK_ROOT, { withFileTypes: true })) {
              if (!entry.isDirectory() || entry.name === 'uploads') continue;
              const full = path.join(WORK_ROOT, entry.name);
              try {
                if (now - fs.statSync(full).mtimeMs > JOB_RETENTION_MS) {
                  fs.rmSync(full, { recursive: true, force: true });
                }
              } catch (e) { /* ignore cleanup races */ }
            }
          } catch (e) { /* ignore cleanup errors */ }
        }
        cleanupOldJobs();
        setInterval(cleanupOldJobs, 60 * 60 * 1000).unref();

        function checkAuth(req, res, next) {
          const auth = req.headers.authorization || '';
          if (auth === 'Bearer ' + API_KEY || req.headers['x-api-key'] === API_KEY) {
            return next();
          }
          return res.status(401).json({ error: 'Unauthorized: invalid API key' });
        }

        function minimalEnv() {
          const env = {};
          for (const key of ['PATH', 'HOME', 'JAVA_HOME', 'ANDROID_HOME', 'GRADLE_USER_HOME']) {
            if (process.env[key]) env[key] = process.env[key];
          }
          if (env.ANDROID_HOME) env.ANDROID_SDK_ROOT = env.ANDROID_HOME;
          env.JAVA_TOOL_OPTIONS = '-Djava.awt.headless=true';
          env.KEYSTORE_PATH = '/app/keystores/upload.jks';
          env.STORE_PASSWORD = 'android';
          env.KEY_PASSWORD = 'android';
          return env;
        }

        function run(cmd, args, cwd, timeoutMs) {
          return new Promise((resolve, reject) => {
            execFile(cmd, args, {
              cwd: cwd,
              env: minimalEnv(),
              maxBuffer: 20 * 1024 * 1024,
              timeout: timeoutMs || BUILD_TIMEOUT_MS,
              killSignal: 'SIGKILL'
            }, (err, stdout, stderr) => {
              if (err) {
                err.stdout = stdout || '';
                err.stderr = stderr || '';
                reject(err);
              } else {
                resolve({ stdout: stdout || '', stderr: stderr || '' });
              }
            });
          });
        }

        function findFilesRecursive(dir, ext, results) {
          results = results || [];
          if (!fs.existsSync(dir)) return results;
          for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
            const full = path.join(dir, entry.name);
            if (entry.isDirectory()) {
              if (entry.name !== 'androidTest') findFilesRecursive(full, ext, results);
            } else if (entry.name.toLowerCase().endsWith(ext) &&
                entry.name.toLowerCase().indexOf('androidtest') === -1) {
              results.push(full);
            }
          }
          return results;
        }

        function isSecretFileName(name) {
          const base = path.basename(name).toLowerCase();
          return base === '.env' || base.startsWith('.env.') ||
            base.endsWith('.keystore') || base.endsWith('.jks') ||
            base.startsWith('id_rsa') || base.startsWith('credentials');
        }

        function removeSecretFiles(dir) {
          if (!fs.existsSync(dir)) return;
          for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
            const full = path.join(dir, entry.name);
            if (entry.isDirectory()) {
              if (entry.name !== 'node_modules' && entry.name !== '.git') removeSecretFiles(full);
            } else if (isSecretFileName(entry.name)) {
              fs.rmSync(full, { force: true });
            }
          }
        }

        async function npmInstall(cwd) {
          if (fs.existsSync(path.join(cwd, 'package-lock.json'))) {
            try {
              await run('npm', ['ci', '--no-audit', '--no-fund'], cwd, BUILD_TIMEOUT_MS);
              return;
            } catch (e) { /* fall through to npm install */ }
          }
          await run('npm', ['install', '--no-audit', '--no-fund'], cwd, BUILD_TIMEOUT_MS);
        }

        async function buildWebBundle(projectRoot) {
          const webSrc = path.join(projectRoot, 'web-src');
          if (!fs.existsSync(path.join(webSrc, 'package.json'))) return;
          await npmInstall(webSrc);
          try {
            await run('npx', ['vite', 'build', '--base=./'], webSrc, BUILD_TIMEOUT_MS);
          } catch (e1) {
            try {
              await run('npm', ['run', 'build', '--', '--base=./'], webSrc, BUILD_TIMEOUT_MS);
            } catch (e2) {
              await run('npm', ['run', 'build'], webSrc, BUILD_TIMEOUT_MS);
            }
          }
          const assetsDir = path.join(projectRoot, 'app', 'src', 'main', 'assets');
          fs.mkdirSync(assetsDir, { recursive: true });
          for (const outName of ['dist', 'build', 'out']) {
            const outDir = path.join(webSrc, outName);
            if (fs.existsSync(outDir)) {
              fs.cpSync(outDir, assetsDir, { recursive: true });
              break;
            }
          }
          const indexHtml = path.join(assetsDir, 'index.html');
          if (fs.existsSync(indexHtml)) {
            const html = fs.readFileSync(indexHtml, 'utf8')
              .replace(/src="\//g, 'src="./')
              .replace(/href="\//g, 'href="./');
            fs.writeFileSync(indexHtml, html);
          }
        }

        async function buildJob(jobId, jobDir, projectRoot, target) {
          try {
            removeSecretFiles(projectRoot);
            fs.copyFileSync('/app/keystores/debug.keystore', path.join(projectRoot, 'debug.keystore'));
            fs.copyFileSync('/app/keystores/upload.jks', path.join(projectRoot, 'my-upload-key.jks'));

            await buildWebBundle(projectRoot);

            let gradleRoot = projectRoot;
            const androidDir = path.join(projectRoot, 'android');
            const rootHasGradle = fs.existsSync(path.join(projectRoot, 'settings.gradle.kts')) ||
              fs.existsSync(path.join(projectRoot, 'settings.gradle')) ||
              fs.existsSync(path.join(projectRoot, 'gradlew'));
            const androidHasGradle = fs.existsSync(path.join(androidDir, 'settings.gradle.kts')) ||
              fs.existsSync(path.join(androidDir, 'settings.gradle')) ||
              fs.existsSync(path.join(androidDir, 'gradlew'));
            if (!rootHasGradle && androidHasGradle) gradleRoot = androidDir;

            const rootPkgPath = path.join(projectRoot, 'package.json');
            if (fs.existsSync(rootPkgPath) && gradleRoot !== projectRoot) {
              const pkgText = fs.readFileSync(rootPkgPath, 'utf8');
              const isCapacitor = fs.readdirSync(projectRoot).some(function (name) {
                return name.toLowerCase().startsWith('capacitor.config.');
              });
              if (isCapacitor || pkgText.indexOf('"react-native"') !== -1) {
                await npmInstall(projectRoot);
                if (isCapacitor) {
                  await run('npm', ['run', 'build', '--if-present'], projectRoot, BUILD_TIMEOUT_MS);
                  const localCap = path.join(projectRoot, 'node_modules', '.bin', 'cap');
                  if (fs.existsSync(localCap)) {
                    await run(localCap, ['sync', 'android'], projectRoot, BUILD_TIMEOUT_MS);
                  } else {
                    await run('npx', ['--yes', '@capacitor/cli', 'sync', 'android'], projectRoot, BUILD_TIMEOUT_MS);
                  }
                }
              }
            }

            const tasks = target === 'DEBUG_APK'
              ? [':app:assembleDebug']
              : target === 'RELEASE_AAB_AND_APK'
                ? [':app:assembleRelease', ':app:bundleRelease']
                : [':app:assembleRelease'];

            const useWrapper = fs.existsSync(path.join(gradleRoot, 'gradlew'));
            const cmd = useWrapper ? './gradlew' : 'gradle';
            if (useWrapper) fs.chmodSync(path.join(gradleRoot, 'gradlew'), 0o755);

            const args = tasks.concat([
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
            ]);

            await run(cmd, args, gradleRoot, BUILD_TIMEOUT_MS);

            const apks = findFilesRecursive(projectRoot, '.apk')
              .filter(function (p) { return p.indexOf(path.join('build', 'outputs', 'apk')) !== -1; });
            if (!apks.length) throw new Error('Gradle finished but no .apk found');
            const aabs = findFilesRecursive(projectRoot, '.aab')
              .filter(function (p) { return p.indexOf(path.join('build', 'outputs', 'bundle')) !== -1; });
            if (target === 'RELEASE_AAB_AND_APK' && !aabs.length) {
              throw new Error('Gradle finished but no .aab found for APK + AAB target');
            }
            const chosenApk = apks.find(function (p) { return p.indexOf('unsigned') === -1; }) || apks[0];
            const chosenAab = aabs.length ? aabs[0] : null;
            const prev = jobs.get(jobId) || {};
            jobs.set(jobId, {
              id: jobId,
              status: 'success',
              jobDir: jobDir,
              createdAt: prev.createdAt || Date.now(),
              apkPath: chosenApk,
              fileName: path.basename(chosenApk),
              apkUrl: '/api/builds/' + jobId + '/download',
              aabPath: chosenAab,
              aabFileName: chosenAab ? path.basename(chosenAab) : null,
              aabUrl: chosenAab ? '/api/builds/' + jobId + '/download-aab' : null
            });
          } catch (err) {
            const log = ((err.stderr || '') + '\n' + (err.stdout || '') + '\n' + (err.message || '')).trim();
            const prev = jobs.get(jobId) || {};
            jobs.set(jobId, {
              id: jobId,
              status: 'failed',
              jobDir: jobDir,
              createdAt: prev.createdAt || Date.now(),
              error: log.slice(-8000)
            });
          }
        }


        async function convertAabJob(jobId, jobDir, aabPath, outFileName, signing) {
          try {
            const apksPath = path.join(jobDir, 'universal.apks');
            const keystore = signing === 'upload'
              ? { path: '/app/keystores/upload.jks', alias: 'upload' }
              : { path: '/app/keystores/debug.keystore', alias: 'androiddebugkey' };
            await run('java', [
              '-jar', BUNDLETOOL_JAR,
              'build-apks',
              '--bundle=' + aabPath,
              '--output=' + apksPath,
              '--mode=universal',
              '--ks=' + keystore.path,
              '--ks-pass=pass:android',
              '--ks-key-alias=' + keystore.alias,
              '--key-pass=pass:android'
            ], jobDir, CONVERT_TIMEOUT_MS);

            const apks = new AdmZip(apksPath);
            const universal = apks.getEntry('universal.apk');
            if (!universal) throw new Error('bundletool finished but universal.apk not found in .apks output');
            const apkBytes = universal.getData();
            if (apkBytes.length <= 1000 || apkBytes[0] !== 0x50 || apkBytes[1] !== 0x4b) {
              throw new Error('bundletool produced an invalid universal.apk');
            }
            const apkPath = path.join(jobDir, 'universal.apk');
            fs.writeFileSync(apkPath, apkBytes);
            fs.rmSync(apksPath, { force: true });
            fs.rmSync(aabPath, { force: true });
            const prev = jobs.get(jobId) || {};
            jobs.set(jobId, {
              id: jobId,
              status: 'success',
              jobDir: jobDir,
              createdAt: prev.createdAt || Date.now(),
              apkPath: apkPath,
              fileName: outFileName,
              apkUrl: '/api/builds/' + jobId + '/download',
              signing: signing
            });
          } catch (err) {
            const log = ((err.stderr || '') + '\n' + (err.stdout || '') + '\n' + (err.message || '')).trim();
            const prev = jobs.get(jobId) || {};
            jobs.set(jobId, {
              id: jobId,
              status: 'failed',
              jobDir: jobDir,
              createdAt: prev.createdAt || Date.now(),
              error: ('AAB conversion failed: ' + log).slice(-8000)
            });
          }
        }

        app.post('/api/convert-aab', checkAuth, upload.single('aabFile'), (req, res) => {
          if (!req.file) {
            return res.status(400).json({ error: 'Missing aabFile file' });
          }
          if (!fs.existsSync(BUNDLETOOL_JAR)) {
            try { fs.unlinkSync(req.file.path); } catch (ignored) {}
            return res.status(501).json({ error: 'bundletool is not installed on this server (rebuild the Docker image)' });
          }
          // Validate: ZIP magic + AAB markers before accepting the job.
          try {
            const head = Buffer.alloc(4);
            const fd = fs.openSync(req.file.path, 'r');
            fs.readSync(fd, head, 0, 4, 0);
            fs.closeSync(fd);
            if (head[0] !== 0x50 || head[1] !== 0x4b) {
              throw new Error('not a ZIP/AAB archive (bad magic)');
            }
            const names = new AdmZip(req.file.path).getEntries().map(function (e) { return e.entryName; });
            const looksLikeAab = names.indexOf('BundleConfig.pb') !== -1 ||
              names.some(function (n) { return n === 'base/manifest/AndroidManifest.xml' || n.endsWith('/manifest/AndroidManifest.xml'); });
            if (!looksLikeAab) {
              throw new Error('no BundleConfig.pb or base/manifest/AndroidManifest.xml found');
            }
          } catch (e) {
            try { fs.unlinkSync(req.file.path); } catch (ignored) {}
            return res.status(400).json({ error: 'Invalid AAB: ' + e.message });
          }

          cleanupOldJobs();
          const jobId = uuidv4();
          const jobDir = path.join(WORK_ROOT, jobId);
          fs.mkdirSync(jobDir, { recursive: true });
          const aabPath = path.join(jobDir, 'input.aab');
          fs.renameSync(req.file.path, aabPath);

          const signing = ((req.body && req.body.signing) || 'debug').toLowerCase() === 'upload' ? 'upload' : 'debug';
          const rawName = path.basename(req.file.originalname || 'app.aab').replace(/[^a-zA-Z0-9._-]/g, '_');
          const outFileName = (rawName.toLowerCase().endsWith('.aab') ? rawName.slice(0, -4) : rawName) + '.apk';

          jobs.set(jobId, {
            id: jobId,
            status: 'converting',
            message: 'Converting AAB to universal APK with bundletool...',
            jobDir: jobDir,
            createdAt: Date.now()
          });
          convertAabJob(jobId, jobDir, aabPath, outFileName, signing);

          res.status(202).json({
            jobId: jobId,
            status: 'converting',
            signing: signing,
            statusUrl: '/api/builds/' + jobId,
            apkUrl: '/api/builds/' + jobId + '/download',
            downloadUrl: '/api/builds/' + jobId + '/download'
          });
        });

        app.get('/health', checkAuth, (req, res) => {
          res.json({ ok: true, service: 'XD AI Studio Remote Gradle Compiler', sdk: 'android-36.1', bundletool: fs.existsSync(BUNDLETOOL_JAR), features: ['build', 'convert-aab'] });
        });

        app.post('/api/build', checkAuth, upload.single('projectZip'), (req, res) => {
          if (!req.file) {
            return res.status(400).json({ error: 'Missing projectZip file' });
          }
          cleanupOldJobs();
          const jobId = uuidv4();
          const jobDir = path.join(WORK_ROOT, jobId);
          fs.mkdirSync(jobDir, { recursive: true });

          try {
            const zip = new AdmZip(req.file.path);
            for (const entry of zip.getEntries()) {
              const dest = path.resolve(jobDir, entry.entryName);
              if (dest !== jobDir && !dest.startsWith(jobDir + path.sep)) {
                throw new Error('Unsafe ZIP entry path: ' + entry.entryName);
              }
            }
            zip.extractAllTo(jobDir, true);
            fs.unlinkSync(req.file.path);
          } catch (e) {
            try { fs.unlinkSync(req.file.path); } catch (ignored) {}
            fs.rmSync(jobDir, { recursive: true, force: true });
            return res.status(400).json({ error: 'Invalid ZIP: ' + e.message });
          }

          let projectRoot = jobDir;
          const entries = fs.readdirSync(jobDir);
          if (entries.length === 1) {
            const nested = path.join(jobDir, entries[0]);
            if (fs.statSync(nested).isDirectory() &&
                (fs.existsSync(path.join(nested, 'settings.gradle.kts')) ||
                 fs.existsSync(path.join(nested, 'settings.gradle')) ||
                 fs.existsSync(path.join(nested, 'package.json')) ||
                 fs.existsSync(path.join(nested, 'pubspec.yaml')))) {
              projectRoot = nested;
            }
          }

          const target = ((req.body && req.body.buildTarget) || 'RELEASE_APK').toUpperCase();
          jobs.set(jobId, {
            id: jobId,
            status: 'building',
            message: 'Compiling with Gradle & SDK 36.1...',
            jobDir: jobDir,
            createdAt: Date.now()
          });
          buildJob(jobId, jobDir, projectRoot, target);

          res.status(202).json({
            jobId: jobId,
            status: 'building',
            statusUrl: '/api/builds/' + jobId,
            apkUrl: '/api/builds/' + jobId + '/download',
            aabUrl: target === 'RELEASE_AAB_AND_APK' ? '/api/builds/' + jobId + '/download-aab' : null
          });
        });

        app.get('/api/builds/:id', checkAuth, (req, res) => {
          const job = jobs.get(req.params.id);
          if (!job) return res.status(404).json({ error: 'Build job not found' });
          res.json({
            id: job.id,
            status: job.status,
            message: job.message,
            error: job.error,
            apkUrl: job.apkUrl,
            downloadUrl: job.apkUrl || null,
            signing: job.signing || null,
            aabUrl: job.aabUrl || null
          });
        });

        app.get('/api/builds/:id/download', checkAuth, (req, res) => {
          const job = jobs.get(req.params.id);
          if (!job || job.status !== 'success' || !job.apkPath || !fs.existsSync(job.apkPath)) {
            return res.status(404).json({ error: 'APK not ready or not found' });
          }
          res.download(job.apkPath, job.fileName || 'app-release.apk');
        });

        app.get('/api/builds/:id/download-aab', checkAuth, (req, res) => {
          const job = jobs.get(req.params.id);
          if (!job || job.status !== 'success' || !job.aabPath || !fs.existsSync(job.aabPath)) {
            return res.status(404).json({ error: 'AAB not ready or not found' });
          }
          res.download(job.aabPath, job.aabFileName || 'app-release.aab');
        });

        app.listen(PORT, () => console.log('XD AI Studio Build Server listening on :' + PORT));
    """.trimIndent()

    private val README_MD = """
        # XD AI Studio — Remote Linux Android Build Server

        Compile Native Android / React Native / Capacitor Gradle `.zip` projects and AI Studio / Vite web bundles on your own Linux server without GitHub. Supports Release APK, Debug APK, and Release APK + AAB targets, plus AAB -> universal APK conversion (`POST /api/convert-aab`, multipart field `aabFile`, optional form field `signing=debug|upload`; poll `statusUrl`, then download from `downloadUrl`). Optional: `BUILD_TIMEOUT_MS` (default 20 minutes), `CONVERT_TIMEOUT_MS` (default 5 minutes) and `JOB_RETENTION_MS` (default 24 hours). Converted APKs are signed with the server debug keystore by default (`signing=upload` uses the server upload keystore), so they will not update Play Store installs signed with the original key.

        ## Quick Deploy (Docker / Railway / Render / Fly.io / VPS)
        1. Upload these 3 files (`Dockerfile`, `package.json`, `server.js`) to a new repository or VPS.
        2. Deploy with Docker (port `8080`, recommended RAM: 4 GB).
        3. Required security: set environment variable `BUILD_API_KEY=your-secret-key` (server refuses to start without it).
        4. Open **XD AI Studio** on your phone -> **Account** (or **Remote Cloud Builder**) -> paste your Server URL (e.g. `https://your-app.onrender.com`) and the same API key!
    """.trimIndent()
}
