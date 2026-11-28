package com.sidekick.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.sidekick.app.MainActivity
import com.sidekick.app.R
import com.sidekick.app.ScreenCapturePermissionActivity
import com.sidekick.app.SidekickApplication
import com.sidekick.app.ai.AssistantResult
import com.sidekick.app.ai.SidekickAssistant
import com.sidekick.app.awareness.ForegroundAppDetector
import com.sidekick.app.capture.CaptureResult
import com.sidekick.app.capture.MediaProjectionHolder
import com.sidekick.app.capture.ScreenCaptureManager
import com.sidekick.app.capture.ScreenshotData
import com.sidekick.app.data.ConversationMemory
import com.sidekick.app.overlay.OverlayController
import com.sidekick.app.overlay.OverlayPanelUiState
import com.sidekick.app.util.NetworkUtils
import com.sidekick.app.util.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the floating Sidekick bubble, MediaProjection screen capture,
 * blocked-app watcher, and adaptive Gemini assistant pipeline.
 */
class SidekickOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: SidekickApplication
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private lateinit var foregroundAppDetector: ForegroundAppDetector
    private lateinit var conversationMemory: ConversationMemory
    private lateinit var assistant: SidekickAssistant
    private lateinit var overlayController: OverlayController

    private val panelState = MutableStateFlow(OverlayPanelUiState())

    /** Most recent in-memory screenshot; never written to disk. */
    private var currentScreenshot: ScreenshotData? = null
    private var hasAnalyzedCurrentScreenshot: Boolean = false
    private var blockedAppMonitorJob: Job? = null
    private var activeRequestJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        app = application as SidekickApplication
        createNotificationChannel()

        conversationMemory = ConversationMemory(ConversationMemory.DEFAULT_MAX_TURNS)
        foregroundAppDetector = ForegroundAppDetector(this)
        assistant = SidekickAssistant(
            apiClient = app.geminiApiClient,
            skillRegistry = app.skillRegistry,
            conversationMemory = conversationMemory
        )
        screenCaptureManager = ScreenCaptureManager(
            context = this,
            onProjectionStopped = { handleProjectionStopped() }
        )
        overlayController = OverlayController(
            context = this,
            preferences = app.sidekickPreferences,
            uiState = panelState.asStateFlow(),
            onBubbleTapped = { handleBubbleTapped() },
            onQuestionChange = { text ->
                panelState.update { it.copy(questionInput = text) }
            },
            onHelpMeClick = { handleHelpMeClicked() },
            onRefreshScreenClick = { handleRefreshScreenClicked() },
            onClearHighlightsClick = { overlayController.clearHighlights() },
            onAlysionModeChange = { mode ->
                panelState.update { it.copy(alysionMode = mode) }
            },
            onReconnectClick = { launchReconnectPermission() },
            onOpenSettingsClick = { openAppSettings() },
            onRetryClick = { handleHelpMeClicked() },
            onClearChatClick = { handleClearConversation() },
            onHighlightsDismissed = {
                panelState.update { it.copy(hasActiveHighlights = false) }
            }
        )

        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_ATTACH_PROJECTION -> {
                startInForeground(includeMediaProjectionType = true)
                attachPendingProjectionIfAvailable()
                if (PermissionUtils.hasOverlayPermission(this)) {
                    overlayController.showBubble()
                }
                startBlockedAppMonitor()
                return START_STICKY
            }

            else -> {
                val hasGrant = MediaProjectionHolder.hasPendingGrant() ||
                    screenCaptureManager.isProjectionActive()
                startInForeground(includeMediaProjectionType = hasGrant)
                attachPendingProjectionIfAvailable()

                if (!PermissionUtils.hasOverlayPermission(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                overlayController.showBubble()
                overlayController.setReconnectRequired(!screenCaptureManager.isProjectionActive())
                panelState.update {
                    it.copy(projectionStopped = !screenCaptureManager.isProjectionActive())
                }
                startBlockedAppMonitor()
                return START_STICKY
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayController.onConfigurationChanged()
    }

    override fun onDestroy() {
        blockedAppMonitorJob?.cancel()
        activeRequestJob?.cancel()
        currentScreenshot = null
        overlayController.destroy()
        screenCaptureManager.release()
        serviceScope.cancel()
        _isRunning.value = false
        _isProjectionActive.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground(includeMediaProjectionType: Boolean) {
        val notification = buildNotification(isDisconnected = !includeMediaProjectionType)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (includeMediaProjectionType) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (includeMediaProjectionType) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
        } else {
            0
        }

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun attachPendingProjectionIfAvailable() {
        val grant = MediaProjectionHolder.consume() ?: return
        val attached = screenCaptureManager.attachProjection(grant.first, grant.second)
        _isProjectionActive.value = attached
        overlayController.setReconnectRequired(!attached)
        panelState.update {
            it.copy(
                projectionStopped = !attached,
                errorMessage = if (attached) null else "Screen capture permission could not be activated."
            )
        }
        updateNotification(isDisconnected = !attached)
    }

    private fun handleProjectionStopped() {
        _isProjectionActive.value = false
        overlayController.setReconnectRequired(true)
        panelState.update {
            it.copy(
                projectionStopped = true,
                isLoading = false
            )
        }
        updateNotification(isDisconnected = true)
    }

    private fun handleBubbleTapped() {
        if (!screenCaptureManager.isProjectionActive()) {
            panelState.update {
                it.copy(
                    projectionStopped = true,
                    errorMessage = null
                )
            }
            overlayController.openPanel()
            return
        }

        serviceScope.launch {
            val captured = captureFreshScreenshot()
            overlayController.openPanel()
            if (!captured) return@launch

            panelState.update {
                it.copy(
                    hasScreenshot = true,
                    errorMessage = null,
                    showOpenSettingsAction = false
                )
            }
        }
    }

    private fun handleHelpMeClicked() {
        activeRequestJob?.cancel()
        activeRequestJob = serviceScope.launch {
            val apiKey = app.securePreferences.geminiApiKey
            if (apiKey.isBlank()) {
                panelState.update {
                    it.copy(
                        errorMessage = "Add your Gemini API key in Settings to get started.",
                        showOpenSettingsAction = true
                    )
                }
                return@launch
            }

            if (!NetworkUtils.isInternetAvailable(this@SidekickOverlayService)) {
                panelState.update {
                    it.copy(
                        errorMessage = "No internet connection. Connect and try again.",
                        showOpenSettingsAction = false
                    )
                }
                return@launch
            }

            val typedQuestion = panelState.value.questionInput.trim()

            // Follow-up mode: if we already analyzed the current screenshot and user typed a follow-up,
            // answer without re-capturing the screen (using the last 5 turns + cached screenshot).
            if (hasAnalyzedCurrentScreenshot && typedQuestion.isNotEmpty() && !conversationMemory.isEmpty()) {
                runFollowUp(apiKey, typedQuestion)
                return@launch
            }

            // Ensure we have a screenshot in memory
            val screenshot = currentScreenshot ?: run {
                if (!screenCaptureManager.isProjectionActive()) {
                    panelState.update {
                        it.copy(
                            projectionStopped = true,
                            errorMessage = "Screen capture is paused. Tap to reconnect."
                        )
                    }
                    return@launch
                }
                val ok = captureFreshScreenshot()
                if (!ok) return@launch
                currentScreenshot
            } ?: return@launch

            runAnalyzeScreen(apiKey, screenshot, typedQuestion.ifEmpty { null })
        }
    }

    private fun handleRefreshScreenClicked() {
        activeRequestJob?.cancel()
        activeRequestJob = serviceScope.launch {
            if (!screenCaptureManager.isProjectionActive()) {
                panelState.update {
                    it.copy(
                        projectionStopped = true,
                        errorMessage = "Screen capture is paused. Tap to reconnect."
                    )
                }
                return@launch
            }

            val ok = captureFreshScreenshot()
            if (!ok) return@launch

            val apiKey = app.securePreferences.geminiApiKey
            if (apiKey.isBlank()) {
                panelState.update {
                    it.copy(
                        errorMessage = "Screen refreshed! Add your Gemini API key in Settings.",
                        showOpenSettingsAction = true
                    )
                }
                return@launch
            }

            if (!NetworkUtils.isInternetAvailable(this@SidekickOverlayService)) {
                panelState.update {
                    it.copy(
                        errorMessage = "No internet connection. Connect and try again.",
                        showOpenSettingsAction = false
                    )
                }
                return@launch
            }

            val screenshot = currentScreenshot ?: return@launch
            val question = panelState.value.questionInput.trim().ifEmpty { null }
            runAnalyzeScreen(apiKey, screenshot, question)
        }
    }

    private suspend fun captureFreshScreenshot(): Boolean {
        val foregroundPkg = foregroundAppDetector.getForegroundPackageName()
            ?.takeIf { it != packageName }

        if (app.blockedAppsRepository.isBlocked(foregroundPkg)) {
            panelState.update {
                it.copy(
                    errorMessage = "Sidekick is paused for this app (privacy blocklist).",
                    showOpenSettingsAction = false
                )
            }
            return false
        }

        val captureResult = overlayController.withOverlaysHiddenForCapture {
            screenCaptureManager.captureScreen(foregroundPackage = foregroundPkg)
        }

        return when (captureResult) {
            is CaptureResult.Success -> {
                currentScreenshot = captureResult.screenshot
                hasAnalyzedCurrentScreenshot = false
                panelState.update {
                    it.copy(
                        hasScreenshot = true,
                        projectionStopped = false,
                        errorMessage = null,
                        showOpenSettingsAction = false
                    )
                }
                true
            }

            CaptureResult.BlockedBySecureApp -> {
                currentScreenshot = null
                hasAnalyzedCurrentScreenshot = false
                panelState.update {
                    it.copy(
                        hasScreenshot = false,
                        isLoading = false,
                        errorMessage = "This app doesn't allow screen capture.",
                        showOpenSettingsAction = false
                    )
                }
                false
            }

            CaptureResult.ProjectionStopped -> {
                handleProjectionStopped()
                false
            }

            is CaptureResult.Error -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = captureResult.message,
                        showOpenSettingsAction = false
                    )
                }
                false
            }
        }
    }

    private suspend fun runAnalyzeScreen(
        apiKey: String,
        screenshot: ScreenshotData,
        question: String?
    ) {
        panelState.update {
            it.copy(
                isLoading = true,
                statusText = "Reading screen & choosing skill...",
                errorMessage = null,
                showOpenSettingsAction = false,
                showRetryAction = false
            )
        }

        val orderedModels = app.sidekickPreferences.getOrderedModelsForAttempt()
        val primaryModel = app.sidekickPreferences.modelList.firstOrNull()
            ?: com.sidekick.app.data.SidekickPreferences.DEFAULT_MODEL

        val result = assistant.analyzeScreen(
            apiKey = apiKey,
            orderedModels = orderedModels,
            primaryConfiguredModel = primaryModel,
            screenshot = screenshot,
            userQuestion = question,
            userTone = app.sidekickPreferences.messagingTone,
            alysionMode = panelState.value.alysionMode,
            onStatusUpdate = { status ->
                panelState.update { it.copy(statusText = status) }
            },
            onModelSucceeded = { model ->
                app.sidekickPreferences.recordWorkingModel(model)
            }
        )

        applyAssistantResult(result, markAnalyzed = true, sourceScreenshot = screenshot)
    }

    private suspend fun runFollowUp(apiKey: String, question: String) {
        panelState.update {
            it.copy(
                isLoading = true,
                statusText = "Thinking...",
                errorMessage = null,
                showOpenSettingsAction = false,
                showRetryAction = false
            )
        }

        val orderedModels = app.sidekickPreferences.getOrderedModelsForAttempt()
        val primaryModel = app.sidekickPreferences.modelList.firstOrNull()
            ?: com.sidekick.app.data.SidekickPreferences.DEFAULT_MODEL

        val result = assistant.askFollowUp(
            apiKey = apiKey,
            orderedModels = orderedModels,
            primaryConfiguredModel = primaryModel,
            question = question,
            cachedScreenshot = currentScreenshot,
            alysionMode = panelState.value.alysionMode,
            onStatusUpdate = { status ->
                panelState.update { it.copy(statusText = status) }
            },
            onModelSucceeded = { model ->
                app.sidekickPreferences.recordWorkingModel(model)
            }
        )

        applyAssistantResult(result, markAnalyzed = false, sourceScreenshot = null)
    }

    private fun applyAssistantResult(
        result: AssistantResult,
        markAnalyzed: Boolean,
        sourceScreenshot: ScreenshotData?
    ) {
        when (result) {
            is AssistantResult.Success -> {
                if (markAnalyzed) {
                    hasAnalyzedCurrentScreenshot = true
                }

                // Draw highlights only for fresh screen analyses (never redraw on follow-ups)
                val highlightsVisible = if (!result.isFollowUp && sourceScreenshot != null) {
                    val drawnCount = overlayController.showHighlights(
                        boxes = result.answer.highlights,
                        screenshot = sourceScreenshot
                    )
                    drawnCount > 0
                } else {
                    panelState.value.hasActiveHighlights
                }

                panelState.update {
                    it.copy(
                        isLoading = false,
                        statusText = "",
                        questionInput = "",
                        turns = conversationMemory.getTurns(),
                        activeSkillId = result.skillId,
                        activeSkillName = result.skillName,
                        detectedContext = result.detectedContext,
                        hasActiveHighlights = highlightsVisible,
                        errorMessage = null,
                        showOpenSettingsAction = false,
                        showRetryAction = false
                    )
                }
            }

            AssistantResult.MissingApiKey -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Check your Gemini API key in Settings",
                        showOpenSettingsAction = true,
                        showRetryAction = false
                    )
                }
            }

            is AssistantResult.InvalidApiKey -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Check your Gemini API key in Settings",
                        showOpenSettingsAction = true,
                        showRetryAction = false
                    )
                }
            }

            AssistantResult.ModelUnavailable -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "This AI model is no longer available. Open Settings and change the model name.",
                        showOpenSettingsAction = true,
                        showRetryAction = false
                    )
                }
            }

            AssistantResult.NoInternet -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "No internet connection. Check Wi-Fi or mobile data.",
                        showOpenSettingsAction = false,
                        showRetryAction = true
                    )
                }
            }

            AssistantResult.Overloaded -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Gemini is overloaded right now. Please try again in a minute.",
                        showOpenSettingsAction = false,
                        showRetryAction = true
                    )
                }
            }

            AssistantResult.QuotaExceeded -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "API key quota/rate limit reached (HTTP 429). Wait a minute or check your key in Settings.",
                        showOpenSettingsAction = false,
                        showRetryAction = true
                    )
                }
            }

            is AssistantResult.Error -> {
                panelState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.message,
                        showOpenSettingsAction = false,
                        showRetryAction = false
                    )
                }
            }
        }
    }

    private fun handleClearConversation() {
        overlayController.clearHighlights()
        assistant.clearConversation()
        hasAnalyzedCurrentScreenshot = false
        panelState.update {
            it.copy(
                turns = emptyList(),
                activeSkillId = null,
                activeSkillName = null,
                detectedContext = null,
                hasActiveHighlights = false,
                errorMessage = null
            )
        }
    }

    private fun launchReconnectPermission() {
        overlayController.closePanel()
        val intent = Intent(this, ScreenCapturePermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun openAppSettings() {
        overlayController.closePanel()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
        }
        startActivity(intent)
    }

    private fun startBlockedAppMonitor() {
        if (blockedAppMonitorJob?.isActive == true) return
        blockedAppMonitorJob = serviceScope.launch(Dispatchers.Default) {
            while (isActive) {
                val fgPkg = foregroundAppDetector.getForegroundPackageName()
                val shouldHide = fgPkg != null && app.blockedAppsRepository.isBlocked(fgPkg)
                overlayController.setHiddenForBlockedApp(shouldHide)
                delay(BLOCKED_APP_POLL_MS)
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(isDisconnected: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(isDisconnected))
    }

    private fun buildNotification(isDisconnected: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, SidekickOverlayService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (isDisconnected) {
            getString(R.string.notification_text_disconnected)
        } else {
            getString(R.string.notification_text)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                getString(R.string.notification_action_stop),
                stopIntent
            )
            .build()
    }

    companion object {
        const val ACTION_START = "com.sidekick.app.action.START"
        const val ACTION_STOP = "com.sidekick.app.action.STOP"
        const val ACTION_ATTACH_PROJECTION = "com.sidekick.app.action.ATTACH_PROJECTION"

        private const val CHANNEL_ID = "sidekick_overlay_channel"
        private const val NOTIFICATION_ID = 4201
        private const val BLOCKED_APP_POLL_MS = 1_500L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isProjectionActive = MutableStateFlow(false)
        val isProjectionActive: StateFlow<Boolean> = _isProjectionActive.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, SidekickOverlayService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun attachProjection(context: Context) {
            val intent = Intent(context, SidekickOverlayService::class.java).apply {
                action = ACTION_ATTACH_PROJECTION
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SidekickOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
