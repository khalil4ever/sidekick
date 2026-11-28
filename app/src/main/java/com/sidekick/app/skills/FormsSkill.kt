package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Skill for web forms, sign-ups, checkouts, applications, and surveys.
 * Tells the user exactly what to enter in each visible field.
 */
class FormsSkill : Skill {
    override val id: String = "forms"
    override val displayName: String = "Forms"
    override val priority: Int = 30

    override fun matches(context: SkillContext): Boolean {
        return context.normalizedContext == "form"
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        val focus = if (!question.isNullOrBlank()) {
            "User's question (prioritize this): $question"
        } else {
            "Look at the form fields and any validation errors on screen, and tell the user what to enter in each field."
        }

        return """
            |Skill: Form Helper
            |$focus
            |
            |Instructions:
            |- Identify any highlighted errors or required fields first.
            |- List what to enter or select for each key field (in order, concise).
            |- Flag any tricky formatting rules (dates, phone numbers, checkboxes, opt-outs).
            |- Never invent sensitive personal info (like SSNs or card numbers); use clear placeholders.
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
