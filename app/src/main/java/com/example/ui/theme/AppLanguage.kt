package com.example.ui.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** App UI language: English or Bangla (Bengali script). */
enum class AppLanguage(val code: String, val label: String) {
    EN("en", "EN"),
    BN("bn", "বাংলা");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: EN
    }
}

/** Persists the chosen UI language on-device. */
class AppLanguageStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLanguage(): AppLanguage =
        AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.EN.code))

    fun saveLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    private companion object {
        const val PREFS_NAME = "app_language"
        const val KEY_LANGUAGE = "ui_language"
    }
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.EN }

/** Key UI strings. Deep dialog/log text stays English by design. */
data class AppStrings(
    val navStudio: String,
    val navBuilds: String,
    val navReleases: String,
    val navAccount: String,
    val heroEyebrow: String,
    val buildReadiness: String,
    val recentProjects: String,
    val appSource: String,
    val appSourceSubtitle: String,
    val targetWebsiteUrl: String,
    val fetchSiteInfo: String,
    val useIcon: String,
    val importHtml: String,
    val useTemplate: String,
    val chooseProjectZip: String,
    val livePreview: String,
    val saveDraft: String,
    val icon: String,
    val appName: String,
    val generateIcon: String,
    val reset: String,
    val packageName: String,
    val versionName: String,
    val versionCode: String,
    val screenOrientation: String,
    val brandAccentColor: String,
    val splashOffline: String,
    val autoDetectedPermissions: String,
    val connectionStatus: String,
    val copySetupLinks: String,
    val phoneAccount: String,
    val saveAccountOnPhone: String,
    val remoteServer: String,
    val saveUrl: String,
    val test: String,
    val githubCloudConnection: String,
    val connect: String,
    val getToken: String,
    val aiEngine: String,
    val aiEngineSubtitle: String,
    val remove: String,
    val saveKey: String,
    val testKey: String,
    val builderRepositories: String,
    val createGithubRepo: String,
    val repositoryName: String,
    val privateRepository: String,
    val create: String,
    val cancel: String,
    val builtApps: String,
    val searchBuilds: String,
    val apkInspector: String,
    val zipCreator: String,
    val playListing: String,
    val noBuiltAppsYet: String,
    val noBuildsMatch: String,
    val githubActionsPipeline: String,
    val copyError: String,
    val shareSummary: String,
    val shareApk: String,
    val saveAs: String,
    val install: String,
    val getApk: String,
    val rerun: String,
    val aiFixDiagnose: String,
    val releasesHub: String,
    val githubRepository: String,
    val savedStudioDrafts: String,
    val noReleasesLoadedYet: String,
    val viewReleaseOnGithub: String
)

val EnglishStrings = AppStrings(
    navStudio = "Studio",
    navBuilds = "Builds",
    navReleases = "Releases",
    navAccount = "Account",
    heroEyebrow = "INSTANT + CLOUD APK ENGINE",
    buildReadiness = "Build Readiness",
    recentProjects = "Recent projects — tap to load",
    appSource = "1. App Source",
    appSourceSubtitle = "Choose how your Android APK loads content",
    targetWebsiteUrl = "Target Website URL",
    fetchSiteInfo = "Fetch site info",
    useIcon = "Use icon",
    importHtml = "Import .html File",
    useTemplate = "Use a Template",
    chooseProjectZip = "Choose Project ZIP",
    livePreview = "Live Preview",
    saveDraft = "Save Draft",
    icon = "Icon",
    appName = "App Name",
    generateIcon = "Generate Icon",
    reset = "Reset",
    packageName = "Package Name (Application ID)",
    versionName = "Version Name",
    versionCode = "Version Code",
    screenOrientation = "Screen Orientation",
    brandAccentColor = "Brand Accent Color",
    splashOffline = "Splash Screen & Offline Fallback",
    autoDetectedPermissions = "Auto-Detected Permissions",
    connectionStatus = "Connection Status",
    copySetupLinks = "Copy setup links",
    phoneAccount = "Phone Account & Local Data",
    saveAccountOnPhone = "Save Account on Phone",
    remoteServer = "Remote Linux Build Server (No GitHub)",
    saveUrl = "Save URL",
    test = "Test",
    githubCloudConnection = "GitHub Cloud Connection",
    connect = "Connect",
    getToken = "Get Token",
    aiEngine = "AI Engine",
    aiEngineSubtitle = "Powers AI build-error diagnosis and auto-fix",
    remove = "Remove",
    saveKey = "Save key",
    testKey = "Test key",
    builderRepositories = "Builder Repositories",
    createGithubRepo = "Create GitHub Repository",
    repositoryName = "Repository Name",
    privateRepository = "Private Repository",
    create = "Create",
    cancel = "Cancel",
    builtApps = "Built Apps",
    searchBuilds = "Search builds",
    apkInspector = "APK / AAB Inspector",
    zipCreator = "ZIP Creator",
    playListing = "Play Listing",
    noBuiltAppsYet = "No Built Apps Yet",
    noBuildsMatch = "No Builds Match",
    githubActionsPipeline = "GitHub Actions Pipeline",
    copyError = "Copy Error",
    shareSummary = "Share Summary",
    shareApk = "Share APK",
    saveAs = "Save As",
    install = "Install",
    getApk = "Get APK",
    rerun = "Re-run",
    aiFixDiagnose = "AI Fix — Diagnose This Failure",
    releasesHub = "GitHub Releases APK Hub",
    githubRepository = "GitHub Repository (owner/repo)",
    savedStudioDrafts = "Saved Studio Drafts",
    noReleasesLoadedYet = "No Releases Loaded Yet",
    viewReleaseOnGithub = "View Release on GitHub"
)

