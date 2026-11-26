package com.example.ui.main

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SetupGuideTab(
    state: MainUiState,
    onOpenOverlaySettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Setup & Reliability Guide",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Follow these steps so FloatDesk draws smoothly over apps and stays alive on low-to-mid-range Android phones.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Step 1: Display Over Other Apps
        item {
            SetupStepCard(
                stepNumber = "STEP 1",
                title = "Enable 'Display over other apps'",
                granted = state.readiness.overlayGranted,
                requiredLabel = "Required",
                icon = Icons.Rounded.Layers,
                steps = listOf(
                    "Tap 'Open Overlay Settings' below.",
                    "Find FloatDesk in the list of apps.",
                    "Toggle 'Allow display over other apps' ON.",
                    "Return to FloatDesk — status will update automatically."
                ),
                buttonLabel = if (state.readiness.overlayGranted) "Overlay Settings" else "Open Overlay Settings",
                testTag = "setup_overlay_button",
                onAction = onOpenOverlaySettings
            )
        }

        // Step 2: Battery Optimization Exemption
        item {
            SetupStepCard(
                stepNumber = "STEP 2",
                title = "Disable Battery Optimization",
                granted = state.readiness.batteryUnrestricted,
                requiredLabel = "Recommended",
                icon = Icons.Rounded.BatterySaver,
                steps = listOf(
                    "Tap 'Open Battery Settings' below.",
                    "Switch filter at the top from 'Not optimized' to 'All apps'.",
                    "Select FloatDesk and choose 'Don't optimize' / 'Unrestricted'.",
                    "This prevents Android from killing your floating bubble while multitasking."
                ),
                buttonLabel = if (state.readiness.batteryUnrestricted) "Battery Settings" else "Open Battery Settings",
                testTag = "setup_battery_button",
                onAction = onOpenBatterySettings
            )
        }

        // Step 3: Notifications (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                SetupStepCard(
                    stepNumber = "STEP 3",
                    title = "Allow Quiet Status Notification",
                    granted = state.readiness.notificationGranted,
                    requiredLabel = "Android 13+",
                    icon = Icons.Rounded.Notifications,
                    steps = listOf(
                        "Android 13/14 requires a silent foreground notification so you can expand or stop the bubble anytime.",
                        "Tap 'Allow Notifications' to show timer alerts and quick controls."
                    ),
                    buttonLabel = if (state.readiness.notificationGranted) "Granted" else "Allow Notifications",
                    buttonEnabled = !state.readiness.notificationGranted,
                    testTag = "setup_notification_button",
                    onAction = onRequestNotificationPermission
                )
            }
        }

        // Brand-Specific Background Protection Guide
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Phone Brand Anti-Kill Tips",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    BrandTipRow(
                        brand = "Xiaomi / Redmi / POCO (MIUI & HyperOS)",
                        tip = "App Info → Battery saver → No restrictions. Also enable 'Autostart' and 'Display pop-up windows while running in the background' under Other permissions."
                    )
                    BrandTipRow(
                        brand = "Realme / Oppo / OnePlus (ColorOS)",
                        tip = "App Info → Battery usage → Enable 'Allow background activity'. Lock FloatDesk in the Recents screen if your device has aggressive RAM cleaning."
                    )
                    BrandTipRow(
                        brand = "Samsung (One UI)",
                        tip = "App Info → Battery → Select 'Unrestricted'. Add FloatDesk to 'Never auto sleeping apps' in Device Care."
                    )
                    BrandTipRow(
                        brand = "Vivo / iQOO / Tecno / Infinix",
                        tip = "App Info → Battery → High background power consumption, and allow 'Display over other apps' + 'Background pop-ups'."
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupStepCard(
    stepNumber: String,
    title: String,
    granted: Boolean,
    requiredLabel: String,
    icon: ImageVector,
    steps: List<String>,
    buttonLabel: String,
    testTag: String,
    buttonEnabled: Boolean = true,
    onAction: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (granted) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (granted) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (granted) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "$stepNumber • $requiredLabel",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = if (granted) "Granted" else "Action needed",
                    tint = if (granted) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.tertiary
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                steps.forEachIndexed { index, step ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${index + 1}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (granted) {
                OutlinedButton(
                    onClick = onAction,
                    enabled = buttonEnabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    Text(buttonLabel)
                }
            } else {
                Button(
                    onClick = onAction,
                    enabled = buttonEnabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    Text(buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun BrandTipRow(brand: String, tip: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = brand,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = tip,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
