package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.FloatDeskApp
import com.example.MainActivity
import com.example.R
import com.example.data.prefs.WindowSettings
import com.example.domain.FloatingTool
import com.example.domain.WindowSnapTarget
import com.example.ui.overlay.FloatingBubbleContent
import com.example.ui.overlay.FloatingWindowContent
import com.example.ui.theme.FloatDeskTheme
import com.example.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class FloatDeskOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val appContainer by lazy { (application as FloatDeskApp).container }
    private val repository by lazy { appContainer.repository }
    private val coordinator by lazy { appContainer.overlayCoordinator }

    private lateinit var timerController: OverlayTimerController

    private val lifecycleOwner = OverlayLifecycleOwner()

    private var bubbleView: ComposeView? = null
    private var windowView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var windowParams: WindowManager.LayoutParams? = null

    private val windowWidthDpState = MutableStateFlow(310)
    private val windowHeightDpState = MutableStateFlow(390)
    private val opacityState = MutableStateFlow(0.94f)
    private val activeToolState = MutableStateFlow(FloatingTool.NOTES)
    private val noteDraftState = MutableStateFlow("")
    private val isSavingNoteState = MutableStateFlow(false)
    private val isKeyboardFocusedState = MutableStateFlow(false)

    private var currentSettings = WindowSettings()
    private var noteSaveJob: Job? = null
    private var isForegroundStarted = false

    private var dragStartX = 0
    private var dragStartY = 0
    private var resizeStartWidthDp = 310
    private var resizeStartHeightDp = 390

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        lifecycleOwner.onCreate()
        createNotificationChannels()

        timerController = OverlayTimerController(
            context = this,
            scope = serviceScope,
            coordinator = coordinator,
            onCountdownCompleted = { postTimerFinishedNotification() }
        )

        serviceScope.launch {
            currentSettings = repository.windowSettings.first()
            windowWidthDpState.value = currentSettings.windowWidthDp
            windowHeightDpState.value = currentSettings.windowHeightDp
            opacityState.value = currentSettings.opacity
            activeToolState.value = currentSettings.lastTool
            coordinator.setActiveTool(currentSettings.lastTool)
        }

        serviceScope.launch {
            repository.windowSettings.collect { settings ->
                currentSettings = settings
            }
        }

        serviceScope.launch {
            repository.scratchpadText.collect { savedText ->
                if (!isSavingNoteState.value && noteDraftState.value != savedText) {
                    noteDraftState.value = savedText
                }
            }
        }

        coordinator.setServiceRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val action = intent?.action ?: ACTION_START_BUBBLE
        if (action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val requestedTool = intent?.getStringExtra(EXTRA_TOOL)
            ?.let { name -> FloatingTool.entries.firstOrNull { it.name == name } }
        if (requestedTool != null) {
            activeToolState.value = requestedTool
            coordinator.setActiveTool(requestedTool)
            serviceScope.launch { repository.setLastTool(requestedTool) }
        }

        val startExpanded = action == ACTION_OPEN_WINDOW
        ensureForeground(expanded = startExpanded)

        serviceScope.launch {
            // Ensure initial preferences are loaded before placing overlay
            currentSettings = repository.windowSettings.first()
            windowWidthDpState.value = currentSettings.windowWidthDp
            windowHeightDpState.value = currentSettings.windowHeightDp
            opacityState.value = currentSettings.opacity
            if (requestedTool == null) {
                activeToolState.value = currentSettings.lastTool
            }

            if (startExpanded) {
                showWindowOverlay()
            } else {
                showBubbleOverlay()
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        noteSaveJob?.cancel()
        timerController.release()
        removeBubbleView()
        removeWindowView()
        lifecycleOwner.onDestroy()
        coordinator.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureForeground(expanded: Boolean) {
        val notification = buildServiceNotification(expanded)
        if (!isForegroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
        } else {
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun showBubbleOverlay() {
        removeWindowView()
        isKeyboardFocusedState.value = false
        coordinator.setWindowExpanded(false)
        ensureForeground(expanded = false)

        if (bubbleView != null) return

        val (screenW, screenH) = getScreenSizePx()
        val bubblePx = dpToPx(currentSettings.bubbleSize.sizeDp + 8)
        val initialX = if (currentSettings.rememberPosition) {
            currentSettings.bubbleX.coerceIn(0, (screenW - bubblePx).coerceAtLeast(0))
        } else {
            0
        }
        val initialY = if (currentSettings.rememberPosition) {
            currentSettings.bubbleY.coerceIn(dpToPx(48), (screenH - bubblePx - dpToPx(48)).coerceAtLeast(dpToPx(48)))
        } else {
            screenH / 3
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val status by coordinator.status.collectAsStateWithLifecycle()
                val settings by repository.windowSettings.collectAsStateWithLifecycle(initialValue = currentSettings)
                FloatDeskTheme {
                    FloatingBubbleContent(
                        bubbleSize = settings.bubbleSize,
                        timerBadgeText = status.timerBadgeText,
                        onDragStart = {
                            dragStartX = params.x
                            dragStartY = params.y
                        },
                        onDragDelta = { dx, dy ->
                            val (sw, sh) = getScreenSizePx()
                            val sizePx = dpToPx(settings.bubbleSize.sizeDp + 8)
                            params.x = (dragStartX + dx.roundToInt()).coerceIn(0, (sw - sizePx).coerceAtLeast(0))
                            params.y = (dragStartY + dy.roundToInt()).coerceIn(dpToPx(24), (sh - sizePx - dpToPx(24)).coerceAtLeast(dpToPx(24)))
                            runCatching { windowManager.updateViewLayout(this, params) }
                        },
                        onDragEnd = {
                            val (sw, _) = getScreenSizePx()
                            val sizePx = dpToPx(settings.bubbleSize.sizeDp + 8)
                            if (settings.edgeSnapBubble) {
                                val centerX = params.x + sizePx / 2
                                params.x = if (centerX < sw / 2) 0 else (sw - sizePx).coerceAtLeast(0)
                                runCatching { windowManager.updateViewLayout(this, params) }
                            }
                            if (settings.rememberPosition) {
                                serviceScope.launch { repository.setBubblePosition(params.x, params.y) }
                            }
                        },
                        onTap = { showWindowOverlay() }
                    )
                }
            }
        }

        bubbleParams = params
        bubbleView = view
        lifecycleOwner.onResume()
        windowManager.addView(view, params)
    }

    private fun showWindowOverlay() {
        removeBubbleView()
        coordinator.setWindowExpanded(true)
        ensureForeground(expanded = true)

        if (windowView != null) return

        val (screenW, screenH) = getScreenSizePx()
        val maxWidthDp = (pxToDp(screenW) - 16).coerceAtLeast(250)
        val maxHeightDp = (pxToDp(screenH) - 72).coerceAtLeast(280)

        val clampedW = windowWidthDpState.value.coerceIn(240, maxWidthDp.coerceAtMost(440))
        val clampedH = windowHeightDpState.value.coerceIn(260, maxHeightDp.coerceAtMost(620))
        windowWidthDpState.value = clampedW
        windowHeightDpState.value = clampedH

        val widthPx = dpToPx(clampedW)
        val heightPx = dpToPx(clampedH)

        val initialX = if (currentSettings.rememberPosition) {
            currentSettings.windowX.coerceIn(0, (screenW - widthPx).coerceAtLeast(0))
        } else {
            ((screenW - widthPx) / 2).coerceAtLeast(0)
        }
        val initialY = if (currentSettings.rememberPosition) {
            currentSettings.windowY.coerceIn(dpToPx(32), (screenH - heightPx - dpToPx(24)).coerceAtLeast(dpToPx(32)))
        } else {
            dpToPx(72)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)

            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE && isKeyboardFocusedState.value) {
                    setOverlayKeyboardFocusable(false)
                }
                false
            }

            setContent {
                val widthDp by windowWidthDpState.collectAsStateWithLifecycle()
                val heightDp by windowHeightDpState.collectAsStateWithLifecycle()
                val opacity by opacityState.collectAsStateWithLifecycle()
                val activeTool by activeToolState.collectAsStateWithLifecycle()
                val noteText by noteDraftState.collectAsStateWithLifecycle()
                val isSavingNote by isSavingNoteState.collectAsStateWithLifecycle()
                val snippets by repository.snippets.collectAsStateWithLifecycle(initialValue = emptyList())
                val timerState by timerController.state.collectAsStateWithLifecycle()
                val isFocused by isKeyboardFocusedState.collectAsStateWithLifecycle()

                FloatDeskTheme {
                    FloatingWindowContent(
                        widthDp = widthDp,
                        heightDp = heightDp,
                        opacity = opacity,
                        activeTool = activeTool,
                        noteText = noteText,
                        isSavingNote = isSavingNote,
                        snippets = snippets,
                        timerState = timerState,
                        timerController = timerController,
                        isKeyboardFocused = isFocused,
                        onSelectTool = { tool ->
                            activeToolState.value = tool
                            coordinator.setActiveTool(tool)
                            serviceScope.launch { repository.setLastTool(tool) }
                        },
                        onNoteChange = { updated ->
                            noteDraftState.value = updated
                            scheduleNoteAutoSave(updated)
                        },
                        onAddSnippet = { title, content ->
                            serviceScope.launch { repository.addSnippet(title, content) }
                        },
                        onDeleteSnippet = { id ->
                            serviceScope.launch { repository.deleteSnippet(id) }
                        },
                        onOpacityChange = { nextOpacity ->
                            opacityState.value = nextOpacity
                            serviceScope.launch { repository.setOpacity(nextOpacity) }
                        },
                        onSnapWindow = { target -> snapWindowTo(target) },
                        onMinimizeToBubble = { showBubbleOverlay() },
                        onCloseOverlay = { stopSelf() },
                        onMoveStart = {
                            dragStartX = params.x
                            dragStartY = params.y
                        },
                        onMoveDelta = { dx, dy ->
                            val (sw, sh) = getScreenSizePx()
                            val curW = dpToPx(windowWidthDpState.value)
                            val curH = dpToPx(windowHeightDpState.value)
                            params.x = (dragStartX + dx.roundToInt()).coerceIn(0, (sw - curW).coerceAtLeast(0))
                            params.y = (dragStartY + dy.roundToInt()).coerceIn(dpToPx(24), (sh - curH - dpToPx(16)).coerceAtLeast(dpToPx(24)))
                            runCatching { windowManager.updateViewLayout(this, params) }
                        },
                        onMoveEnd = {
                            if (currentSettings.rememberPosition) {
                                serviceScope.launch { repository.setWindowPosition(params.x, params.y) }
                            }
                        },
                        onResizeStart = {
                            resizeStartWidthDp = windowWidthDpState.value
                            resizeStartHeightDp = windowHeightDpState.value
                        },
                        onResizeDelta = { dx, dy ->
                            val (sw, sh) = getScreenSizePx()
                            val maxW = (pxToDp(sw - params.x) - 8).coerceIn(240, 440)
                            val maxH = (pxToDp(sh - params.y) - 16).coerceIn(260, 620)
                            val nextW = (resizeStartWidthDp + pxToDp(dx.roundToInt())).coerceIn(240, maxW)
                            val nextH = (resizeStartHeightDp + pxToDp(dy.roundToInt())).coerceIn(260, maxH)
                            windowWidthDpState.value = nextW
                            windowHeightDpState.value = nextH
                        },
                        onResizeEnd = {
                            serviceScope.launch {
                                repository.setWindowDimensions(
                                    windowWidthDpState.value,
                                    windowHeightDpState.value
                                )
                            }
                        },
                        onInputFocusChanged = { focused ->
                            setOverlayKeyboardFocusable(focused)
                        }
                    )
                }
            }
        }

        windowParams = params
        windowView = view
        lifecycleOwner.onResume()
        windowManager.addView(view, params)
    }

    private fun setOverlayKeyboardFocusable(focusable: Boolean) {
        isKeyboardFocusedState.value = focusable
        val params = windowParams ?: return
        val view = windowView ?: return
        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val targetFlags = if (focusable) baseFlags else (baseFlags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        if (params.flags != targetFlags) {
            params.flags = targetFlags
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun snapWindowTo(target: WindowSnapTarget) {
        val params = windowParams ?: return
        val view = windowView ?: return
        val (sw, sh) = getScreenSizePx()
        val wPx = dpToPx(windowWidthDpState.value)
        val hPx = dpToPx(windowHeightDpState.value)
        val margin = dpToPx(12)
        val topMargin = dpToPx(42)

        when (target) {
            WindowSnapTarget.TOP -> {
                params.x = ((sw - wPx) / 2).coerceAtLeast(0)
                params.y = topMargin
            }
            WindowSnapTarget.BOTTOM -> {
                params.x = ((sw - wPx) / 2).coerceAtLeast(0)
                params.y = (sh - hPx - dpToPx(32)).coerceAtLeast(topMargin)
            }
            WindowSnapTarget.LEFT -> {
                params.x = margin
                params.y = ((sh - hPx) / 2).coerceAtLeast(topMargin)
            }
            WindowSnapTarget.RIGHT -> {
                params.x = (sw - wPx - margin).coerceAtLeast(0)
                params.y = ((sh - hPx) / 2).coerceAtLeast(topMargin)
            }
        }

        runCatching { windowManager.updateViewLayout(view, params) }
        if (currentSettings.rememberPosition) {
            serviceScope.launch { repository.setWindowPosition(params.x, params.y) }
        }
    }

    private fun scheduleNoteAutoSave(text: String) {
        noteSaveJob?.cancel()
        isSavingNoteState.value = true
        noteSaveJob = serviceScope.launch {
            delay(300)
            repository.saveScratchpad(text)
            isSavingNoteState.value = false
        }
    }

    private fun removeBubbleView() {
        bubbleView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun removeWindowView() {
        windowView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        windowView = null
        windowParams = null
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val overlayChannel = NotificationChannel(
                CHANNEL_OVERLAY,
                getString(R.string.overlay_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.overlay_notification_channel_desc)
                setShowBadge(false)
            }
            val timerChannel = NotificationChannel(
                CHANNEL_TIMER,
                "FloatDesk Timer Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(overlayChannel)
            notificationManager.createNotificationChannel(timerChannel)
        }
    }

    private fun buildServiceNotification(expanded: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, FloatDeskOverlayService::class.java).apply {
                action = if (expanded) ACTION_START_BUBBLE else ACTION_OPEN_WINDOW
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, FloatDeskOverlayService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_OVERLAY)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(
                getString(
                    if (expanded) R.string.overlay_notification_text_window
                    else R.string.overlay_notification_text_bubble
                )
            )
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                0,
                getString(if (expanded) R.string.overlay_action_minimize else R.string.overlay_action_open_window),
                toggleActionIntent
            )
            .addAction(0, getString(R.string.overlay_action_stop), stopIntent)
            .build()
    }

    private fun postTimerFinishedNotification() {
        if (!PermissionHelper.hasNotificationPermission(this)) return
        val openTimerIntent = PendingIntent.getService(
            this,
            201,
            Intent(this, FloatDeskOverlayService::class.java).apply {
                action = ACTION_OPEN_WINDOW
                putExtra(EXTRA_TOOL, FloatingTool.TIMER.name)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_TIMER)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(getString(R.string.timer_notification_title))
            .setContentText(getString(R.string.timer_notification_text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openTimerIntent)
            .build()

        notificationManager.notify(TIMER_NOTIFICATION_ID, notification)
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun getScreenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).roundToInt()
    }

    private fun pxToDp(px: Int): Int {
        return (px / resources.displayMetrics.density).roundToInt()
    }

    companion object {
        const val ACTION_START_BUBBLE = "com.example.floatdesk.ACTION_START_BUBBLE"
        const val ACTION_OPEN_WINDOW = "com.example.floatdesk.ACTION_OPEN_WINDOW"
        const val ACTION_STOP = "com.example.floatdesk.ACTION_STOP"
        const val EXTRA_TOOL = "extra_tool"

        private const val CHANNEL_OVERLAY = "floatdesk_overlay_channel"
        private const val CHANNEL_TIMER = "floatdesk_timer_channel"
        private const val NOTIFICATION_ID = 4101
        private const val TIMER_NOTIFICATION_ID = 4102

        fun startBubble(context: Context) {
            val intent = Intent(context, FloatDeskOverlayService::class.java).apply {
                action = ACTION_START_BUBBLE
            }
            startCompat(context, intent)
        }

        fun openWindow(context: Context, tool: FloatingTool? = null) {
            val intent = Intent(context, FloatDeskOverlayService::class.java).apply {
                action = ACTION_OPEN_WINDOW
                if (tool != null) putExtra(EXTRA_TOOL, tool.name)
            }
            startCompat(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatDeskOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.stopService(intent)
        }

        private fun startCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
