package com.sidekick.app.awareness

/**
 * Provides lightweight contextual hints for well-known foreground app packages.
 * Passed to the DETECT step as an optional hint when Usage Access is granted.
 */
data class AppHint(
    val packageName: String,
    val appLabel: String,
    val suggestedContext: String?,
    val hintText: String
)

object AppContextHints {

    private val knownHints: Map<String, AppHint> = mapOf(
        // WhatsApp & Messenger
        "com.whatsapp" to AppHint(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            suggestedContext = "messaging",
            hintText = "User is in WhatsApp. Likely wants to draft a reply in their tone."
        ),
        "com.whatsapp.w4b" to AppHint(
            packageName = "com.whatsapp.w4b",
            appLabel = "WhatsApp Business",
            suggestedContext = "messaging",
            hintText = "User is in WhatsApp Business. Likely wants to draft a reply in their tone."
        ),
        "com.facebook.orca" to AppHint(
            packageName = "com.facebook.orca",
            appLabel = "Messenger",
            suggestedContext = "messaging",
            hintText = "User is in Messenger. Likely wants to draft a reply in their tone."
        ),
        "com.facebook.mlite" to AppHint(
            packageName = "com.facebook.mlite",
            appLabel = "Messenger Lite",
            suggestedContext = "messaging",
            hintText = "User is in Messenger Lite. Likely wants to draft a reply in their tone."
        ),
        "com.google.android.apps.messaging" to AppHint(
            packageName = "com.google.android.apps.messaging",
            appLabel = "Google Messages",
            suggestedContext = "messaging",
            hintText = "User is in Messages. Likely wants to draft a reply in their tone."
        ),
        "org.telegram.messenger" to AppHint(
            packageName = "org.telegram.messenger",
            appLabel = "Telegram",
            suggestedContext = "messaging",
            hintText = "User is in Telegram. Likely wants to draft a reply in their tone."
        ),
        "com.discord" to AppHint(
            packageName = "com.discord",
            appLabel = "Discord",
            suggestedContext = "messaging",
            hintText = "User is in Discord. Likely wants to draft a reply or understand a chat."
        ),

        // Facebook & Instagram
        "com.facebook.katana" to AppHint(
            packageName = "com.facebook.katana",
            appLabel = "Facebook",
            suggestedContext = null,
            hintText = "User is in Facebook. Likely wants help with posts, comments, or settings."
        ),
        "com.facebook.lite" to AppHint(
            packageName = "com.facebook.lite",
            appLabel = "Facebook Lite",
            suggestedContext = null,
            hintText = "User is in Facebook Lite. Likely wants help with posts, comments, or settings."
        ),
        "com.instagram.android" to AppHint(
            packageName = "com.instagram.android",
            appLabel = "Instagram",
            suggestedContext = null,
            hintText = "User is in Instagram. Likely wants help with posts, comments, DMs, or settings."
        ),

        // System Settings
        "com.android.settings" to AppHint(
            packageName = "com.android.settings",
            appLabel = "Android Settings",
            suggestedContext = "settings",
            hintText = "User is in Android Settings. Likely needs exact taps to change a setting or fix an issue."
        ),

        // Shopping
        "com.amazon.mShop.android.shopping" to AppHint(
            packageName = "com.amazon.mShop.android.shopping",
            appLabel = "Amazon",
            suggestedContext = "shopping",
            hintText = "User is shopping on Amazon. Likely wants product comparison, deal check, or summary."
        )
    )

    fun hintFor(packageName: String?): AppHint? {
        if (packageName.isNullOrBlank()) return null
        return knownHints[packageName]
    }

    fun formatForDetectPrompt(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        val hint = hintFor(packageName)
        return if (hint != null) {
            "Foreground app package: $packageName (${hint.appLabel}). Hint: ${hint.hintText}"
        } else {
            "Foreground app package: $packageName."
        }
    }
}
