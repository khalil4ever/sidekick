package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Fallback skill used when confidence < 0.6 or no specialized skill matches.
 * Covers explaining the screen, summarizing/translating text, spotting mistakes, and comparing products.
 */
class GeneralSkill : Skill {
    override val id: String = ID
    override val displayName: String = "General"
    override val priority: Int = Int.MAX_VALUE

    override fun matches(context: SkillContext): Boolean = true

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        val goalLine = if (!question.isNullOrBlank()) {
            "User's question (prioritize this): $question"
        } else {
            "The user did not type a question. Work out what they are doing and what they are likely stuck on, then help proactively."
        }

        return """
            |Skill: General Assistant
            |$goalLine
            |
            |Depending on what is on screen, do whichever is most helpful right now:
            |- Explain what the screen is showing or asking for
            |- Summarize or translate dense/foreign text
            |- Spot mistakes, typos, or hidden gotchas
            |- Compare products, prices, or options clearly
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
            "$base\nDetected context: ${context.normalizedContext}. Likely goal: ${context.userGoal}."
        } else {
            base
        }
    }

    companion object {
        const val ID = "general"
    }
}
