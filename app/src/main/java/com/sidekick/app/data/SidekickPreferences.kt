package com.sidekick.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Stores non-sensitive app preferences such as onboarding state, bubble edge position,
 * selected Gemini model, and reply tone.
 */
class SidekickPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()

    var bubbleSnappedRight: Boolean
        get() = prefs.getBoolean(KEY_BUBBLE_SNAPPED_RIGHT, true)
        set(value) = prefs.edit().putBoolean(KEY_BUBBLE_SNAPPED_RIGHT, value).apply()

    /** Vertical position stored as a 0.0..1.0 fraction of usable screen height so it survives rotation. */
    var bubbleYFraction: Float
        get() = prefs.getFloat(KEY_BUBBLE_Y_FRACTION, 0.35f).coerceIn(0.05f, 0.90f)
        set(value) = prefs.edit().putFloat(KEY_BUBBLE_Y_FRACTION, value.coerceIn(0.05f, 0.90f)).apply()

    var geminiModel: String
        get() = modelList.firstOrNull() ?: DEFAULT_MODEL
        set(value) {
            val cleaned = value.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
            val updated = listOf(cleaned) + modelList.filterNot { it == cleaned }
            modelList = updated
        }

    var modelList: List<String>
        get() {
            val raw = prefs.getString(KEY_MODEL_LIST, null)
            if (raw.isNullOrBlank()) {
                return DEFAULT_MODELS
            }
            val parsed = raw.lines()
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotEmpty() }
                .distinct()
            if (parsed.isEmpty() || parsed == LEGACY_V102_MODELS) {
                return DEFAULT_MODELS
            }
            return parsed
        }
        set(value) {
            val cleaned = value
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotEmpty() }
                .distinct()
            val toSave = if (cleaned.isEmpty()) DEFAULT_MODELS else cleaned
            prefs.edit().putString(KEY_MODEL_LIST, toSave.joinToString("\n")).apply()
        }

    fun resetModelListToDefault() {
        modelList = DEFAULT_MODELS
        clearLastWorkingModel()
    }

    var lastWorkingModel: String?
        get() = prefs.getString(KEY_LAST_WORKING_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() }
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_LAST_WORKING_MODEL).apply()
            } else {
                prefs.edit().putString(KEY_LAST_WORKING_MODEL, value.trim()).apply()
            }
        }

    var lastWorkingModelAtMs: Long
        get() = prefs.getLong(KEY_LAST_WORKING_MODEL_AT_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_WORKING_MODEL_AT_MS, value).apply()

    fun recordWorkingModel(model: String, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_LAST_WORKING_MODEL, model.trim())
            .putLong(KEY_LAST_WORKING_MODEL_AT_MS, nowMs)
            .apply()
    }

    fun clearLastWorkingModel() {
        prefs.edit()
            .remove(KEY_LAST_WORKING_MODEL)
            .remove(KEY_LAST_WORKING_MODEL_AT_MS)
            .apply()
    }

    fun getOrderedModelsForAttempt(nowMs: Long = System.currentTimeMillis()): List<String> =
        orderModelsWithSticky(
            configuredModels = modelList,
            lastWorkingModel = lastWorkingModel,
            lastWorkingAtMs = lastWorkingModelAtMs,
            nowMs = nowMs
        )

    var messagingTone: String
        get() = prefs.getString(KEY_MESSAGING_TONE, DEFAULT_TONE) ?: DEFAULT_TONE
        set(value) = prefs.edit().putString(KEY_MESSAGING_TONE, value).apply()

    var showHighlights: Boolean
        get() = prefs.getBoolean(KEY_SHOW_HIGHLIGHTS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_HIGHLIGHTS, value).apply()

    var highlightColorArgb: Int
        get() = prefs.getInt(KEY_HIGHLIGHT_COLOR, DEFAULT_HIGHLIGHT_COLOR)
        set(value) = prefs.edit().putInt(KEY_HIGHLIGHT_COLOR, value).apply()

    var updateRepo: String
        get() = prefs.getString(KEY_UPDATE_REPO, com.sidekick.app.BuildConfig.GITHUB_REPO)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: com.sidekick.app.BuildConfig.GITHUB_REPO
        set(value) = prefs.edit().putString(KEY_UPDATE_REPO, value.trim()).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, value).apply()

    var lastSeenVersionCode: Int
        get() = prefs.getInt(KEY_LAST_SEEN_VERSION_CODE, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_SEEN_VERSION_CODE, value).apply()

    var pendingWhatsNewVersion: String
        get() = prefs.getString(KEY_PENDING_WHATS_NEW_VERSION, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PENDING_WHATS_NEW_VERSION, value).apply()

    var pendingWhatsNewNotes: String
        get() = prefs.getString(KEY_PENDING_WHATS_NEW_NOTES, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PENDING_WHATS_NEW_NOTES, value).apply()

    companion object {
        private const val PREFS_NAME = "sidekick_prefs"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_BUBBLE_SNAPPED_RIGHT = "bubble_snapped_right"
        private const val KEY_BUBBLE_Y_FRACTION = "bubble_y_fraction"
        private const val KEY_MODEL_LIST = "gemini_model_list"
        private const val KEY_LAST_WORKING_MODEL = "last_working_model"
        private const val KEY_LAST_WORKING_MODEL_AT_MS = "last_working_model_at_ms"
        private const val KEY_MESSAGING_TONE = "messaging_tone"
        private const val KEY_SHOW_HIGHLIGHTS = "show_highlights"
        private const val KEY_HIGHLIGHT_COLOR = "highlight_color"
        private const val KEY_UPDATE_REPO = "update_repo"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
        private const val KEY_PENDING_WHATS_NEW_VERSION = "pending_whats_new_version"
        private const val KEY_PENDING_WHATS_NEW_NOTES = "pending_whats_new_notes"

        const val DEFAULT_MODEL = "gemini-3.8-flash"
        private val LEGACY_V102_MODELS: List<String> = listOf(
            "gemini-3.8-flash",
            "gemini-3.7-flash",
            "gemini-3.5-flash-lite"
        )
        /**
         * Ordered independent backends: note that `gemini-3.7-flash` is deprecated and
         * silently routed to `gemini-3.8-flash` on Google's side (sharing its 503 pool),
         * whereas `gemini-3.5-flash-lite`, `gemini-3.6-flash`, and `gemini-3.1-flash-lite`
         * run on separate serving pools.
         */
        val DEFAULT_MODELS: List<String> = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.1-flash-lite"
        )
        const val STICKY_MODEL_WINDOW_MS: Long = 10L * 60L * 1000L // 10 minutes
        const val DEFAULT_TONE = "warm, natural, concise"
        const val DEFAULT_HIGHLIGHT_COLOR: Int = 0xFF00E5FF.toInt() // Cyan

        fun orderModelsWithSticky(
            configuredModels: List<String>,
            lastWorkingModel: String?,
            lastWorkingAtMs: Long,
            nowMs: Long
        ): List<String> {
            val base = configuredModels
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotEmpty() }
                .distinct()
                .ifEmpty { DEFAULT_MODELS }

            val sticky = lastWorkingModel?.trim()?.removePrefix("models/")
            val withinWindow = sticky != null &&
                lastWorkingAtMs > 0L &&
                (nowMs - lastWorkingAtMs) in 0L..STICKY_MODEL_WINDOW_MS

            return if (withinWindow && sticky in base) {
                listOf(sticky!!) + base.filterNot { it == sticky }
            } else {
                base
            }
        }

        val HIGHLIGHT_COLOR_OPTIONS: List<Pair<String, Int>> = listOf(
            "Cyan" to 0xFF00E5FF.toInt(),
            "Indigo" to 0xFF6366F1.toInt(),
            "Emerald" to 0xFF10B981.toInt(),
            "Amber" to 0xFFF59E0B.toInt(),
            "Rose" to 0xFFF43F5E.toInt(),
            "White" to 0xFFFFFFFF.toInt()
        )
    }
}
