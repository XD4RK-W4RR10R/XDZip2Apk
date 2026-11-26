package com.example.service

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.domain.OverlayStateCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TimerMode {
    STOPWATCH,
    COUNTDOWN
}

data class TimerUiState(
    val mode: TimerMode = TimerMode.STOPWATCH,
    val stopwatchElapsedMs: Long = 0L,
    val isStopwatchRunning: Boolean = false,
    val laps: List<Long> = emptyList(),
    val countdownInitialMs: Long = 5 * 60_000L,
    val countdownRemainingMs: Long = 5 * 60_000L,
    val isCountdownRunning: Boolean = false,
    val countdownFinished: Boolean = false
)

class OverlayTimerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val coordinator: OverlayStateCoordinator,
    private val onCountdownCompleted: () -> Unit
) {
    private val _state = MutableStateFlow(TimerUiState())
    val state: StateFlow<TimerUiState> = _state.asStateFlow()

    private var stopwatchBaseRealtimeMs: Long = 0L
    private var countdownEndRealtimeMs: Long = 0L
    private var tickJob: Job? = null

    fun setMode(mode: TimerMode) {
        _state.update { it.copy(mode = mode) }
    }

    fun toggleStopwatch() {
        val current = _state.value
        if (current.isStopwatchRunning) {
            val elapsed = current.stopwatchElapsedMs + (SystemClock.elapsedRealtime() - stopwatchBaseRealtimeMs)
            _state.update {
                it.copy(
                    isStopwatchRunning = false,
                    stopwatchElapsedMs = elapsed
                )
            }
            syncIndicator()
            stopTickLoopIfIdle()
        } else {
            stopwatchBaseRealtimeMs = SystemClock.elapsedRealtime()
            _state.update { it.copy(isStopwatchRunning = true) }
            syncIndicator()
            ensureTickLoop()
        }
    }

    fun recordLap() {
        val current = _state.value
        val total = if (current.isStopwatchRunning) {
            current.stopwatchElapsedMs + (SystemClock.elapsedRealtime() - stopwatchBaseRealtimeMs)
        } else {
            current.stopwatchElapsedMs
        }
        if (total <= 0L) return
        _state.update { it.copy(laps = listOf(total) + it.laps.take(19)) }
    }

    fun resetStopwatch() {
        _state.update {
            it.copy(
                isStopwatchRunning = false,
                stopwatchElapsedMs = 0L,
                laps = emptyList()
            )
        }
        syncIndicator()
        stopTickLoopIfIdle()
    }

    fun setCountdownPreset(minutes: Int) {
        val ms = (minutes.coerceIn(1, 180)) * 60_000L
        _state.update {
            it.copy(
                isCountdownRunning = false,
                countdownInitialMs = ms,
                countdownRemainingMs = ms,
                countdownFinished = false
            )
        }
        syncIndicator()
        stopTickLoopIfIdle()
    }

    fun adjustCountdownSeconds(deltaSeconds: Int) {
        val current = _state.value
        if (current.isCountdownRunning) return
        val next = (current.countdownRemainingMs + deltaSeconds * 1000L).coerceIn(10_000L, 180 * 60_000L)
        _state.update {
            it.copy(
                countdownInitialMs = next,
                countdownRemainingMs = next,
                countdownFinished = false
            )
        }
    }

    fun toggleCountdown() {
        val current = _state.value
        if (current.isCountdownRunning) {
            val remaining = (countdownEndRealtimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            _state.update {
                it.copy(
                    isCountdownRunning = false,
                    countdownRemainingMs = remaining
                )
            }
            syncIndicator()
            stopTickLoopIfIdle()
        } else {
            val startFrom = if (current.countdownRemainingMs <= 0L) {
                current.countdownInitialMs
            } else {
                current.countdownRemainingMs
            }
            countdownEndRealtimeMs = SystemClock.elapsedRealtime() + startFrom
            _state.update {
                it.copy(
                    isCountdownRunning = true,
                    countdownRemainingMs = startFrom,
                    countdownFinished = false
                )
            }
            syncIndicator()
            ensureTickLoop()
        }
    }

    fun resetCountdown() {
        val initial = _state.value.countdownInitialMs
        _state.update {
            it.copy(
                isCountdownRunning = false,
                countdownRemainingMs = initial,
                countdownFinished = false
            )
        }
        syncIndicator()
        stopTickLoopIfIdle()
    }

    fun dismissFinishedBanner() {
        _state.update { it.copy(countdownFinished = false) }
    }

    private fun ensureTickLoop() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                val cur = _state.value
                if (!cur.isStopwatchRunning && !cur.isCountdownRunning) {
                    break
                }

                val now = SystemClock.elapsedRealtime()
                var finishedJustNow = false

                _state.update { s ->
                    val nextStopwatch = if (s.isStopwatchRunning) {
                        val delta = now - stopwatchBaseRealtimeMs
                        stopwatchBaseRealtimeMs = now
                        s.stopwatchElapsedMs + delta
                    } else {
                        s.stopwatchElapsedMs
                    }

                    val nextCountdown = if (s.isCountdownRunning) {
                        (countdownEndRealtimeMs - now).coerceAtLeast(0L)
                    } else {
                        s.countdownRemainingMs
                    }

                    val stillRunningCountdown = s.isCountdownRunning && nextCountdown > 0L
                    if (s.isCountdownRunning && nextCountdown == 0L) {
                        finishedJustNow = true
                    }

                    s.copy(
                        stopwatchElapsedMs = nextStopwatch,
                        countdownRemainingMs = nextCountdown,
                        isCountdownRunning = stillRunningCountdown,
                        countdownFinished = s.countdownFinished || finishedJustNow
                    )
                }

                if (finishedJustNow) {
                    vibrateAlert()
                    onCountdownCompleted()
                }
                syncIndicator()

                delay(if (_state.value.isStopwatchRunning) 50L else 250L)
            }
        }
    }

    private fun stopTickLoopIfIdle() {
        val cur = _state.value
        if (!cur.isStopwatchRunning && !cur.isCountdownRunning) {
            tickJob?.cancel()
            tickJob = null
        }
    }

    private fun syncIndicator() {
        val cur = _state.value
        when {
            cur.isCountdownRunning -> {
                coordinator.setTimerIndicator(true, formatCompact(cur.countdownRemainingMs))
            }
            cur.isStopwatchRunning -> {
                coordinator.setTimerIndicator(true, formatCompact(cur.stopwatchElapsedMs))
            }
            else -> {
                coordinator.setTimerIndicator(false, null)
            }
        }
    }

    private fun vibrateAlert() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 220), -1)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(longArrayOf(0, 180, 120, 220), -1)
                }
            }
        }
    }

    fun release() {
        tickJob?.cancel()
        tickJob = null
        coordinator.setTimerIndicator(false, null)
    }

    companion object {
        fun formatStopwatch(ms: Long): String {
            val totalTenths = (ms / 100L)
            val tenths = totalTenths % 10
            val totalSeconds = totalTenths / 10
            val seconds = totalSeconds % 60
            val minutes = (totalSeconds / 60) % 60
            val hours = totalSeconds / 3600
            return if (hours > 0) {
                "%d:%02d:%02d.%d".format(hours, minutes, seconds, tenths)
            } else {
                "%02d:%02d.%d".format(minutes, seconds, tenths)
            }
        }

        fun formatCountdown(ms: Long): String {
            val totalSeconds = ((ms + 999L) / 1000L).coerceAtLeast(0L)
            val seconds = totalSeconds % 60
            val minutes = (totalSeconds / 60) % 60
            val hours = totalSeconds / 3600
            return if (hours > 0) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%02d:%02d".format(minutes, seconds)
            }
        }

        fun formatCompact(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val seconds = totalSeconds % 60
            val minutes = totalSeconds / 60
            return "%02d:%02d".format(minutes.coerceAtMost(99), seconds)
        }
    }
}
