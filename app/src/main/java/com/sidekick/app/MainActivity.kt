package com.sidekick.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.sidekick.app.capture.MediaProjectionHolder
import com.sidekick.app.data.SidekickPreferences
import com.sidekick.app.service.SidekickOverlayService
import com.sidekick.app.ui.home.HomeScreen
import com.sidekick.app.ui.onboarding.OnboardingScreen
import com.sidekick.app.ui.onboarding.PermissionStatus
import com.sidekick.app.ui.settings.SettingsScreen
import com.sidekick.app.ui.theme.SidekickTheme
import com.sidekick.app.ui.update.UpdateDialog
import com.sidekick.app.ui.update.UpdateDialogState
import com.sidekick.app.ui.update.WhatsNewDialog
import com.sidekick.app.update.ApkInstaller
import com.sidekick.app.update.DownloadResult
import com.sidekick.app.update.GitHubReleaseClient
import com.sidekick.app.update.ReleaseInfo
import com.sidekick.app.update.UpdateCheckResult
import com.sidekick.app.update.UpdateCheckWorker
import com.sidekick.app.util.NetworkUtils
import com.sidekick.app.util.PermissionUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

private enum class AppRoute {
    ONBOARDING,
    HOME,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private lateinit var app: SidekickApplication

    private var currentRoute by mutableStateOf(AppRoute.HOME)
    private var permissionStatus by mutableStateOf(
        PermissionStatus(
            hasOverlay = false,
            hasNotifications = false,
            hasScreenCapture = false,
            hasUsageAccess = false,
            hasBatteryExemption = false
        )
    )
    private var hasApiKey by mutableStateOf(false)
    private var modelList by mutableStateOf(SidekickPreferences.DEFAULT_MODELS)
    private var isTestingModels by mutableStateOf(false)
    private var modelTestResults by mutableStateOf<Map<String, com.sidekick.app.ai.ModelTestResult>>(emptyMap())
    private var messagingTone by mutableStateOf("")
    private var showHighlights by mutableStateOf(true)
    private var highlightColorArgb by mutableStateOf(SidekickPreferences.DEFAULT_HIGHLIGHT_COLOR)
    private var blockedPackages by mutableStateOf<Set<String>>(emptySet())
    private var startServiceAfterCaptureGrant = false

    // Self-update UI state
    private var autoCheckUpdates by mutableStateOf(true)
    private var updateRepo by mutableStateOf(BuildConfig.GITHUB_REPO)
    private var lastUpdateCheckMs by mutableStateOf(0L)
    private var isCheckingUpdates by mutableStateOf(false)
    private var updateStatusMessage by mutableStateOf<String?>(null)
    private var updateDialogState by mutableStateOf<UpdateDialogState?>(null)
    private var dismissedUpdateThisSession = false
    private var pendingInstallApkPath: String? = null
    private var downloadJob: Job? = null

