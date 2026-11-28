package com.sidekick.app.skills

import com.sidekick.app.capture.ScreenshotData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillRegistryTest {

    @Test
    fun autoDiscoversAllSixBuiltInSkills() {
        val registry = SkillRegistry()
        val ids = registry.allSkills().map { it.id }.toSet()
        assertTrue(
            ids.containsAll(
                setOf("digimon_alysion", "games", "messaging", "forms", "settings_help", "general")
            )
        )
        assertEquals(6, ids.size)
    }

    @Test
    fun digimonAlysionWinsOverGamesSkillByPriority() {
        val registry = SkillRegistry()
        val alysionContext = SkillContext(
            context = "game",
            userGoal = "decide best digivolve and attack",
            confidence = 0.92,
            screenDetails = "Digimon Alysion battle with memory gauge, security stack, and breeding area"
        )
        val selected = registry.selectSkill(alysionContext)
        assertEquals(DigimonAlysionSkill.ID, selected.id)
    }

    @Test
    fun digimonAlysionMatchesFromScreenshotPackage() {
        val registry = SkillRegistry()
        val screenshot = ScreenshotData(
            jpegBytes = ByteArray(1),
            width = 720,
            height = 1280,
            foregroundPackage = "com.bandainamcoent.digimon_alysion"
        )
        val context = SkillContext(
            context = "game",
            userGoal = "play card",
            confidence = 0.85
        )
        assertEquals(DigimonAlysionSkill.ID, registry.selectSkill(context, screenshot).id)
    }

    @Test
    fun selectsMatchingSkillWhenConfidenceMeetsThreshold() {
        val registry = SkillRegistry()

        assertEquals(
            "games",
            registry.selectSkill(SkillContext("game", "pick next card", 0.85)).id
        )
        assertEquals(
            "messaging",
            registry.selectSkill(SkillContext("messaging", "reply to mom", 0.6)).id
        )
        assertEquals(
            "forms",
            registry.selectSkill(SkillContext("form", "fill shipping info", 0.92)).id
        )
        assertEquals(
            "settings_help",
            registry.selectSkill(SkillContext("settings", "turn off notifications", 0.78)).id
        )
    }

    @Test
    fun fallsBackToGeneralWhenConfidenceBelowThreshold() {
        val registry = SkillRegistry()
        val lowConfidenceGame = SkillContext("game", "maybe a game", 0.59)
        assertEquals(GeneralSkill.ID, registry.selectSkill(lowConfidenceGame).id)
    }

    @Test
    fun fallsBackToGeneralWhenNoSpecializedSkillMatches() {
        val registry = SkillRegistry()
        assertEquals(
            GeneralSkill.ID,
            registry.selectSkill(SkillContext("shopping", "compare headphones", 0.95)).id
        )
        assertEquals(
            GeneralSkill.ID,
            registry.selectSkill(SkillContext("document", "summarize PDF", 0.9)).id
        )
    }

    @Test
    fun customSkillPluginIsSelectedBeforeFallback() {
        val customSkill = object : Skill {
            override val id = "shopping_compare"
            override val displayName = "Shopping"
            override val priority = 15
            override fun matches(context: SkillContext) = context.normalizedContext == "shopping"
            override fun buildPrompt(question: String?, screenshot: ScreenshotData?) = "Compare products"
        }

        val registry = SkillRegistry(SkillRegistry.defaultSkills() + customSkill)
        val selected = registry.selectSkill(SkillContext("shopping", "compare prices", 0.9))
        assertEquals("shopping_compare", selected.id)
    }
}
