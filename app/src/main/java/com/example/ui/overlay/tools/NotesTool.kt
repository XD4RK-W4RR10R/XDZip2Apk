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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.InterFontFamily
import com.example.util.ClipboardHelper
import kotlinx.coroutines.delay

@Composable
fun NotesTool(
    noteText: String,
    isSaving: Boolean,
    onNoteChange: (String) -> Unit,
    onInputFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }
    var lastClearedText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1600)
            copiedFeedback = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Action & status bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isSaving) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.secondary
                        )
                )
                Text(
                    text = if (isSaving) "Saving..." else "Auto-saved",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "• ${noteText.length} ch",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (lastClearedText != null && noteText.isEmpty()) {
                    CompactActionChip(
                        label = "Undo",
                        icon = Icons.Rounded.Undo,
                        tint = MaterialTheme.colorScheme.tertiary,
                        testTag = "notes_undo_button",
                        onClick = {
                            lastClearedText?.let { restored ->
                                onNoteChange(restored)
                                lastClearedText = null
                            }
                        }
                    )
                }

                CompactActionChip(
                    label = if (copiedFeedback) "Copied" else "Copy",
                    icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    tint = if (copiedFeedback) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    contentDesc = stringResource(R.string.cd_copy_notes),
                    testTag = "notes_copy_button",
                    enabled = noteText.isNotEmpty(),
                    onClick = {
                        if (ClipboardHelper.copyText(context, "FloatDesk Note", noteText)) {
                            copiedFeedback = true
                        }
                    }
                )

                CompactActionChip(
                    label = "Clear",
                    icon = Icons.Rounded.DeleteOutline,
                    tint = MaterialTheme.colorScheme.error,
                    contentDesc = stringResource(R.string.cd_clear_notes),
                    testTag = "notes_clear_button",
                    enabled = noteText.isNotEmpty(),
                    onClick = {
                        lastClearedText = noteText
                        onNoteChange("")
                    }
                )
            }
        }

        // Scratchpad editor area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(10.dp)
        ) {
            if (noteText.isEmpty()) {
                Text(
                    text = "Jot quick notes, phone numbers, or ideas here.\nAuto-saved locally as you type.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                )
            }
            BasicTextField(
                value = noteText,
                onValueChange = {
                    if (lastClearedText != null && it.isNotEmpty()) {
                        lastClearedText = null
                    }
                    onNoteChange(it)
                },
                textStyle = TextStyle(
                    fontFamily = InterFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("notes_editor_input")
                    .onFocusChanged { onInputFocusChanged(it.isFocused) }
            )
        }
    }
}

@Composable
internal fun CompactActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    testTag: String,
    contentDesc: String = label,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.14f * alpha))
            .border(1.dp, tint.copy(alpha = 0.28f * alpha), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = tint.copy(alpha = alpha),
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint.copy(alpha = alpha)
        )
    }
}
