package com.example.ui.overlay.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.OverlayTimerController
import com.example.service.TimerMode
import com.example.service.TimerUiState
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun TimerTool(
    state: TimerUiState,
    controller: OverlayTimerController,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Mode switcher (Stopwatch / Timer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TimerModePill(
                label = "Stopwatch",
                selected = state.mode == TimerMode.STOPWATCH,
                modifier = Modifier.weight(1f).testTag("timer_mode_stopwatch"),
                onClick = { controller.setMode(TimerMode.STOPWATCH) }
            )
            TimerModePill(
                label = "Timer",
                selected = state.mode == TimerMode.COUNTDOWN,
                modifier = Modifier.weight(1f).testTag("timer_mode_countdown"),
                onClick = { controller.setMode(TimerMode.COUNTDOWN) }
            )
        }

        if (state.mode == TimerMode.STOPWATCH) {
            StopwatchSection(state = state, controller = controller, modifier = Modifier.weight(1f))
        } else {
            CountdownSection(state = state, controller = controller, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun StopwatchSection(
    state: TimerUiState,
    controller: OverlayTimerController,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = OverlayTimerController.formatStopwatch(state.stopwatchElapsedMs),
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                color = if (state.isStopwatchRunning) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TimerActionButton(
                label = if (state.isStopwatchRunning) "Pause" else "Start",
                icon = if (state.isStopwatchRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                background = if (state.isStopwatchRunning) MaterialTheme.colorScheme.tertiaryContainer
                else MaterialTheme.colorScheme.primary,
                foreground = if (state.isStopwatchRunning) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1.2f).testTag("stopwatch_start_pause"),
                onClick = { controller.toggleStopwatch() }
            )
            TimerActionButton(
                label = "Lap",
                icon = Icons.Rounded.Flag,
                background = MaterialTheme.colorScheme.surfaceContainerHigh,
                foreground = MaterialTheme.colorScheme.onSurface,
                enabled = state.stopwatchElapsedMs > 0L,
                modifier = Modifier.weight(1f).testTag("stopwatch_lap"),
                onClick = { controller.recordLap() }
            )
            TimerActionButton(
                label = "Reset",
                icon = Icons.Rounded.Refresh,
                background = MaterialTheme.colorScheme.surfaceContainer,
                foreground = MaterialTheme.colorScheme.error,
                enabled = state.stopwatchElapsedMs > 0L || state.laps.isNotEmpty(),
                modifier = Modifier.weight(1f).testTag("stopwatch_reset"),
                onClick = { controller.resetStopwatch() }
            )
        }

        if (state.laps.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tap Lap to record split times",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(state.laps) { idx, lapMs ->
                    val lapNumber = state.laps.size - idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Lap #$lapNumber",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = OverlayTimerController.formatStopwatch(lapMs),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownSection(
    state: TimerUiState,
    controller: OverlayTimerController,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.countdownFinished) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { controller.dismissFinishedBanner() }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Time's up!",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Text(
                    text = "Dismiss",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = OverlayTimerController.formatCountdown(state.countdownRemainingMs),
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
                color = when {
                    state.countdownFinished -> MaterialTheme.colorScheme.secondary
                    state.isCountdownRunning -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }

        // Quick presets
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(1, 5, 10, 15).forEach { mins ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { controller.setCountdownPreset(mins) }
                        .padding(vertical = 7.dp)
                        .testTag("timer_preset_${mins}m"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${mins}m",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Fine adjusters when paused
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(-60 to "-1m", -10 to "-10s", 10 to "+10s", 60 to "+1m").forEach { (delta, label) ->
                val enabled = !state.isCountdownRunning
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHighest
                                .copy(alpha = if (enabled) 1f else 0.4f)
                        )
                        .clickable(enabled = enabled) { controller.adjustCountdownSeconds(delta) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (enabled) 1f else 0.4f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TimerActionButton(
                label = if (state.isCountdownRunning) "Pause" else "Start",
                icon = if (state.isCountdownRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                background = if (state.isCountdownRunning) MaterialTheme.colorScheme.tertiaryContainer
                else MaterialTheme.colorScheme.primary,
                foreground = if (state.isCountdownRunning) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1.4f).testTag("countdown_start_pause"),
                onClick = { controller.toggleCountdown() }
            )
            TimerActionButton(
                label = "Reset",
                icon = Icons.Rounded.Refresh,
                background = MaterialTheme.colorScheme.surfaceContainerHigh,
                foreground = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).testTag("countdown_reset"),
                onClick = { controller.resetCountdown() }
            )
        }
    }
}

@Composable
private fun TimerModePill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TimerActionButton(
    label: String,
    icon: ImageVector,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 1f else 0.4f
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(background.copy(alpha = alpha))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = foreground.copy(alpha = alpha),
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = foreground.copy(alpha = alpha)
        )
    }
}