    // "What's new" state (first launch after an update)
    private var whatsNewNotes by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshState()
        if (!granted) {
            Toast.makeText(
                this,
                "Notification permission is needed to keep Sidekick running.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            MediaProjectionHolder.set(result.resultCode, data)
            if (startServiceAfterCaptureGrant || SidekickOverlayService.isRunning.value) {
                if (PermissionUtils.hasOverlayPermission(this)) {
                    SidekickOverlayService.attachProjection(this)
                }
            }
            startServiceAfterCaptureGrant = false
            refreshState()
        } else {
            startServiceAfterCaptureGrant = false
            Toast.makeText(
                this,
                "Screen capture permission was denied.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as SidekickApplication

        currentRoute = when {
            intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true -> AppRoute.SETTINGS
            !app.sidekickPreferences.onboardingCompleted -> AppRoute.ONBOARDING
            else -> AppRoute.HOME
        }
        refreshState()
        checkFirstLaunchAfterUpdate()
        handleLaunchIntentExtras(intent)

        // Automatic update check on app launch (silent on failure)
        if (app.sidekickPreferences.autoCheckUpdates && !dismissedUpdateThisSession) {
            checkForUpdates(manual = false)
        }

        setContent {
            val isRunning by SidekickOverlayService.isRunning.collectAsState()
            val isProjectionActive by SidekickOverlayService.isProjectionActive.collectAsState()

            val effectivePermissions = permissionStatus.copy(
                hasScreenCapture = isProjectionActive || MediaProjectionHolder.hasPendingGrant()
            )

            SidekickTheme {
                when (currentRoute) {
                    AppRoute.ONBOARDING -> {
                        OnboardingScreen(
                            permissions = effectivePermissions,
                            onRequestOverlay = { requestOverlayPermission() },
                            onRequestNotifications = { requestNotificationPermission() },
                            onRequestScreenCapture = { requestScreenCapture(startServiceOnGrant = false) },
                            onRequestUsageAccess = { requestUsageAccessPermission() },
                            onRequestBatteryExemption = { requestBatteryOptimizationExemption() },
                            onCompleteOnboarding = {
                                app.sidekickPreferences.onboardingCompleted = true
                                currentRoute = AppRoute.HOME
                                if (MediaProjectionHolder.hasPendingGrant() &&
                                    PermissionUtils.hasOverlayPermission(this)
                                ) {
                                    SidekickOverlayService.attachProjection(this)
                                }
                            }
                        )
                    }

                    AppRoute.HOME -> {
                        HomeScreen(
                            isServiceRunning = isRunning,
                            isProjectionActive = isProjectionActive,
                            hasApiKey = hasApiKey,
                            permissions = effectivePermissions,
                            loadedSkills = app.skillRegistry.allSkills(),
                            onStartSidekick = { startSidekickFlow() },
                            onStopSidekick = { SidekickOverlayService.stop(this) },
                            onReconnectCapture = { requestScreenCapture(startServiceOnGrant = true) },
                            onOpenSettings = { currentRoute = AppRoute.SETTINGS },
                            onOpenOnboarding = { currentRoute = AppRoute.ONBOARDING }
                        )
                    }

                    AppRoute.SETTINGS -> {
                        SettingsScreen(
                            initialApiKey = app.securePreferences.geminiApiKey,
                            modelList = modelList,
                            isTestingModels = isTestingModels,
                            modelTestResults = modelTestResults,
                            messagingTone = messagingTone,
                            showHighlights = showHighlights,
                            highlightColorArgb = highlightColorArgb,
                            blockedPackages = blockedPackages,
                            loadedSkills = app.skillRegistry.allSkills(),
                            permissions = effectivePermissions,
                            currentVersionText = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            lastCheckedText = formatLastChecked(lastUpdateCheckMs),
                            autoCheckUpdates = autoCheckUpdates,
                            updateRepo = updateRepo,
                            isCheckingUpdates = isCheckingUpdates,
                            updateStatusMessage = updateStatusMessage,
                            onSaveApiKey = { key ->
                                app.securePreferences.geminiApiKey = key
                                hasApiKey = app.securePreferences.hasApiKey()
                            },
                            onUpdateModelList = { updated ->
                                app.sidekickPreferences.modelList = updated
                                modelList = app.sidekickPreferences.modelList
                            },
                            onResetModelsToDefault = {
                                app.sidekickPreferences.resetModelListToDefault()
                                modelList = app.sidekickPreferences.modelList
                                modelTestResults = emptyMap()
                            },
                            onTestConnection = { runModelConnectionTests() },
                            onSaveMessagingTone = { tone ->
                                app.sidekickPreferences.messagingTone = tone
                                messagingTone = tone
                            },
                            onToggleShowHighlights = { enabled ->
                                app.sidekickPreferences.showHighlights = enabled
                                showHighlights = enabled
                            },
                            onSelectHighlightColor = { colorArgb ->
                                app.sidekickPreferences.highlightColorArgb = colorArgb
                                highlightColorArgb = colorArgb
                            },
                            onAddBlockedPackage = { pkg ->
                                app.blockedAppsRepository.addBlockedPackage(pkg)
                                blockedPackages = app.blockedAppsRepository.getBlockedPackages()
                            },
                            onRemoveBlockedPackage = { pkg ->
                                app.blockedAppsRepository.removeBlockedPackage(pkg)
                                blockedPackages = app.blockedAppsRepository.getBlockedPackages()
                            },
                            onResetBlockedDefaults = {
                                app.blockedAppsRepository.resetToDefaults()
                                blockedPackages = app.blockedAppsRepository.getBlockedPackages()
                            },
                            onRequestBatteryExemption = { requestBatteryOptimizationExemption() },
                            onRequestUsageAccess = { requestUsageAccessPermission() },
                            onCheckForUpdates = { checkForUpdates(manual = true) },
                            onToggleAutoCheckUpdates = { enabled ->
                                app.sidekickPreferences.autoCheckUpdates = enabled
                                autoCheckUpdates = enabled
                                if (enabled) {
                                    UpdateCheckWorker.schedule(this)
                                } else {
                                    UpdateCheckWorker.cancel(this)
                                }
                            },
                            onSaveUpdateRepo = { repo ->
                                app.sidekickPreferences.updateRepo = repo
                                updateRepo = repo
                            },
                            onOpenGitHubRepo = { openGitHubRepoInBrowser() },
                            onBack = { currentRoute = AppRoute.HOME }
                        )
                    }
                }

                // Update pop-up
                val currentUpdateState = updateDialogState
                if (currentUpdateState != null) {
                    UpdateDialog(
                        state = currentUpdateState,
                        onConfirmUpdate = { release -> startUpdateDownload(release) },
                        onNotNow = {
                            dismissedUpdateThisSession = true
                            updateDialogState = null
                        },
                        onCancelDownload = {
                            downloadJob?.cancel()
                            downloadJob = null
                            updateDialogState = null
                        },
                        onRetryDownload = { release -> startUpdateDownload(release) },
                        onDismissFailed = { updateDialogState = null }
                    )
                }

                // "What's new" pop-up on first launch of a new version
                val notes = whatsNewNotes
                if (notes != null && currentUpdateState == null) {
                    WhatsNewDialog(
                        versionName = BuildConfig.VERSION_NAME,
                        releaseNotes = notes,
                        onOpenGitHubRepo = { openGitHubRepoInBrowser() },
                        onDismiss = {
                            whatsNewNotes = null
                            app.sidekickPreferences.pendingWhatsNewNotes = ""
                            app.sidekickPreferences.pendingWhatsNewVersion = ""
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            currentRoute = AppRoute.SETTINGS
        }
        handleLaunchIntentExtras(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshState()

        // Continue APK installation automatically after returning from "Install unknown apps"
        val pendingPath = pendingInstallApkPath
        if (pendingPath != null && ApkInstaller.canRequestPackageInstalls(this)) {
            pendingInstallApkPath = null
            val apkFile = File(pendingPath)
            if (apkFile.exists()) {
                launchPackageInstaller(apkFile)
            }
        }
    }

    private fun handleLaunchIntentExtras(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_SHOW_UPDATE_DIALOG, false)) {
            dismissedUpdateThisSession = false
            checkForUpdates(manual = false)
        }
        if (intent.getBooleanExtra(EXTRA_RECONNECT_AFTER_UPDATE, false)) {
            if (PermissionUtils.hasOverlayPermission(this)) {
                requestScreenCapture(startServiceOnGrant = true)
            }
        }
    }

    private fun checkFirstLaunchAfterUpdate() {
        val lastSeen = app.sidekickPreferences.lastSeenVersionCode
        val currentCode = BuildConfig.VERSION_CODE
        if (lastSeen != 0 && currentCode > lastSeen) {
            ApkInstaller.cleanupCachedApks(this)
            val savedNotes = app.sidekickPreferences.pendingWhatsNewNotes
            whatsNewNotes = savedNotes.ifBlank {
                "Sidekick has been updated to v${BuildConfig.VERSION_NAME}."
            }
        }
        if (lastSeen != currentCode) {
            app.sidekickPreferences.lastSeenVersionCode = currentCode
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        if (isCheckingUpdates) return
        if (!NetworkUtils.isInternetAvailable(this)) {
            if (manual) {
                updateStatusMessage = "No internet connection."
            }
            return
        }

        isCheckingUpdates = true
        if (manual) {
            updateStatusMessage = null
        }

        lifecycleScope.launch {
            val result = app.gitHubReleaseClient.checkLatestRelease(
                repoSlug = app.sidekickPreferences.updateRepo,
                installedVersionName = BuildConfig.VERSION_NAME
            )
            val now = System.currentTimeMillis()
            app.sidekickPreferences.lastUpdateCheckMs = now
            lastUpdateCheckMs = now
            isCheckingUpdates = false

            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    updateStatusMessage = "Update available: ${result.release.tagName}"
                    if (manual || !dismissedUpdateThisSession) {
                        updateDialogState = UpdateDialogState.Prompt(result.release)
                    }
                }

                UpdateCheckResult.UpToDate -> {
                    if (manual) {
                        updateStatusMessage = "You're up to date (v${BuildConfig.VERSION_NAME})."
                    }
                }

                UpdateCheckResult.Failed -> {
                    // Stay silent on automatic checks; show gentle note on manual check
                    if (manual) {
                        updateStatusMessage = "Could not check for updates right now."
                    }
                }
            }
        }
    }

    private fun startUpdateDownload(release: ReleaseInfo) {
        if (!NetworkUtils.isInternetAvailable(this)) {
            updateDialogState = UpdateDialogState.Failed(
                release = release,
                detailMessage = "No internet connection. Connect and try again."
            )
            return
        }

        downloadJob?.cancel()
        updateDialogState = UpdateDialogState.Downloading(
            release = release,
            percent = 0,
            statusText = "Downloading ${release.apkName}..."
        )

        downloadJob = lifecycleScope.launch {
            val result = app.gitHubReleaseClient.downloadAndVerify(
                release = release,
                targetDir = ApkInstaller.updatesCacheDir(this@MainActivity),
                onProgress = { pct ->
                    runOnUiThread {
                        if (updateDialogState is UpdateDialogState.Downloading) {
                            updateDialogState = UpdateDialogState.Downloading(
                                release = release,
                                percent = pct,
                                statusText = "Downloading ${release.apkName}..."
                            )
                        }
                    }
                },
                onVerifyingChecksum = {
                    runOnUiThread {
                        updateDialogState = UpdateDialogState.Downloading(
                            release = release,
                            percent = 100,
                            statusText = "Verifying SHA-256 checksum..."
                        )
                    }
                }
            )

            when (result) {
                is DownloadResult.Success -> {
                    // Save release notes for the post-update "What's new" screen
                    app.sidekickPreferences.pendingWhatsNewVersion = release.tagName
                    app.sidekickPreferences.pendingWhatsNewNotes = release.releaseNotes
                    updateDialogState = null
                    proceedToInstallApk(result.apkFile, release)
                }

                DownloadResult.ChecksumMismatch -> {
                    updateDialogState = UpdateDialogState.Failed(
                        release = release,
                        detailMessage = "Security check failed: APK SHA-256 checksum did not match. Installation blocked."
                    )
                }

                DownloadResult.Cancelled -> {
                    updateDialogState = null
                }

                is DownloadResult.Failed -> {
                    updateDialogState = UpdateDialogState.Failed(
                        release = release,
                        detailMessage = result.message
                    )
                }
            }
        }
    }

    private fun proceedToInstallApk(apkFile: File, release: ReleaseInfo) {
        if (!ApkInstaller.canRequestPackageInstalls(this)) {
            pendingInstallApkPath = apkFile.absolutePath
            Toast.makeText(
                this,
                "Allow \"Install unknown apps\" for Sidekick to continue updating.",
                Toast.LENGTH_LONG
            ).show()
            try {
                startActivity(ApkInstaller.createUnknownSourcesSettingsIntent(this))
            } catch (_: Exception) {
                pendingInstallApkPath = null
                updateDialogState = UpdateDialogState.Failed(
                    release = release,
                    detailMessage = "Could not open Android install permission settings."
                )
            }
            return
        }
        launchPackageInstaller(apkFile)
    }

    private fun launchPackageInstaller(apkFile: File) {
        val result = ApkInstaller.installApk(this, apkFile)
        if (result.isFailure) {
            Toast.makeText(
                this,
                result.exceptionOrNull()?.message ?: "Could not start installer.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openGitHubRepoInBrowser() {
        val url = GitHubReleaseClient.repoWebUrl(app.sidekickPreferences.updateRepo)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open browser for $url", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatLastChecked(timestampMs: Long): String {
        if (timestampMs <= 0L) return "Never"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(timestampMs))
    }

    private fun runModelConnectionTests() {
        if (isTestingModels) return
        val apiKey = app.securePreferences.geminiApiKey
        val modelsToTest = app.sidekickPreferences.modelList
        isTestingModels = true
        modelTestResults = emptyMap()

        lifecycleScope.launch {
            val results = LinkedHashMap<String, com.sidekick.app.ai.ModelTestResult>()
            for (model in modelsToTest) {
                val res = app.geminiApiClient.testModelConnection(apiKey, model)
                results[model] = res
                modelTestResults = results.toMap()
            }
            isTestingModels = false
        }
    }

    private fun refreshState() {
        permissionStatus = PermissionStatus(
            hasOverlay = PermissionUtils.hasOverlayPermission(this),
            hasNotifications = PermissionUtils.hasNotificationPermission(this),
            hasScreenCapture = SidekickOverlayService.isProjectionActive.value ||
                MediaProjectionHolder.hasPendingGrant(),
            hasUsageAccess = PermissionUtils.hasUsageAccessPermission(this),
            hasBatteryExemption = PermissionUtils.isIgnoringBatteryOptimizations(this)
        )
        hasApiKey = app.securePreferences.hasApiKey()
        modelList = app.sidekickPreferences.modelList
        messagingTone = app.sidekickPreferences.messagingTone
        showHighlights = app.sidekickPreferences.showHighlights
        highlightColorArgb = app.sidekickPreferences.highlightColorArgb
        blockedPackages = app.blockedAppsRepository.getBlockedPackages()
        autoCheckUpdates = app.sidekickPreferences.autoCheckUpdates
        updateRepo = app.sidekickPreferences.updateRepo
        lastUpdateCheckMs = app.sidekickPreferences.lastUpdateCheckMs
    }

    private fun startSidekickFlow() {
        if (!PermissionUtils.hasOverlayPermission(this)) {
            Toast.makeText(this, "Please allow Display over other apps first.", Toast.LENGTH_SHORT).show()
            requestOverlayPermission()
            return
        }
        if (!PermissionUtils.hasNotificationPermission(this)) {
            requestNotificationPermission()
            return
        }
        if (SidekickOverlayService.isProjectionActive.value || MediaProjectionHolder.hasPendingGrant()) {
            SidekickOverlayService.start(this)
        } else {
            requestScreenCapture(startServiceOnGrant = true)
        }
    }

    private fun requestOverlayPermission() {
        startActivity(PermissionUtils.createOverlaySettingsIntent(this))
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestScreenCapture(startServiceOnGrant: Boolean) {
        startServiceAfterCaptureGrant = startServiceOnGrant
        val intent = PermissionUtils.createEntireScreenCaptureIntent(this)
        screenCaptureLauncher.launch(intent)
    }

    private fun requestUsageAccessPermission() {
        startActivity(PermissionUtils.createUsageAccessSettingsIntent())
    }

    private fun requestBatteryOptimizationExemption() {
        try {
            startActivity(PermissionUtils.createBatteryOptimizationIntent(this))
        } catch (_: Exception) {
            Toast.makeText(
                this,
                "Could not open battery optimization settings on this device.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "extra_open_settings"
        const val EXTRA_SHOW_UPDATE_DIALOG = "extra_show_update_dialog"
        const val EXTRA_RECONNECT_AFTER_UPDATE = "extra_reconnect_after_update"
    }
}
