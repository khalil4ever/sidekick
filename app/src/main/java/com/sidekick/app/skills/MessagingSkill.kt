package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Skill for chat and messaging apps (WhatsApp, Messenger, SMS, DMs, comments).
 * Drafts a ready-to-send reply matching the user's preferred tone.
 */
class MessagingSkill : Skill {
    override val id: String = "messaging"
    override val displayName: String = "Messaging"
    override val priority: Int = 20

    override fun matches(context: SkillContext): Boolean {
        return context.normalizedContext == "messaging"
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        return buildPromptWithTone(question, tone = "warm, natural, concise", detectedGoal = null)
    }

    override fun buildPrompt(
        question: String?,
        screenshot: ScreenshotData?,
        context: SkillContext
    ): String {
        return buildPromptWithTone(
            question = question,
            tone = context.userTone,
            detectedGoal = context.userGoal.takeIf { question.isNullOrBlank() && it.isNotBlank() }
        )
    }

    private fun buildPromptWithTone(
        question: String?,
        tone: String,
        detectedGoal: String?
    ): String {
        val focus = if (!question.isNullOrBlank()) {
            "User's request (prioritize this): $question"
        } else {
            "Read the latest messages on screen and draft a ready-to-send reply."
        }
        val goalNote = detectedGoal?.let { "\nDetected goal: $it." }.orEmpty()

        return """
            |Skill: Messaging & Replies
            |$focus$goalNote
            |User's preferred tone: $tone
            |
            |Instructions:
            |- Put the best ready-to-copy reply right in the first line (quoted cleanly).
            |- Match the user's tone and the conversation's vibe (don't sound robotic).
            |- Optionally give at most 2 quick alternative angles (e.g., shorter or firmer) as short bullets.
            |${AnswerStyleRules.FORMAT_INSTRUCTIONS}
        """.trimMargin()
    }
}
