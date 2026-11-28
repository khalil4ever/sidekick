package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

/**
 * Specialized skill for Digimon Alysion (mobile card game).
 * Uses priority 1 so it always wins over [GamesSkill] (10) and [GeneralSkill] (Int.MAX_VALUE)
 * whenever a Digimon card battle is detected on screen.
 */
class DigimonAlysionSkill : Skill {
    override val id: String = ID
    override val displayName: String = "Digimon Alysion"
    override val priority: Int = 1

    override fun matches(context: SkillContext): Boolean =
        matches(context, null)

    override fun matches(context: SkillContext, screenshot: ScreenshotData?): Boolean {
        val pkg = (context.foregroundPackage ?: screenshot?.foregroundPackage).orEmpty().lowercase()
        if (pkg.contains("digimon") || pkg.contains("alysion")) {
            return true
        }

        val combined = "${context.screenDetails} ${context.userGoal}".lowercase()
        return MATCH_KEYWORDS.any { keyword -> combined.contains(keyword) }
    }

    override fun buildPrompt(question: String?, screenshot: ScreenshotData?): String {
        return buildAlysionPrompt(
            question = question,
            mode = AlysionMode.COACH,
            detectedGoal = null
        )
    }

    override fun buildPrompt(
        question: String?,
        screenshot: ScreenshotData?,
        context: SkillContext
    ): String {
        return buildAlysionPrompt(
            question = question,
            mode = context.alysionMode,
            detectedGoal = context.userGoal.takeIf { question.isNullOrBlank() && it.isNotBlank() }
        )
    }

    private fun buildAlysionPrompt(
        question: String?,
        mode: AlysionMode,
        detectedGoal: String?
    ): String {
        val trimmedQuestion = question?.trim()?.takeIf { it.isNotEmpty() }
        val isWhyQuestion = trimmedQuestion != null &&
            (trimmedQuestion.lowercase().contains("why") || trimmedQuestion.lowercase().contains("explain"))

        val modeInstructions = when {
            isWhyQuestion -> """
                Mode: Explain Why
                User asked: "$trimmedQuestion"
                - Explain the reasoning specifically using memory gauge math, security count/risk, and DP comparisons.
                - Keep it crisp (one-line headline + at most 3 short steps).
            """.trimIndent()

            mode == AlysionMode.PRACTICE && trimmedQuestion == null -> """
                Mode: Practice (Prompt First)
                - Do NOT reveal the best play yet.
                - Set "headline" to "What would you play?"
                - In "steps", briefly list 1-2 key board facts to consider (current phase, memory gauge, security counts) without spoiling the best line, and invite the user to type their play.
                - Return "highlights": [] while waiting for the user's answer.
            """.trimIndent()

            mode == AlysionMode.PRACTICE && trimmedQuestion != null -> """
                Mode: Practice (Evaluate User's Play)
                User proposed: "$trimmedQuestion"
                - Compare the user's proposed play with the best play on this board.
                - Headline: Verdict + best play (or confirm their play if optimal).
                - Steps: Explain the difference in 2 crisp sentences using memory, security, and DP, plus note where memory ends up and any "Don't play: ..." trap.
                - Include highlights for the card to play and/or Digimon to attack with when confident.
            """.trimIndent()

            else -> """
                Mode: Coach
                ${if (trimmedQuestion != null) "User's question (prioritize this): $trimmedQuestion" else "Recommend the best single play for this phase."}
                - Headline: The best single play this phase.
                - Steps (max 3 short steps in order, e.g. "Hatch egg -> digivolve -> attack"):
                  1. Exact ordered action(s) for this phase and where the memory gauge ends up (e.g. "Memory ends at opponent's 2").
                  2. Always include "Don't play: ..." naming the biggest trap/mistake to avoid.
                  3. Flag any risky play (e.g. attacking into a possible security Digimon) and give the safer alternative if applicable.
                - Return highlights in "highlights" for the card to play and the Digimon to attack with when confident; otherwise leave "highlights": [] and provide a clear "position_hint" (e.g. "2nd card from the left in my hand").
            """.trimIndent()
        }

        val goalNote = detectedGoal?.let { "\nDetected situation: $it." }.orEmpty()

        return """
            |Skill: Digimon Alysion Coach$goalNote
            |
            |DIGIMON ALYSION RULES (follow strictly):
            |- Deck: 50 cards (up to 55), max 4 copies per card, plus up to 5 Digi-Egg cards. Card types: Digimon, Tamer, Option.
            |- Win condition: break all 5 of the opponent's security cards, then land one more direct attack.
            |- Turn order: Unsuspend -> Draw (first player skips first draw) -> Breeding -> Main.
            |- Breeding phase: ONE of: hatch a Digi-Egg, move a Digimon with DP to the battle area, or do nothing.
            |- Main phase (any order): play a Digimon or Tamer, digivolve, use an Option, attack.
            |- Only Level 3+ can be in the battle area. A newly played Digimon CAN attack the same turn.
            |- Digivolve: stack a card on a Digimon you control if color matches and level is exactly one higher; pay the (usually cheaper) digivolution cost; draw a card.
            |- MEMORY: one shared gauge. Playing or digivolving moves it toward the opponent. My turn ends when it crosses to their side, and they start with the overage. Avoid handing the opponent big memory unless the play wins clear value.
            |- Attack: suspend the attacker, target the opponent's SUSPENDED Digimon or the opponent directly. Higher DP wins; equal DP destroys both.
            |- Security check: a revealed security Digimon battles the attacker immediately; other security cards can trigger effects.
            |
            |READING THE SCREEN:
            |- Read my hand, my battle area, breeding area, opponent's board, both security counts, memory gauge position, and current phase.
            |- For each card, read name, level, color, cost, DP, and effect text directly from the screen.
            |- NEVER invent card effects. If card text is too small or blurry to read, explicitly say so and ask the user to open the card detail view, then tap "Refresh screen".
            |
            |$modeInstructions
            |
            |${AnswerStyleRules.FORMAT_INSTRUCTIONS}
        """.trimMargin()
    }

    companion object {
        const val ID = "digimon_alysion"

        private val MATCH_KEYWORDS = listOf(
            "digimon",
            "alysion",
            "memory gauge",
            "security stack",
            "breeding area",
            "digi-egg",
            "digivolve"
        )
    }
}
