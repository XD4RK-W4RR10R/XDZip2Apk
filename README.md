<div align="center">

<img src="docs/logo.png" alt="XD AI Studio logo" width="120">

# ⚡XD AI Studio⚡

### Zip2Apk — Google AI Studio ZIP, HTML, website URL, or a native Android project → signed native APK & AAB, straight from your phone.

**No PC. No Android Studio.** Build on-device instantly, in the cloud with GitHub Actions, or on your own Linux build server.

**XDZip2Apk (GAISZip2Apk) means Google AI Studio Zip to Apk** — a **Zip2Apk (Zip to Apk)** tool that turns a Google AI Studio ZIP project into a signed Android APK or AAB.

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4)
![Min SDK](https://img.shields.io/badge/Android-7.0%2B-3DDC84)
![License](https://img.shields.io/badge/License-All%20Rights%20Reserved-red)<br>
![Downloads](https://img.shields.io/github/downloads/XD4RK-W4RR10R/XDZip2Apk/total?label=Downloads&color=FFB020)
![Latest Release](https://img.shields.io/github/v/release/XD4RK-W4RR10R/XDZip2Apk?label=Latest&color=00D084)
![Stars](https://img.shields.io/github/stars/XD4RK-W4RR10R/XDZip2Apk?label=Stars&color=8B5CF6)
![Forks](https://img.shields.io/github/forks/XD4RK-W4RR10R/XDZip2Apk?label=Forks&color=4285F4)

**[⬇ Download latest release](https://github.com/XD4RK-W4RR10R/XDZip2Apk/releases/latest)** · **[🌐 Website](https://xd4rk-w4rr10r.github.io/XDZip2Apk/)** · **[📦 All releases](https://github.com/XD4RK-W4RR10R/XDZip2Apk/releases)**

<img src="docs/readme-banner.jpg" alt="XD AI Studio — 3-step compilation workflow, flexible build architecture, AI auto-fix and APK utilities" width="100%">

</div>

---

## 📑 Table of contents

- [What it does](#-what-it-does)
- [Build modes](#-build-modes)
- [Features](#-features)
- [Quick start](#-quick-start)
- [Cloud signing with your own key (Play Store)](#cloud-signing-with-your-own-key-play-store)
- [Build from source](#-build-from-source)
- [Project layout](#-project-layout)
- [Original project](#-original-project)
- [License](#-license)

---

## ✨ What it does

| Source | Output | How |
|---|---|---|
| **Native Android ZIP** (Kotlin/Java Gradle project, Flutter, React Native, Capacitor) | **Direct native APK + AAB** | Your real native project is compiled as-is by GitHub Actions or your own server — no WebView wrapper added |
| **AI Studio / Vite / React ZIP** | Signed APK + AAB | CI runs the web build, bundles it offline into a native Kotlin app shell with splash, permissions, downloads, AdMob |
| **Single HTML file / inline HTML** | Signed APK + AAB | Same native shell, fully offline bundle |
| **Website URL** | Signed APK + AAB | Native shell app for any live site, with full WebView controls |
| **Pre-built APK inside a ZIP** | Re-signed APK | Extracted and re-signed on-device with your persistent signing key |

## 🔧 Build modes

1. **Instant on-device** — a real signed, installable APK generated on the phone in seconds, with a **persistent signing identity** so updates install over previous builds.
2. **GitHub Actions cloud** — a real Gradle/Kotlin Android project is generated and pushed to a **private** builder repo; Actions compiles Release APK, Debug APK, or **Release APK + Play Store AAB** and publishes a GitHub Release.
3. **Your own Linux server** — export the included Docker build-server kit, run it anywhere, and compile from the app with your own API key.

## 🚀 Features

- **Direct native builds** — native Android ZIPs compile as native apps; web sources get a native Kotlin shell (splash screen, offline page, runtime permissions, file uploads, downloads, pull-to-refresh, fullscreen, back navigation).
- **AI Build Doctor + auto-fix** — paste a free Gemini, Groq or OpenRouter API key; failed cloud builds are diagnosed from the real Actions log with exact fix steps, instant deterministic hints, and full-auto fixes (patch + rebuild, with a manual-confirm option) (package name, signing mode, peer-deps, AAB target, version code, app name) that apply and rebuild.
- **Live preview** — preview URL / HTML / ZIP web bundles in-app before building (console errors, file chooser, downloads), and preview built native APKs in a cloud Android emulator inside the app (optional free appetize.io token, device selector, shareable preview link).
- **Full app identity control** — app name, package name, version name/code, icon picker, orientation, accent colour, splash tagline/duration/background, offline message. Name, package, icon and permissions are auto-detected from your ZIP.
- **WebView controls** — JavaScript, DOM storage, zoom, file access, external-link routing, progress bar, custom User-Agent, custom JS injection.
- **Permissions** — auto-detected from source, manually overridable: Location, Camera, Microphone, Vibrate, Notifications. The generated app only grants what you enabled.
- **AdMob monetization** — your own AdMob App ID with **banner + interstitial** ads in the generated app.
- **Signing your way** — persistent on-device key, auto keystore in CI, GitHub Secrets keystore, or upload your own `.jks`. No hardcoded signing passwords.
- **Build tracking** — GitHub Actions runs with job steps, filters, auto-refresh, cancel/re-run, release downloads (APK + AAB), local build history.
- **APK / AAB Tools** — inspect any APK/AAB (package, version, SDK levels, permissions, label, signer fingerprint), size analyzer with per-category breakdown, extract `assets/` to ZIP, re-sign an APK with your persistent identity, replace its launcher icon and re-sign, rename its app label and re-sign, export your signing certificate, convert AAB→APK on your own build server (bundletool), or export a ready AAB→APK workflow.
- **Creator tools** — 5 offline HTML app templates (Portfolio, Business, Shop, Blog, Calculator), an icon generator (letter/emoji, colours, shapes → 512px PNG), a ZIP creator for packaging project files, and a Play Store listing generator (title, descriptions, keywords).
- **Secret-safe** — `.env` files and keystores inside your ZIP are never embedded in the APK or pushed to the builder repo.
- **Deep links + share target** — generated apps can open `myapp://open?url=…` links and receive shared text/links from other apps.
- **English | বাংলা** — switch the app language anytime with the EN | বাংলা toggle.
- **Export** — download the generated Gradle project as a ZIP, or copy the GitHub Actions workflow YAML.

## ⚡ Quick start

1. Install the APK from [Releases](../../releases).
2. Pick a source: **Project ZIP**, **HTML**, or **Website URL**.
3. Check the auto-detected name, package, icon and permissions; adjust anything.
4. Tap **Instant APK** for an on-device build, or connect GitHub (free account + token) for cloud APK/AAB builds.
5. Optional: add a free Gemini, Groq or OpenRouter API key in the AI Engine card for build-error diagnosis and auto-fix.

### Cloud signing with your own key (Play Store)

Add these secrets to your builder repository — the workflow fails loudly if they are missing instead of silently changing your signing identity:

- `RELEASE_KEYSTORE_BASE64` — base64 of your `.jks` keystore
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password

Without secrets, CI generates a fresh ephemeral keystore with a random password for that run only. That APK installs fine, but a later build will have a different signer, so set the secrets before publishing updates.

## 💻 Build from source

Requirements: Android Studio (or JDK 21 + Android SDK 36.1), Gradle 9.7.0 via the wrapper.

```bash
./gradlew :app:assembleDebug
```

Release builds use the `KEYSTORE_PATH`, `STORE_PASSWORD` and `KEY_PASSWORD` environment variables; see `.github/workflows/release-apk.yml`, which also builds the AAB and publishes a GitHub Release on `v*` tags or manual dispatch.

## 🗂 Project layout

- `app/` — the XD AI Studio Android app (Kotlin, Jetpack Compose, Room, DataStore)
- `stub-src/` — the native stub activity packaged into instant on-device APKs
- `.github/workflows/release-apk.yml` — CI release build (APK + AAB)

## 💡 Original project

XDZip2Apk / XD AI Studio is an original project by XD Jibon Mahmud (XD4RK-W4RR10R), designed and developed independently. It is not affiliated with or derived from any other ZIP-to-APK service.

## 📄 License

All rights reserved. See [LICENSE](LICENSE). Apps you build with XDZip2Apk from your own projects are yours.

**Author:** XD Jibon Mahmud ([XD4RK-W4RR10R](https://github.com/XD4RK-W4RR10R))
