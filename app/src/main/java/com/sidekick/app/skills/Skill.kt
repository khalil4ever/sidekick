package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData

enum class AlysionMode {
    COACH,
    PRACTICE
}

/**
 * Structured context produced by the DETECT step (plus optional app/screenshot/user metadata).
 */
data class SkillContext(
    val context: String,
    val userGoal: String,
    val confidence: Double,
    val foregroundPackage: String? = null,
    val userTone: String = "warm, natural, concise",
    val screenDetails: String = "",
    val alysionMode: AlysionMode = AlysionMode.COACH
) {
    val normalizedContext: String get() = context.trim().lowercase()
}

/**
 * Plug-in interface for Sidekick skills.
 *
 * To add a new skill:
 * 1. Implement [Skill] with a public no-arg constructor.
 * 2. Set [priority] (lower value = more specific skill checked earlier;
 *    game-specific skills use 1..9, Games uses 10, General uses [Int.MAX_VALUE]).
 * 3. Register the fully-qualified class name in
 *    `app/src/main/resources/META-INF/services/com.sidekick.app.skills.Skill`.
 * [SkillRegistry] will automatically discover and load it at runtime.
 */
interface Skill {
    val id: String
    val displayName: String

    /** Lower values are more specific and win over higher values (Games = 10, General = Int.MAX_VALUE). */
    val priority: Int get() = 100

    fun matches(context: SkillContext): Boolean

    /**
     * Screenshot-aware matching overload. Specific skills can inspect both the
     * [SkillContext] (including detected visual cues) and [ScreenshotData] metadata.
     */
    fun matches(context: SkillContext, screenshot: ScreenshotData?): Boolean = matches(context)

    fun buildPrompt(question: String?, screenshot: ScreenshotData?): String

    /**
     * Context-aware overload. Skills may override this to incorporate the detected
     * user goal, foreground package, mode, or user tone; defaults to [buildPrompt].
     */
    fun buildPrompt(
        question: String?,
        screenshot: ScreenshotData?,
        context: SkillContext
    ): String = buildPrompt(question, screenshot)
}

internal object AnswerStyleRules {
    const val FORMAT_INSTRUCTIONS = """
Return ONLY valid JSON (no markdown, no extra text) matching this exact schema:
{
  "headline": "one-line answer",
  "steps": ["max 3 short, concrete steps"],
  "highlights": [{"step": 1, "label": "Play this", "box_2d": [ymin, xmin, ymax, xmax]}],
  "position_hint": "plain-language location hint, e.g. 2nd card from the left in my hand"
}
Rules:
- headline: one short, friendly, actionable line.
- steps: at most 3 short steps. No long essays.
- box_2d: [ymin, xmin, ymax, xmax] normalized 0-1000 relative to the screenshot.
- Only include a highlight in "highlights" when you are confident about the exact element location; otherwise return "highlights": [] and rely on "position_hint".
"""
}
