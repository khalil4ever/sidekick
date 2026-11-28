package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Skill for Android system settings and in-app settings screens.
 * Gives exact taps to reach the option and fix the problem.
 */
class SettingsHelpSkill : Skill {
    override val id: String = "settings_help"
    override val displayName: String = "Settings Help"
    override val priority: Int = 40

    override fun matches(context: SkillContext): Boolean {
        return context.normalizedContext == "settings"
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        val focus = if (!question.isNullOrBlank()) {
            "User's question (prioritize this): $question"
        } else {
            "Work out what setting the user is trying to change or fix, and give exact taps."
        }

        return """
            |Skill: Settings Guide
            |$focus
            |
            |Instructions:
            |- Give the exact tap-by-tap path using the real labels visible on screen (e.g., Tap "Notifications" → Toggle off "Promotions").
            |- Keep it to at most 3 short steps.
            |- Warn briefly if a toggle has an important side effect (like disabling backups or security).
            |${AnswerStyleRules.FORMAT_INSTRUCTIONS}
        """.trimMargin()
    }

    override fun buildPrompt(
        question: String?,
        screenshot: ScreenshotData?,
        context: SkillContext
    ): String {
        val base = buildPrompt(question, screenshot)
        return if (question.isNullOrBlank() && context.userGoal.isNotBlank()) {
            "$base\nDetected goal: ${context.userGoal}."
        } else {
            base
        }
    }
}
