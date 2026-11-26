package com.example.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class OverlayStatus(
    val isServiceRunning: Boolean = false,
    val isWindowExpanded: Boolean = false,
    val activeTool: FloatingTool = FloatingTool.NOTES,
    val isStopwatchOrTimerRunning: Boolean = false,
    val timerBadgeText: String? = null
)

class OverlayStateCoordinator {
    private val _status = MutableStateFlow(OverlayStatus())
    val status: StateFlow<OverlayStatus> = _status.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _status.update {
            if (running) it.copy(isServiceRunning = true)
            else it.copy(isServiceRunning = false, isWindowExpanded = false)
        }
    }

    fun setWindowExpanded(expanded: Boolean) {
        _status.update { it.copy(isWindowExpanded = expanded) }
    }

    fun setActiveTool(tool: FloatingTool) {
        _status.update { it.copy(activeTool = tool) }
    }

    fun setTimerIndicator(running: Boolean, badgeText: String?) {
        _status.update {
            it.copy(
                isStopwatchOrTimerRunning = running,
                timerBadgeText = badgeText
            )
        }
    }
}
