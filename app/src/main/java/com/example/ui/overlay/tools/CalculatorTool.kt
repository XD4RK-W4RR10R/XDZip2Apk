package com.example.ui.overlay.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.CalculatorEngine
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.ClipboardHelper
import kotlinx.coroutines.delay

@Composable
fun CalculatorTool(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expression by remember { mutableStateOf("") }
    var displayResult by remember { mutableStateOf("0") }
    var isError by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    fun updatePreview(nextExpr: String) {
        expression = nextExpr
        if (nextExpr.isEmpty()) {
            displayResult = "0"
            isError = false
            return
        }
        CalculatorEngine.evaluate(nextExpr)
            .onSuccess {
                displayResult = it
                isError = false
            }
            .onFailure {
                // Keep last valid preview while typing an incomplete operator like "12+"
                isError = false
            }
    }

    fun evaluateFinal() {
        if (expression.isEmpty()) return
        CalculatorEngine.evaluate(expression)
            .onSuccess {
                displayResult = it
                expression = it
                isError = false
            }
            .onFailure {
                displayResult = "Error"
                isError = true
            }
    }

    fun appendToken(token: String) {
        val ops = setOf("+", "−", "×", "÷")
        if (isError) {
            expression = ""
            isError = false
        }
        val next = when {
            token in ops && expression.isEmpty() -> if (token == "−") "−" else ""
            token in ops && expression.lastOrNull()?.toString() in ops ->
                expression.dropLast(1) + token
            else -> expression + token
        }
        updatePreview(next)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Readout panel (tap to copy result)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .clickable {
                    if (!isError && ClipboardHelper.copyText(context, "FloatDesk Calc", displayResult)) {
                        copied = true
                    }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("calc_display_panel"),
            horizontalAlignment = Alignment.End
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (copied) "Copied!" else "Tap to copy",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (copied) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
                Text(
                    text = expression.ifEmpty { "0" },
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = displayResult,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 5-row compact arithmetic keypad
        val rows = listOf(
            listOf("C", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("(", ")", "0", ".", "=")
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rows.forEach { rowKeys ->
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowKeys.forEach { key ->
                        val isEquals = key == "="
                        val isOperator = key in setOf("÷", "×", "−", "+", "%")
                        val isClear = key == "C" || key == "⌫"

                        val bgColor = when {
                            isEquals -> MaterialTheme.colorScheme.primary
                            isOperator -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                            isClear -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        }
                        val fgColor = when {
                            isEquals -> MaterialTheme.colorScheme.onPrimary
                            isOperator -> MaterialTheme.colorScheme.onPrimaryContainer
                            key == "C" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        }

                        CalcKeyButton(
                            label = key,
                            background = bgColor,
                            foreground = fgColor,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("calc_key_$key"),
                            onClick = {
                                when (key) {
                                    "C" -> {
                                        expression = ""
                                        displayResult = "0"
                                        isError = false
                                    }
                                    "⌫" -> {
                                        if (expression.isNotEmpty()) {
                                            updatePreview(expression.dropLast(1))
                                        }
                                    }
                                    "=" -> evaluateFinal()
                                    else -> appendToken(key)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalcKeyButton(
    label: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            color = foreground
        )
    }
}
