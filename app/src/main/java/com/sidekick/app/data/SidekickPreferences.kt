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
        get() {
            val saved = prefs.getString(KEY_GEMINI_MODEL, null)?.trim().orEmpty()
            if (saved.isEmpty() || saved == "gemini-2.5-flash") {
                return DEFAULT_MODEL
            }
            return saved
        }
        set(value) {
            val cleaned = value.trim().removePrefix("models/")
            prefs.edit().putString(KEY_GEMINI_MODEL, cleaned.ifEmpty { DEFAULT_MODEL }).apply()
        }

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
        private const val KEY_GEMINI_MODEL = "gemini_model"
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
        const val DEFAULT_TONE = "warm, natural, concise"
        const val DEFAULT_HIGHLIGHT_COLOR: Int = 0xFF00E5FF.toInt() // Cyan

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
