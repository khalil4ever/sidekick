package com.sidekick.app.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DetectionResponse(
    val context: String = "other",
    @SerialName("user_goal")
    val userGoal: String = "",
    val confidence: Double = 0.0,
    @SerialName("screen_details")
    val screenDetails: String = ""
)

@Serializable
data class GeminiRequest(
    @SerialName("system_instruction")
    val systemInstruction: GeminiContent? = null,
    val contents: List<GeminiContent>,
    @SerialName("generationConfig")
    val generationConfig: GeminiGenerationConfig? = null
)

@Serializable
data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart>
)

@Serializable
data class GeminiPart(
    val text: String? = null,
    @SerialName("inline_data")
    val inlineData: GeminiInlineData? = null,
    val thought: Boolean? = null
)

@Serializable
data class GeminiInlineData(
    @SerialName("mime_type")
    val mimeType: String,
    val data: String
)

@Serializable
data class GeminiThinkingConfig(
    @SerialName("thinkingLevel")
    val thinkingLevel: String
)

@Serializable
data class GeminiGenerationConfig(
    val temperature: Double? = null,
    @SerialName("maxOutputTokens")
    val maxOutputTokens: Int? = null,
    @SerialName("responseMimeType")
    val responseMimeType: String? = null,
    @SerialName("thinkingConfig")
    val thinkingConfig: GeminiThinkingConfig? = null
)

@Serializable
data class GeminiResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val error: GeminiApiErrorBody? = null
)

@Serializable
data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null
)

@Serializable
data class GeminiApiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null
)

@Serializable
data class HighlightBox(
    val step: Int = 1,
    val label: String = "",
    @SerialName("box_2d")
    val box2d: List<Int> = emptyList()
)

@Serializable
data class StructuredAnswer(
    val headline: String = "",
    val steps: List<String> = emptyList(),
    val highlights: List<HighlightBox> = emptyList(),
    @SerialName("position_hint")
    val positionHint: String = ""
)

/**
 * Safely parsed Gemini answer. If Gemini returned invalid JSON, [isStructured] is false
 * and [rawFallbackText] contains the original text to display directly.
 */
data class ParsedAnswer(
    val headline: String,
    val steps: List<String>,
    val highlights: List<HighlightBox>,
    val positionHint: String,
    val isStructured: Boolean,
    val rawFallbackText: String
) {
    /** Plain-text representation for conversation memory & clipboard copy. */
    fun toDisplayText(): String {
        if (!isStructured) return rawFallbackText
        return buildString {
            append(headline)
            steps.forEachIndexed { index, step ->
                append("\n")
                append("${index + 1}. $step")
            }
        }.trim()
    }
}

/**
 * Parses JSON outputs from Gemini safely, handling occasional markdown fences
 * and falling back gracefully on invalid JSON.
 */
object GeminiJsonParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val allowedContexts = setOf(
        "game", "messaging", "form", "document", "shopping", "code", "settings", "other"
    )

    fun parseDetection(rawText: String): DetectionResponse {
        val cleaned = stripMarkdownFences(rawText)
        val jsonObjectSlice = extractFirstJsonObject(cleaned) ?: return DetectionResponse()

        return try {
            val parsed = json.decodeFromString<DetectionResponse>(jsonObjectSlice)
            val normalizedContext = parsed.context.trim().lowercase().let {
                if (it in allowedContexts) it else "other"
            }
            DetectionResponse(
                context = normalizedContext,
                userGoal = parsed.userGoal.trim(),
                confidence = parsed.confidence.coerceIn(0.0, 1.0),
                screenDetails = parsed.screenDetails.trim()
            )
        } catch (_: Exception) {
            DetectionResponse()
        }
    }

    fun parseAnswer(rawText: String): ParsedAnswer {
        val trimmedRaw = rawText.trim()
        val cleaned = stripMarkdownFences(trimmedRaw)
        val jsonObjectSlice = extractFirstJsonObject(cleaned)
            ?: return fallbackAnswer(trimmedRaw)

        return try {
            val parsed = json.decodeFromString<StructuredAnswer>(jsonObjectSlice)
            val headline = parsed.headline.trim()
            val steps = parsed.steps
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(3)
            val positionHint = parsed.positionHint.trim()

            if (headline.isEmpty() && steps.isEmpty()) {
                return fallbackAnswer(trimmedRaw)
            }

            val cleanHighlights = parsed.highlights.mapNotNull { h ->
                if (h.box2d.size == 4) {
                    HighlightBox(
                        step = h.step.coerceAtLeast(1),
                        label = h.label.trim().take(40),
                        box2d = h.box2d
                    )
                } else {
                    null
                }
            }

            ParsedAnswer(
                headline = headline.ifEmpty { steps.first() },
                steps = if (headline.isEmpty()) steps.drop(1) else steps,
                highlights = cleanHighlights,
                positionHint = positionHint,
                isStructured = true,
                rawFallbackText = trimmedRaw
            )
        } catch (_: Exception) {
            fallbackAnswer(trimmedRaw)
        }
    }

    private fun fallbackAnswer(rawText: String): ParsedAnswer = ParsedAnswer(
        headline = "",
        steps = emptyList(),
        highlights = emptyList(),
        positionHint = "",
        isStructured = false,
        rawFallbackText = rawText
    )

    private fun stripMarkdownFences(rawText: String): String = rawText
        .trim()
        .removePrefix("```json")
        .removePrefix("```")
        .removeSuffix("```")
        .trim()

    private fun extractFirstJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }
}
