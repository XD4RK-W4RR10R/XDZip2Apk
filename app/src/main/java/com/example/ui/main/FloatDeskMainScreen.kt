package com.example.ui.main

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.util.PermissionHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatDeskMainScreen(
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var currentTab by rememberSaveable { mutableStateOf(MainDestination.CONTROL) }

    // Refresh permissions whenever returning from Android System Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions(context)
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("Notification permission declined. You can allow it in App Settings anytime.")
            }
        }
    }

    if (currentTab != MainDestination.CONTROL) {
        BackHandler { currentTab = MainDestination.CONTROL }
    }

    val navItems = listOf(
        Triple(MainDestination.CONTROL, stringResource(R.string.nav_control_hub), Pair(Icons.Rounded.Layers, Icons.Outlined.Layers)),
        Triple(MainDestination.WORKSPACE, stringResource(R.string.nav_workspace), Pair(Icons.Rounded.Description, Icons.Outlined.Description)),
        Triple(MainDestination.SETUP, stringResource(R.string.nav_setup_guide), Pair(Icons.Rounded.Tune, Icons.Outlined.Tune))
    )

    val setupNeedsAttention = !state.readiness.overlayGranted || !state.readiness.batteryUnrestricted

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        navItems.forEach { (dest, label, icons) ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    if (dest == MainDestination.SETUP && setupNeedsAttention) {
                                        BadgedBox(badge = { Badge() }) {
                                            Icon(
                                                imageVector = if (selected) icons.first else icons.second,
                                                contentDescription = label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) icons.first else icons.second,
                                            contentDescription = label
                                        )
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_tab_${dest.name.lowercase()}")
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
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navItems.forEach { (dest, label, icons) ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    if (dest == MainDestination.SETUP && setupNeedsAttention) {
                                        BadgedBox(badge = { Badge() }) {
                                            Icon(
                                                imageVector = if (selected) icons.first else icons.second,
                                                contentDescription = label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) icons.first else icons.second,
                                            contentDescription = label
                                        )
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_tab_${dest.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize()
                    ) {
                        when (currentTab) {
                            MainDestination.CONTROL -> ControlHubTab(
                                state = state,
                                onToggleBubble = {
                                    val launched = viewModel.toggleBubbleService(context)
                                    if (!launched) {
                                        currentTab = MainDestination.SETUP
                                        PermissionHelper.openOverlaySettings(context)
                                    }
                                },
                                onLaunchToolWindow = { tool ->
                                    val launched = viewModel.openFloatingWindow(context, tool)
                                    if (!launched) {
                                        currentTab = MainDestination.SETUP
                                        PermissionHelper.openOverlaySettings(context)
                                    }
                                },
                                onNavigateToSetup = { currentTab = MainDestination.SETUP },
                                onOpacityChange = viewModel::setOpacity,
                                onBubbleSizeChange = viewModel::setBubbleSize,
                                onEdgeSnapChange = viewModel::setEdgeSnapBubble,
                                onRememberPositionChange = viewModel::setRememberPosition,
                                onResetLayout = {
                                    viewModel.resetWindowDefaults()
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Reset floating window size and position to defaults.")
                                    }
                                }
                            )

                            MainDestination.WORKSPACE -> WorkspaceTab(
                                state = state,
                                onNoteChange = viewModel::updateScratchpad,
                                onAddSnippet = viewModel::addSnippet,
                                onDeleteSnippet = viewModel::deleteSnippet
                            )

                            MainDestination.SETUP -> SetupGuideTab(
                                state = state,
                                onOpenOverlaySettings = {
                                    PermissionHelper.openOverlaySettings(context)
                                },
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onOpenBatterySettings = {
                                    PermissionHelper.openBatteryOptimizationSettings(context)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
