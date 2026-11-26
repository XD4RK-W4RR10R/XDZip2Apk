package com.example.ui.overlay

import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.db.SnippetEntity
import com.example.domain.FloatingTool
import com.example.domain.WindowSnapTarget
import com.example.service.OverlayTimerController
import com.example.service.TimerUiState
import com.example.ui.overlay.tools.CalculatorTool
import com.example.ui.overlay.tools.ClipsTool
import com.example.ui.overlay.tools.NotesTool
import com.example.ui.overlay.tools.TimerTool
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FloatingWindowContent(
    widthDp: Int,
    heightDp: Int,
    opacity: Float,
    activeTool: FloatingTool,
    noteText: String,
    isSavingNote: Boolean,
    snippets: List<SnippetEntity>,
    timerState: TimerUiState,
    timerController: OverlayTimerController,
    isKeyboardFocused: Boolean,
    onSelectTool: (FloatingTool) -> Unit,
    onNoteChange: (String) -> Unit,
    onAddSnippet: (String, String) -> Unit,
    onDeleteSnippet: (Long) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onSnapWindow: (WindowSnapTarget) -> Unit,
    onMinimizeToBubble: () -> Unit,
    onCloseOverlay: () -> Unit,
    onMoveStart: () -> Unit,
    onMoveDelta: (dxPx: Float, dyPx: Float) -> Unit,
    onMoveEnd: () -> Unit,
    onResizeStart: () -> Unit,
    onResizeDelta: (dxPx: Float, dyPx: Float) -> Unit,
    onResizeEnd: () -> Unit,
    onInputFocusChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var showOpacityPanel by remember { mutableStateOf(false) }
    var showSnapPanel by remember { mutableStateOf(false) }

    var moveDownRawX by remember { mutableFloatStateOf(0f) }
    var moveDownRawY by remember { mutableFloatStateOf(0f) }
    var resizeDownRawX by remember { mutableFloatStateOf(0f) }
    var resizeDownRawY by remember { mutableFloatStateOf(0f) }

    val cardBg = MaterialTheme.colorScheme.surface.copy(alpha = opacity.coerceIn(0.45f, 1.0f))
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = (opacity + 0.04f).coerceIn(0.5f, 1.0f)
    )

    Column(
        modifier = Modifier
            .size(width = widthDp.dp, height = heightDp.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(cardBg)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .testTag("floating_window_card")
    ) {
        // 1. Movable Title Bar + Window Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Drag handle region
            val dragDesc = stringResource(R.string.cd_drag_window)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = dragDesc }
                    .pointerInteropFilter { event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                moveDownRawX = event.rawX
                                moveDownRawY = event.rawY
                                onMoveStart()
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                onMoveDelta(event.rawX - moveDownRawX, event.rawY - moveDownRawY)
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                onMoveEnd()
                                true
                            }
                            else -> false
                        }
                    }
                    .padding(vertical = 6.dp)
                    .testTag("window_drag_header"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragIndicator,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "FloatDesk",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (isKeyboardFocused) {
                WindowControlIconButton(
                    icon = Icons.Rounded.KeyboardHide,
                    contentDescription = stringResource(R.string.cd_keyboard_toggle),
                    tint = MaterialTheme.colorScheme.secondary,
                    testTag = "window_hide_keyboard_button",
                    onClick = {
                        focusManager.clearFocus()
                        onInputFocusChanged(false)
                    }
                )
            }

            WindowControlIconButton(
                icon = Icons.Rounded.Opacity,
                contentDescription = stringResource(R.string.cd_opacity_control),
                tint = if (showOpacityPanel) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                testTag = "window_opacity_toggle",
                onClick = {
                    showOpacityPanel = !showOpacityPanel
                    if (showOpacityPanel) showSnapPanel = false
                }
            )

            WindowControlIconButton(
                icon = Icons.Rounded.PictureInPictureAlt,
                contentDescription = stringResource(R.string.cd_snap_control),
                tint = if (showSnapPanel) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                testTag = "window_snap_toggle",
                onClick = {
                    showSnapPanel = !showSnapPanel
                    if (showSnapPanel) showOpacityPanel = false
                }
            )

            WindowControlIconButton(
                icon = Icons.Rounded.Remove,
                contentDescription = stringResource(R.string.cd_minimize_window),
                tint = MaterialTheme.colorScheme.onSurface,
                testTag = "window_minimize_button",
                onClick = {
                    focusManager.clearFocus()
                    onMinimizeToBubble()
                }
            )

            WindowControlIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_close_window),
                tint = MaterialTheme.colorScheme.error,
                testTag = "window_close_button",
                onClick = {
                    focusManager.clearFocus()
                    onCloseOverlay()
                }
            )
        }

        // Optional Opacity Slider Drawer
        if (showOpacityPanel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Opacity",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = opacity,
                    onValueChange = onOpacityChange,
                    valueRange = 0.45f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .testTag("window_opacity_slider")
                )
                Text(
                    text = "${(opacity * 100).roundToInt()}%",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Optional Snap Bar
        if (showSnapPanel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WindowSnapTarget.entries.forEach { target ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable {
                                onSnapWindow(target)
                                showSnapPanel = false
                            }
                            .padding(vertical = 6.dp)
                            .testTag("snap_${target.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = target.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 2. Productivity Tool Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = opacity))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FloatingTool.entries.forEach { tool ->
                val selected = tool == activeTool
                val icon = when (tool) {
                    FloatingTool.NOTES -> Icons.Rounded.EditNote
                    FloatingTool.CALCULATOR -> Icons.Rounded.Calculate
                    FloatingTool.TIMER -> Icons.Rounded.Timer
                    FloatingTool.CLIPS -> Icons.Rounded.ContentPaste
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent
                        )
                        .clickable {
                            if (tool != FloatingTool.NOTES && tool != FloatingTool.CLIPS) {
                                focusManager.clearFocus()
                                onInputFocusChanged(false)
                            }
                            onSelectTool(tool)
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                        .testTag("overlay_tab_${tool.name.lowercase()}"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tool.label,
                        tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = tool.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 3. Active Tool Content
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (activeTool) {
                FloatingTool.NOTES -> NotesTool(
                    noteText = noteText,
                    isSaving = isSavingNote,
                    onNoteChange = onNoteChange,
                    onInputFocusChanged = onInputFocusChanged
                )
                FloatingTool.CALCULATOR -> CalculatorTool()
                FloatingTool.TIMER -> TimerTool(
                    state = timerState,
                    controller = timerController
                )
                FloatingTool.CLIPS -> ClipsTool(
                    snippets = snippets,
                    onAddSnippet = onAddSnippet,
                    onDeleteSnippet = onDeleteSnippet,
                    onInputFocusChanged = onInputFocusChanged
                )
            }
        }

        // 4. Bottom Status + Resize Handle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = opacity))
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${widthDp}×${heightDp}dp",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            )

            val resizeDesc = stringResource(R.string.cd_resize_handle)
            val resizeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .semantics { contentDescription = resizeDesc }
                    .testTag("window_resize_handle")
                    .pointerInteropFilter { event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                resizeDownRawX = event.rawX
                                resizeDownRawY = event.rawY
                                onResizeStart()
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                onResizeDelta(
                                    event.rawX - resizeDownRawX,
                                    event.rawY - resizeDownRawY
                                )
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                onResizeEnd()
                                true
                            }
                            else -> false
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    drawLine(
                        color = resizeColor,
                        start = Offset(size.width * 0.2f, size.height),
                        end = Offset(size.width, size.height * 0.2f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = resizeColor,
                        start = Offset(size.width * 0.58f, size.height),
                        end = Offset(size.width, size.height * 0.58f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun WindowControlIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(17.dp)
        )
    }
}
