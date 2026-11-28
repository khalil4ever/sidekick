package com.sidekick.app.skills

import java.util.ServiceLoader

/**
 * Auto-loads all [Skill] implementations via [ServiceLoader] (META-INF/services)
 * with a built-in fallback list so skills always load reliably.
 *
 * Selection rule:
 * - If [SkillContext.confidence] < [MIN_CONFIDENCE_THRESHOLD] (0.6), always pick [GeneralSkill].
 * - Otherwise pick the highest-priority (lowest [Skill.priority]) non-general skill where
 *   [Skill.matches] returns true, falling back to [GeneralSkill].
 */
class SkillRegistry(
    loadedSkills: List<Skill>? = null
) {
    private val skills: List<Skill> = (loadedSkills ?: discoverSkills())
        .distinctBy { it.id }
        .sortedBy { it.priority }

    private val generalSkill: Skill =
        skills.firstOrNull { it.id == GeneralSkill.ID } ?: GeneralSkill()

    fun allSkills(): List<Skill> = skills

    fun selectSkill(
        context: SkillContext,
        screenshot: com.sidekick.app.capture.ScreenshotData? = null
    ): Skill {
        if (context.confidence < MIN_CONFIDENCE_THRESHOLD) {
            return generalSkill
        }
        return skills
            .filter { it.id != GeneralSkill.ID }
            .firstOrNull { it.matches(context, screenshot) }
            ?: generalSkill
    }

    fun getById(id: String): Skill? = skills.firstOrNull { it.id == id }

    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.6

        fun discoverSkills(): List<Skill> {
            val discovered = mutableListOf<Skill>()
            try {
                ServiceLoader.load(Skill::class.java, Skill::class.java.classLoader)
                    .forEach { discovered.add(it) }
            } catch (_: Throwable) {
                // Fall back to default built-in skills below.
            }
            if (discovered.isEmpty()) {
                discovered.addAll(defaultSkills())
            }
            if (discovered.none { it.id == GeneralSkill.ID }) {
                discovered.add(GeneralSkill())
            }
            return discovered
        }

        fun defaultSkills(): List<Skill> = listOf(
            DigimonAlysionSkill(),
            GamesSkill(),
            MessagingSkill(),
            FormsSkill(),
            SettingsHelpSkill(),
            GeneralSkill()
        )
    }
}
