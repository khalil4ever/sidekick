package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Skill for card games, board games, puzzles, and mobile games.
 * Recommends one concrete next move, states what NOT to play, and explains why in one sentence.
 */
class GamesSkill : Skill {
    override val id: String = "games"
    override val displayName: String = "Games"
    override val priority: Int = 10

    override fun matches(context: SkillContext): Boolean {
        return context.normalizedContext == "game"
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        val focus = if (!question.isNullOrBlank()) {
            "User's specific question (prioritize this): $question"
        } else {
            "Analyze the current game state and give the best immediate move."
        }

        return """
            |Skill: Games Coach (Card, Board & Puzzle Games)
            |$focus
            |
            |Instructions:
            |1. Headline: Recommend ONE concrete next move (exact card, tile, piece, or action).
            |2. Explain WHY it is the best move in ONE crisp sentence.
            |3. Clearly state what NOT to play right now (the biggest trap or mistake to avoid).
            |4. If critical board/hand info is hidden or unclear, say so briefly and ask one question.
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
            "$base\nDetected game goal: ${context.userGoal}."
        } else {
            base
        }
    }
}