val BanglaStrings = AppStrings(
    navStudio = "স্টুডিও",
    navBuilds = "বিল্ড",
    navReleases = "রিলিজ",
    navAccount = "অ্যাকাউন্ট",
    heroEyebrow = "ইনস্ট্যান্ট + ক্লাউড APK ইঞ্জিন",
    buildReadiness = "বিল্ড প্রস্তুতি",
    recentProjects = "সাম্প্রতিক প্রজেক্ট — লোড করতে ট্যাপ করুন",
    appSource = "১. অ্যাপের সোর্স",
    appSourceSubtitle = "আপনার Android APK কীভাবে কনটেন্ট লোড করবে বেছে নিন",
    targetWebsiteUrl = "ওয়েবসাইটের URL",
    fetchSiteInfo = "সাইটের তথ্য আনুন",
    useIcon = "আইকন ব্যবহার করুন",
    importHtml = ".html ফাইল ইমপোর্ট করুন",
    useTemplate = "টেমপ্লেট ব্যবহার করুন",
    chooseProjectZip = "প্রজেক্ট ZIP বেছে নিন",
    livePreview = "লাইভ প্রিভিউ",
    saveDraft = "ড্রাফট সেভ করুন",
    icon = "আইকন",
    appName = "অ্যাপের নাম",
    generateIcon = "আইকন তৈরি করুন",
    reset = "রিসেট",
    packageName = "প্যাকেজ নাম (Application ID)",
    versionName = "ভার্সন নাম",
    versionCode = "ভার্সন কোড",
    screenOrientation = "স্ক্রিনের দিক",
    brandAccentColor = "ব্র্যান্ডের রং",
    splashOffline = "স্প্ল্যাশ স্ক্রিন ও অফলাইন ফলব্যাক",
    autoDetectedPermissions = "অটো-শনাক্ত পারমিশন",
    connectionStatus = "সংযোগের অবস্থা",
    copySetupLinks = "সেটআপ লিংক কপি করুন",
    phoneAccount = "ফোন অ্যাকাউন্ট ও লোকাল ডেটা",
    saveAccountOnPhone = "ফোনে অ্যাকাউন্ট সেভ করুন",
    remoteServer = "রিমোট Linux বিল্ড সার্ভার (GitHub ছাড়া)",
    saveUrl = "URL সেভ করুন",
    test = "টেস্ট",
    githubCloudConnection = "GitHub ক্লাউড সংযোগ",
    connect = "সংযোগ করুন",
    getToken = "টোকেন নিন",
    aiEngine = "AI ইঞ্জিন",
    aiEngineSubtitle = "AI বিল্ড-এরর নির্ণয় ও অটো-ফিক্স চালায়",
    remove = "সরান",
    saveKey = "কী সেভ করুন",
    testKey = "কী টেস্ট করুন",
    builderRepositories = "বিল্ডার রিপোজিটরি",
    createGithubRepo = "GitHub রিপোজিটরি তৈরি করুন",
    repositoryName = "রিপোজিটরির নাম",
    privateRepository = "প্রাইভেট রিপোজিটরি",
    create = "তৈরি করুন",
    cancel = "বাতিল",
    builtApps = "তৈরি অ্যাপ",
    searchBuilds = "বিল্ড খুঁজুন",
    apkInspector = "APK / AAB পরীক্ষা",
    zipCreator = "ZIP তৈরি",
    playListing = "Play লিস্টিং",
    noBuiltAppsYet = "এখনো কোনো অ্যাপ তৈরি হয়নি",
    noBuildsMatch = "কোনো বিল্ড মিলল না",
    githubActionsPipeline = "GitHub Actions পাইপলাইন",
    copyError = "এরর কপি করুন",
    shareSummary = "সারাংশ শেয়ার করুন",
    shareApk = "APK শেয়ার করুন",
    saveAs = "সেভ করুন",
    install = "ইনস্টল",
    getApk = "APK নিন",
    rerun = "আবার চালান",
    aiFixDiagnose = "AI ফিক্স — এই ব্যর্থতা নির্ণয় করুন",
    releasesHub = "GitHub রিলিজ APK হাব",
    githubRepository = "GitHub রিপোজিটরি (owner/repo)",
    savedStudioDrafts = "সেভ করা স্টুডিও ড্রাফট",
    noReleasesLoadedYet = "এখনো কোনো রিলিজ লোড হয়নি",
    viewReleaseOnGithub = "GitHub-এ রিলিজ দেখুন"
)

fun appStringsFor(language: AppLanguage): AppStrings =
    if (language == AppLanguage.BN) BanglaStrings else EnglishStrings

@Composable
fun appStrings(): AppStrings = appStringsFor(LocalAppLanguage.current)
