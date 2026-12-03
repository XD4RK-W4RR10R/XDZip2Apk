package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.BuildPushProgressDialog
import com.example.ui.components.ForgeBoltMark
import com.example.ui.components.ForgeBackground
import com.example.ui.components.ForgeCutShape
import com.example.ui.components.ForgeGradientBrush
import com.example.ui.components.ZipperDivider
import com.example.ui.components.InstantApkResultDialog
import com.example.ui.screens.BuildsScreen
import com.example.ui.screens.GitHubScreen
import com.example.ui.screens.ReleasesScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.AppLanguageStore
import com.example.ui.theme.ApkForgeTheme
import com.example.ui.theme.LocalAppLanguage
import com.example.ui.theme.appStrings
import com.example.ui.viewmodel.ApkForgeViewModel
import java.io.File

object ForgeRoutes {
    const val STUDIO = "studio"
    const val BUILDS = "builds"
    const val RELEASES = "releases"
    const val GITHUB = "github"
}

private data class NavTabItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_TABS = listOf(
    NavTabItem(ForgeRoutes.STUDIO, R.string.nav_studio, Icons.Rounded.Build, Icons.Outlined.Build, "nav_studio"),
    NavTabItem(ForgeRoutes.BUILDS, R.string.nav_builds, Icons.Rounded.CloudQueue, Icons.Outlined.CloudQueue, "nav_builds"),
    NavTabItem(ForgeRoutes.RELEASES, R.string.nav_releases, Icons.Rounded.NewReleases, Icons.Outlined.NewReleases, "nav_releases"),
    NavTabItem(ForgeRoutes.GITHUB, R.string.nav_github, Icons.Rounded.Hub, Icons.Outlined.Hub, "nav_github")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: ApkForgeViewModel = viewModel()
            val isDarkTheme by vm.isDarkTheme.collectAsStateWithLifecycle()
            ApkForgeTheme(darkTheme = isDarkTheme) {
                ApkForgeApp(
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = { vm.toggleTheme() },
                    viewModel = vm
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkForgeApp(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    viewModel: ApkForgeViewModel = viewModel()
) {
    val context = LocalContext.current
    val languageStore = remember { AppLanguageStore(context) }
    var appLanguage by remember { mutableStateOf(languageStore.getLanguage()) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ForgeRoutes.STUDIO

    val snackbarHostState = remember { SnackbarHostState() }

    val config by viewModel.config.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val buildRecords by viewModel.buildRecords.collectAsStateWithLifecycle()
    val localAccountProfile by viewModel.localAccountProfile.collectAsStateWithLifecycle()
    val githubToken by viewModel.githubToken.collectAsStateWithLifecycle()
    val githubUser by viewModel.githubUser.collectAsStateWithLifecycle()
    val userRepos by viewModel.userRepos.collectAsStateWithLifecycle()
    val activeRepo by viewModel.activeRepo.collectAsStateWithLifecycle()
    val isConnectingGitHub by viewModel.isConnectingGitHub.collectAsStateWithLifecycle()
    val githubError by viewModel.githubError.collectAsStateWithLifecycle()
    val pushProgress by viewModel.pushProgress.collectAsStateWithLifecycle()
    val isBuildingInstantApk by viewModel.isBuildingInstantApk.collectAsStateWithLifecycle()
    val instantApkResult by viewModel.instantApkResult.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()

    val saveApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) {
            viewModel.saveInstantApkToUri(uri)
        }
    }
    val isLoadingRuns by viewModel.isLoadingRuns.collectAsStateWithLifecycle()
    val runsError by viewModel.runsError.collectAsStateWithLifecycle()
    val selectedRunJobs by viewModel.selectedRunJobs.collectAsStateWithLifecycle()
    val isLoadingJobs by viewModel.isLoadingJobs.collectAsStateWithLifecycle()
    val autoPollBuilds by viewModel.autoPollBuilds.collectAsStateWithLifecycle()
    val releases by viewModel.releases.collectAsStateWithLifecycle()
    val releasesRepoQuery by viewModel.releasesRepoQuery.collectAsStateWithLifecycle()
    val isLoadingReleases by viewModel.isLoadingReleases.collectAsStateWithLifecycle()
    val releasesError by viewModel.releasesError.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    CompositionLocalProvider(LocalAppLanguage provides appLanguage) {
    ForgeBackground {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val s = appStrings()
        val navLabel: (String) -> String = { route ->
            when (route) {
                ForgeRoutes.BUILDS -> s.navBuilds
                ForgeRoutes.RELEASES -> s.navReleases
                ForgeRoutes.GITHUB -> s.navAccount
                else -> s.navStudio
            }
        }
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                Column {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                        ) {
                            ForgeBoltMark(size = 34.dp)
                            Column {
                                Text(
                                    text = stringResource(id = R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "\u26A1 ZIP \u2192 NATIVE APK + AAB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                appLanguage =
                                    if (appLanguage == AppLanguage.EN) AppLanguage.BN
                                    else AppLanguage.EN
                                languageStore.saveLanguage(appLanguage)
                            },
                            modifier = Modifier.testTag("language_toggle_button")
                        ) {
                            Text(
                                text = if (appLanguage == AppLanguage.EN) "EN | বাংলা" else "বাংলা | EN",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle light or dark theme"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
                ZipperDivider(
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = Color.Transparent,
                        windowInsets = WindowInsets.navigationBars,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .clip(ForgeCutShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                            .border(
                                width = 1.dp,
                                brush = ForgeGradientBrush,
                                shape = ForgeCutShape
                            )
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(tab.route) },
                                icon = {
                                    Box(contentAlignment = Alignment.TopEnd) {
                                        Box(
                                            modifier = Modifier
                                                .clip(ForgeCutShape)
                                                .then(
                                                    if (selected) Modifier.background(ForgeGradientBrush)
                                                    else Modifier
                                                )
                                                .padding(horizontal = 16.dp, vertical = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = navLabel(tab.route),
                                                tint = if (selected) Color(0xFF06231A)
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bolt,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                },
                                label = { Text(navLabel(tab.route)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color(0xFF06231A),
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = Color.Transparent,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        modifier = Modifier
                            .fillMaxHeight()
                            .border(1.dp, ForgeGradientBrush, androidx.compose.ui.graphics.RectangleShape)
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(tab.route) },
                                icon = {
                                    Box(
                                        modifier = Modifier
                                            .clip(ForgeCutShape)
                                            .then(
                                                if (selected) Modifier.background(ForgeGradientBrush)
                                                else Modifier
                                            )
                                            .padding(horizontal = 14.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = navLabel(tab.route),
                                            tint = if (selected) Color(0xFF06231A)
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                label = { Text(navLabel(tab.route)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ForgeRoutes.STUDIO,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                    ) {
                        composable(ForgeRoutes.STUDIO) {
                            StudioScreen(
                                config = config,
                                githubUser = githubUser,
                                activeRepo = activeRepo,
                                isBuildingInstantApk = isBuildingInstantApk,
                                viewModel = viewModel,
                                onNavigateToGitHub = { navigateTo(ForgeRoutes.GITHUB) }
                            )
                        }
                        composable(ForgeRoutes.BUILDS) {
                            BuildsScreen(
                                buildRecords = buildRecords,
                                activeRepo = activeRepo,
                                runs = workflowRuns,
                                isLoading = isLoadingRuns,
                                error = runsError,
                                autoPoll = autoPollBuilds,
                                selectedRunJobs = selectedRunJobs,
                                isLoadingJobs = isLoadingJobs,
                                viewModel = viewModel,
                                onNavigateToStudio = { navigateTo(ForgeRoutes.STUDIO) },
                                onNavigateToReleases = {
                                    viewModel.refreshReleases()
                                    navigateTo(ForgeRoutes.RELEASES)
                                },
                                onNavigateToGitHub = { navigateTo(ForgeRoutes.GITHUB) },
                                onSaveBuildApkAs = { record ->
                                    viewModel.prepareApkSaveBytesFromBuild(record)
                                    saveApkLauncher.launch(record.apkFileName.ifBlank { "app-release.apk" })
                                },
                                onShareBuildApk = { record ->
                                    shareLocalApk(context, record.localApkPath, record.appName)
                                }
                            )
                        }
                        composable(ForgeRoutes.RELEASES) {
                            ReleasesScreen(
                                repoQuery = releasesRepoQuery,
                                releases = releases,
                                isLoading = isLoadingReleases,
                                error = releasesError,
                                savedProjects = savedProjects,
                                viewModel = viewModel,
                                onProjectLoaded = { navigateTo(ForgeRoutes.STUDIO) }
                            )
                        }
                        composable(ForgeRoutes.GITHUB) {
                            GitHubScreen(
                                localProfile = localAccountProfile,
                                savedDraftsCount = savedProjects.size,
                                builtApksCount = buildRecords.size,
                                token = githubToken,
                                user = githubUser,
                                repos = userRepos,
                                activeRepo = activeRepo,
                                isConnecting = isConnectingGitHub,
                                error = githubError,
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }
        }
    }

    }
    }

    BuildPushProgressDialog(
        progress = pushProgress,
        onDismiss = { viewModel.dismissPushProgress() },
        onViewBuildsTab = { navigateTo(ForgeRoutes.BUILDS) }
    )

    InstantApkResultDialog(
        result = instantApkResult,
        onSaveAs = {
            val fileName = instantApkResult?.fileName ?: "app-release.apk"
            instantApkResult?.let { viewModel.prepareApkSavePath(it.localApkPath) }
            saveApkLauncher.launch(fileName)
        },
        onShareApk = {
            instantApkResult?.let { res ->
                shareLocalApk(context, res.localApkPath, res.fileName)
            }
        },
        onViewBuilds = { navigateTo(ForgeRoutes.BUILDS) },
        onDismiss = { viewModel.dismissInstantApkResult() }
    )
}

private fun shareLocalApk(context: Context, localPath: String, label: String) {
    if (localPath.isBlank()) return
    val file = File(localPath)
    if (!file.exists()) return
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, label)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share APK"))
    }
}
