package com.sidekick.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiJsonParserTest {

    @Test
    fun parsesValidDetectionJson() {
        val raw = """{"context": "game", "user_goal": "choose best card", "confidence": 0.91}"""
        val parsed = GeminiJsonParser.parseDetection(raw)
        assertEquals("game", parsed.context)
        assertEquals("choose best card", parsed.userGoal)
        assertEquals(0.91, parsed.confidence, 0.001)
    }

    @Test
    fun stripsMarkdownCodeFencesAndClampsConfidence() {
        val raw = """
            ```json
            {"context": "MESSAGING", "user_goal": "reply to friend", "confidence": 1.4}
            ```
        """.trimIndent()
        val parsed = GeminiJsonParser.parseDetection(raw)
        assertEquals("messaging", parsed.context)
        assertEquals("reply to friend", parsed.userGoal)
        assertEquals(1.0, parsed.confidence, 0.001)
    }

    @Test
    fun normalizesUnknownContextAndHandlesMalformedInput() {
        val unknown = GeminiJsonParser.parseDetection("""{"context": "unknown_type", "user_goal": "x", "confidence": 0.8}""")
        assertEquals("other", unknown.context)

        val malformed = GeminiJsonParser.parseDetection("not json at all")
        assertEquals("other", malformed.context)
        assertEquals(0.0, malformed.confidence, 0.001)
    }

    @Test
    fun parsesStructuredAnswerWithHighlightsAndPositionHint() {
        val raw = """
            {
              "headline": "Digivolve Agumon into Greymon and swing at security",
              "steps": ["Hatch egg", "Digivolve into Greymon (memory ends at opp 1)", "Don't play: Tai Tamer", "Extra 4th step ignored"],
              "highlights": [{"step": 1, "label": "Play this", "box_2d": [700, 200, 950, 350]}],
              "position_hint": "2nd card from the left in my hand"
            }
        """.trimIndent()

        val parsed = GeminiJsonParser.parseAnswer(raw)
        assertEquals(true, parsed.isStructured)
        assertEquals("Digivolve Agumon into Greymon and swing at security", parsed.headline)
        assertEquals(3, parsed.steps.size)
        assertEquals(1, parsed.highlights.size)
        assertEquals(listOf(700, 200, 950, 350), parsed.highlights.first().box2d)
        assertEquals("2nd card from the left in my hand", parsed.positionHint)
    }

    @Test
    fun fallsBackToRawTextWhenAnswerJsonIsInvalid() {
        val raw = "Just play the 2nd card from the left."
        val parsed = GeminiJsonParser.parseAnswer(raw)
        assertEquals(false, parsed.isStructured)
        assertEquals(raw, parsed.rawFallbackText)
        assertEquals(raw, parsed.toDisplayText())
        assertEquals(0, parsed.highlights.size)
    }
}
