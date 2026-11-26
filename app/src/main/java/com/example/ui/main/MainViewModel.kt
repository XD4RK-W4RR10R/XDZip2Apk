package com.example.ui.main

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.FloatDeskApp
import com.example.data.db.SnippetEntity
import com.example.data.prefs.WindowSettings
import com.example.data.repository.FloatDeskRepository
import com.example.domain.BubbleSize
import com.example.domain.FloatingTool
import com.example.domain.OverlayStateCoordinator
import com.example.domain.OverlayStatus
import com.example.service.FloatDeskOverlayService
import com.example.util.DeviceReadiness
import com.example.util.PermissionHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MainDestination {
    CONTROL,
    WORKSPACE,
    SETUP
}

data class MainUiState(
    val readiness: DeviceReadiness = DeviceReadiness(
        overlayGranted = false,
        notificationGranted = true,
        batteryUnrestricted = false
    ),
    val overlayStatus: OverlayStatus = OverlayStatus(),
    val settings: WindowSettings = WindowSettings(),
    val scratchpadText: String = "",
    val snippets: List<SnippetEntity> = emptyList(),
    val isSavingNote: Boolean = false
)

class MainViewModel(
    application: Application,
    private val repository: FloatDeskRepository,
    private val coordinator: OverlayStateCoordinator
) : AndroidViewModel(application) {

    private val readinessFlow = MutableStateFlow(PermissionHelper.checkReadiness(application))
    private val noteDraftOverride = MutableStateFlow<String?>(null)
    private val isSavingNoteFlow = MutableStateFlow(false)
    private var saveJob: Job? = null

    val uiState: StateFlow<MainUiState> = combine(
        readinessFlow,
        coordinator.status,
        repository.windowSettings,
        repository.scratchpadText,
        repository.snippets,
        noteDraftOverride,
        isSavingNoteFlow
    ) { values ->
        val readiness = values[0] as DeviceReadiness
        val overlayStatus = values[1] as OverlayStatus
        val settings = values[2] as WindowSettings
        val dbNote = values[3] as String
        @Suppress("UNCHECKED_CAST")
        val snippets = values[4] as List<SnippetEntity>
        val draft = values[5] as String?
        val isSaving = values[6] as Boolean

        MainUiState(
            readiness = readiness,
            overlayStatus = overlayStatus,
            settings = settings,
            scratchpadText = draft ?: dbNote,
            snippets = snippets,
            isSavingNote = isSaving
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(readiness = PermissionHelper.checkReadiness(application))
    )

    fun refreshPermissions(context: Context) {
        readinessFlow.value = PermissionHelper.checkReadiness(context)
    }

    fun toggleBubbleService(context: Context): Boolean {
        val currentReadiness = PermissionHelper.checkReadiness(context)
        readinessFlow.value = currentReadiness
        if (!currentReadiness.overlayGranted) {
            return false
        }
        if (coordinator.status.value.isServiceRunning) {
            FloatDeskOverlayService.stop(context)
        } else {
            FloatDeskOverlayService.startBubble(context)
        }
        return true
    }

    fun openFloatingWindow(context: Context, tool: FloatingTool? = null): Boolean {
        val currentReadiness = PermissionHelper.checkReadiness(context)
        readinessFlow.value = currentReadiness
        if (!currentReadiness.overlayGranted) {
            return false
        }
        FloatDeskOverlayService.openWindow(context, tool)
        return true
    }

    fun stopOverlayService(context: Context) {
        FloatDeskOverlayService.stop(context)
    }

    fun setOpacity(opacity: Float) {
        viewModelScope.launch { repository.setOpacity(opacity) }
    }

    fun setBubbleSize(size: BubbleSize) {
        viewModelScope.launch { repository.setBubbleSize(size) }
    }

    fun setEdgeSnapBubble(enabled: Boolean) {
        viewModelScope.launch { repository.setEdgeSnapBubble(enabled) }
    }

    fun setRememberPosition(enabled: Boolean) {
        viewModelScope.launch { repository.setRememberPosition(enabled) }
    }

    fun resetWindowDefaults() {
        viewModelScope.launch {
            repository.setWindowDimensions(310, 390)
            repository.setWindowPosition(24, 140)
            repository.setBubblePosition(0, 240)
            repository.setOpacity(0.94f)
        }
    }

    fun updateScratchpad(text: String) {
        noteDraftOverride.value = text
        saveJob?.cancel()
        isSavingNoteFlow.value = true
        saveJob = viewModelScope.launch {
            delay(300)
            repository.saveScratchpad(text)
            isSavingNoteFlow.value = false
            noteDraftOverride.value = null
        }
    }

    fun addSnippet(title: String, content: String) {
        viewModelScope.launch { repository.addSnippet(title, content) }
    }

    fun deleteSnippet(id: Long) {
        viewModelScope.launch { repository.deleteSnippet(id) }
    }

    class Factory(private val app: FloatDeskApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                application = app,
                repository = app.container.repository,
                coordinator = app.container.overlayCoordinator
            ) as T
        }
    }
}
