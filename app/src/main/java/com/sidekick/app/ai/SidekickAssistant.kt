package com.sidekick.app.ai

import com.sidekick.app.awareness.AppContextHints
import com.sidekick.app.capture.ScreenshotData
import com.sidekick.app.data.ConversationMemory
import com.sidekick.app.data.ConversationTurn
import com.sidekick.app.skills.SkillContext
import com.sidekick.app.skills.SkillRegistry

sealed class AssistantResult {
    data class Success(
        val answer: ParsedAnswer,
        val detectedContext: String,
        val detectedGoal: String,
        val confidence: Double,
        val skillId: String,
        val skillName: String,
        val usedModel: String,
        val isBackupModel: Boolean = false,
        val isFollowUp: Boolean = false
    ) : AssistantResult()

    data object MissingApiKey : AssistantResult()
    data object NoInternet : AssistantResult()
    data class InvalidApiKey(val details: String) : AssistantResult()
    data object ModelUnavailable : AssistantResult()
    data object Overloaded : AssistantResult()
    data object QuotaExceeded : AssistantResult()
    data class Error(val message: String) : AssistantResult()
}

/**
 * Orchestrates Sidekick's two-step adaptive flow:
 * 1. DETECT: classify the screenshot into JSON {context, user_goal, confidence, screen_details}.
 * 2. HELP: select the most specific matching [com.sidekick.app.skills.Skill] from [SkillRegistry]
 *    (falling back to General if confidence < 0.6) and parse the structured JSON answer
 *    (headline, steps, highlights, position_hint) with safe raw-text fallback.
 *
 * Uses retry + backup model fallback capped at 60s overall so the spinner never hangs.
 */
class SidekickAssistant(
    private val apiClient: GeminiApiClient,
    private val skillRegistry: SkillRegistry,
    private val conversationMemory: ConversationMemory
) {
    private var lastContext: SkillContext? = null
    private var lastSkillId: String = "general"
    private var lastSkillName: String = "General"

    suspend fun analyzeScreen(
        apiKey: String,
        orderedModels: List<String>,
        primaryConfiguredModel: String,
        screenshot: ScreenshotData,
        userQuestion: String?,
        userTone: String,
        alysionMode: com.sidekick.app.skills.AlysionMode = com.sidekick.app.skills.AlysionMode.COACH,
        onStatusUpdate: (String) -> Unit = {},
        onModelSucceeded: (String) -> Unit = {}
    ): AssistantResult {
        if (apiKey.isBlank()) return AssistantResult.MissingApiKey

        val deadlineMs = System.currentTimeMillis() + GeminiApiClient.OVERALL_TIMEOUT_MS
        val imageBase64 = screenshot.toBase64()
        val trimmedQuestion = userQuestion?.trim()?.takeIf { it.isNotEmpty() }

        // Fast-path: if we already know the context from ForegroundAppDetector or Digimon cues,
        // skip the extra DETECT API call so we only make ONE Gemini call instead of two!
        val fastLocalDetection = inferLocalDetection(screenshot.foregroundPackage, trimmedQuestion)

        val (detection, detectModel) = if (fastLocalDetection != null) {
            fastLocalDetection to null
        } else {
            val appHintLine = AppContextHints.formatForDetectPrompt(screenshot.foregroundPackage)
            val detectPrompt = buildString {
                append(
                    """
                    Look at this Android screenshot and return ONLY valid JSON matching this exact schema:
                    {"context": "game|messaging|form|document|shopping|code|settings|other", "user_goal": "short phrase of what the user is likely trying to do", "confidence": 0.0, "screen_details": "brief visual cues: game/app name and key UI elements (e.g. Digimon Alysion memory gauge, security stack, breeding area)"}
                    Rules:
                    - context MUST be one of: game, messaging, form, document, shopping, code, settings, other.
                    - confidence MUST be a number between 0.0 and 1.0.
                    - If you see a Digimon card battle (memory gauge, security stack, breeding area, Digimon cards), mention "Digimon Alysion" and those elements in screen_details.
                    - Output JSON only, with no markdown or extra text.
                    """.trimIndent()
                )
                if (appHintLine != null) {
                    append("\n")
                    append(appHintLine)
                }
                if (trimmedQuestion != null) {
                    append("\nUser also typed: \"$trimmedQuestion\"")
                }
            }

            val detectRequest = GeminiRequest(
                contents = listOf(
                    GeminiContent(
                        role = "user",
                        parts = listOf(
                            GeminiPart(text = detectPrompt),
                            GeminiPart(
                                inlineData = GeminiInlineData(
                                    mimeType = screenshot.mimeType,
                                    data = imageBase64
                                )
                            )
                        )
                    )
                ),
                generationConfig = GeminiGenerationConfig(
                    temperature = 0.1,
                    maxOutputTokens = 240,
                    responseMimeType = "application/json"
                )
            )

            val detectBudget = minOf(25_000L, (deadlineMs - System.currentTimeMillis()).coerceAtLeast(5_000L))
            val detectOutcome = apiClient.generateContentWithFallback(
                apiKey = apiKey,
                orderedModels = orderedModels,
                requestPayload = detectRequest,
                overallTimeoutMs = detectBudget,
                onStatusUpdate = onStatusUpdate
            )

            when (detectOutcome) {
                is GeminiCallResult.Success -> {
                    onModelSucceeded(detectOutcome.usedModel)
                    GeminiJsonParser.parseDetection(detectOutcome.text) to detectOutcome.usedModel
                }
                is GeminiCallResult.NoInternet -> return AssistantResult.NoInternet
                is GeminiCallResult.InvalidApiKey -> return AssistantResult.InvalidApiKey(detectOutcome.details)
                is GeminiCallResult.ModelUnavailable -> return AssistantResult.ModelUnavailable
                is GeminiCallResult.QuotaExceeded -> return AssistantResult.QuotaExceeded
                is GeminiCallResult.Overloaded, is GeminiCallResult.RetryableError -> return AssistantResult.Overloaded
                is GeminiCallResult.BadRequest -> return AssistantResult.Error(detectOutcome.message)
                is GeminiCallResult.Failure -> return AssistantResult.Error(detectOutcome.message)
            }
        }

        // Step 2: HELP (select most specific matching skill & build prompt)
        val skillContext = SkillContext(
            context = detection.context,
            userGoal = detection.userGoal,
            confidence = detection.confidence,
            foregroundPackage = screenshot.foregroundPackage,
            userTone = userTone,
            screenDetails = detection.screenDetails,
            alysionMode = alysionMode
        )
        val selectedSkill = skillRegistry.selectSkill(skillContext, screenshot)
        val helpPrompt = selectedSkill.buildPrompt(
            question = trimmedQuestion,
            screenshot = screenshot,
            context = skillContext
        )

        val contents = buildList {
            conversationMemory.getTurns().forEach { turn ->
                add(GeminiContent(role = "user", parts = listOf(GeminiPart(text = turn.userMessage))))
                add(GeminiContent(role = "model", parts = listOf(GeminiPart(text = turn.assistantReply))))
            }
            add(
                GeminiContent(
                    role = "user",
                    parts = listOf(
                        GeminiPart(text = helpPrompt),
                        GeminiPart(
                            inlineData = GeminiInlineData(
                                mimeType = screenshot.mimeType,
                                data = imageBase64
                            )
                        )
                    )
                )
            )
        }

        val helpRequest = GeminiRequest(
            systemInstruction = GeminiContent(
                parts = listOf(GeminiPart(text = MASTER_SYSTEM_PROMPT))
            ),
            contents = contents,
            generationConfig = GeminiGenerationConfig(
                temperature = 0.35,
                maxOutputTokens = 800,
                responseMimeType = "application/json"
            )
        )

        val remainingForHelp = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(15_000L)
        val helpModels = if (!detectModel.isNullOrBlank()) {
            listOf(detectModel) + orderedModels.filterNot { it == detectModel }
        } else {
            orderedModels
        }

        return when (
            val helpResult = apiClient.generateContentWithFallback(
                apiKey = apiKey,
                orderedModels = helpModels,
                requestPayload = helpRequest,
                overallTimeoutMs = remainingForHelp,
                onStatusUpdate = onStatusUpdate
            )
        ) {
            is GeminiCallResult.Success -> {
                onModelSucceeded(helpResult.usedModel)
                val parsedAnswer = GeminiJsonParser.parseAnswer(helpResult.text)
                val isBackup = helpResult.usedModel.isNotBlank() &&
                    helpResult.usedModel != primaryConfiguredModel
                lastContext = skillContext
                lastSkillId = selectedSkill.id
                lastSkillName = selectedSkill.displayName

                val recordedUserMessage = trimmedQuestion
                    ?: "Help with screen (${detection.context}: ${detection.userGoal.ifBlank { "auto-detected" }})"
                conversationMemory.addTurn(
                    ConversationTurn(
                        userMessage = recordedUserMessage,
                        assistantReply = parsedAnswer.toDisplayText(),
                        headline = parsedAnswer.headline.takeIf { parsedAnswer.isStructured },
                        steps = if (parsedAnswer.isStructured) parsedAnswer.steps else emptyList(),
                        positionHint = parsedAnswer.positionHint.takeIf { it.isNotBlank() },
                        answeredByBackupModel = helpResult.usedModel.takeIf { isBackup },
                        contextLabel = detection.context,
                        skillId = selectedSkill.id
                    )
                )

                AssistantResult.Success(
                    answer = parsedAnswer,
                    detectedContext = detection.context,
                    detectedGoal = detection.userGoal,
                    confidence = detection.confidence,
                    skillId = selectedSkill.id,
                    skillName = selectedSkill.displayName,
                    usedModel = helpResult.usedModel,
                    isBackupModel = isBackup,
                    isFollowUp = false
                )
            }
            is GeminiCallResult.NoInternet -> AssistantResult.NoInternet
            is GeminiCallResult.InvalidApiKey -> AssistantResult.InvalidApiKey(helpResult.details)
            is GeminiCallResult.ModelUnavailable -> AssistantResult.ModelUnavailable
            is GeminiCallResult.QuotaExceeded -> AssistantResult.QuotaExceeded
            is GeminiCallResult.Overloaded, is GeminiCallResult.RetryableError -> AssistantResult.Overloaded
            is GeminiCallResult.BadRequest -> AssistantResult.Error(helpResult.message)
            is GeminiCallResult.Failure -> AssistantResult.Error(helpResult.message)
        }
    }

    /**
     * Answers a follow-up question (like "why?", "what next?", or a Practice mode answer)
     * using the last 5 turns and the cached screenshot without taking a new screenshot
     * or redrawing stale highlights.
     */
    suspend fun askFollowUp(
        apiKey: String,
        orderedModels: List<String>,
        primaryConfiguredModel: String,
        question: String,
        cachedScreenshot: ScreenshotData?,
        alysionMode: com.sidekick.app.skills.AlysionMode = com.sidekick.app.skills.AlysionMode.COACH,
        onStatusUpdate: (String) -> Unit = {},
        onModelSucceeded: (String) -> Unit = {}
    ): AssistantResult {
        if (apiKey.isBlank()) return AssistantResult.MissingApiKey
        val trimmed = question.trim()
        if (trimmed.isEmpty()) {
            return AssistantResult.Error("Type a question or tap Refresh screen.")
        }

        val isAlysion = lastSkillId == com.sidekick.app.skills.DigimonAlysionSkill.ID
        val isWhy = trimmed.lowercase().contains("why") || trimmed.lowercase().contains("explain")

        val extraGuidance = when {
            isAlysion && isWhy ->
                "Explain your reasoning using Digimon Alysion memory gauge math, security count/risk, and DP comparisons."
            isAlysion && alysionMode == com.sidekick.app.skills.AlysionMode.PRACTICE ->
                "The user is answering your Practice prompt. Compare their proposed play with the best play and explain the difference in 2 concise sentences (using memory, security, and DP)."
            else ->
                "Answer concisely using plain, friendly language."
        }

        val contents = buildList {
            conversationMemory.getTurns().forEach { turn ->
                add(GeminiContent(role = "user", parts = listOf(GeminiPart(text = turn.userMessage))))
                add(GeminiContent(role = "model", parts = listOf(GeminiPart(text = turn.assistantReply))))
            }
            val parts = buildList {
                add(
                    GeminiPart(
                        text = """
                            Follow-up from user: $trimmed
                            $extraGuidance
                            Return ONLY valid JSON:
                            {"headline": "one line", "steps": ["max 3 short steps"], "highlights": [], "position_hint": ""}
                            Leave "highlights" as an empty array [] on follow-up questions.
                        """.trimIndent()
                    )
                )
                if (cachedScreenshot != null) {
                    add(
                        GeminiPart(
                            inlineData = GeminiInlineData(
                                mimeType = cachedScreenshot.mimeType,
                                data = cachedScreenshot.toBase64()
                            )
                        )
                    )
                }
            }
            add(GeminiContent(role = "user", parts = parts))
        }

        val request = GeminiRequest(
            systemInstruction = GeminiContent(
                parts = listOf(GeminiPart(text = MASTER_SYSTEM_PROMPT))
            ),
            contents = contents,
            generationConfig = GeminiGenerationConfig(
                temperature = 0.35,
                maxOutputTokens = 800,
                responseMimeType = "application/json"
            )
        )

        return when (
            val result = apiClient.generateContentWithFallback(
                apiKey = apiKey,
                orderedModels = orderedModels,
                requestPayload = request,
                overallTimeoutMs = GeminiApiClient.OVERALL_TIMEOUT_MS,
                onStatusUpdate = onStatusUpdate
            )
        ) {
            is GeminiCallResult.Success -> {
                onModelSucceeded(result.usedModel)
                val parsed = GeminiJsonParser.parseAnswer(result.text).copy(highlights = emptyList())
                val isBackup = result.usedModel.isNotBlank() &&
                    result.usedModel != primaryConfiguredModel
                conversationMemory.addTurn(
                    ConversationTurn(
                        userMessage = trimmed,
                        assistantReply = parsed.toDisplayText(),
                        headline = parsed.headline.takeIf { parsed.isStructured },
                        steps = if (parsed.isStructured) parsed.steps else emptyList(),
                        positionHint = parsed.positionHint.takeIf { it.isNotBlank() },
                        answeredByBackupModel = result.usedModel.takeIf { isBackup },
                        contextLabel = lastContext?.context,
                        skillId = lastSkillId
                    )
                )
                AssistantResult.Success(
                    answer = parsed,
                    detectedContext = lastContext?.context ?: "other",
                    detectedGoal = lastContext?.userGoal ?: "",
                    confidence = lastContext?.confidence ?: 0.0,
                    skillId = lastSkillId,
                    skillName = lastSkillName,
                    usedModel = result.usedModel,
                    isBackupModel = isBackup,
                    isFollowUp = true
                )
            }
            is GeminiCallResult.NoInternet -> AssistantResult.NoInternet
            is GeminiCallResult.InvalidApiKey -> AssistantResult.InvalidApiKey(result.details)
            is GeminiCallResult.ModelUnavailable -> AssistantResult.ModelUnavailable
            is GeminiCallResult.QuotaExceeded -> AssistantResult.QuotaExceeded
            is GeminiCallResult.Overloaded, is GeminiCallResult.RetryableError -> AssistantResult.Overloaded
            is GeminiCallResult.BadRequest -> AssistantResult.Error(result.message)
            is GeminiCallResult.Failure -> AssistantResult.Error(result.message)
        }
    }

    /**
     * When Usage Access tells us the foreground app (or the user explicitly typed a question),
     * we can skip the extra DETECT round-trip and go straight to HELP in a single API call,
     * cutting latency and rate-limit usage in half.
     */
    private fun inferLocalDetection(
        foregroundPackage: String?,
        typedQuestion: String?
    ): DetectionResponse? {
        val pkg = foregroundPackage.orEmpty().lowercase()
        if (pkg.contains("digimon") || pkg.contains("alysion")) {
            return DetectionResponse(
                context = "game",
                userGoal = typedQuestion ?: "find the best Digimon Alysion play",
                confidence = 0.95,
                screenDetails = "Digimon Alysion"
            )
        }

        val hint = AppContextHints.hintFor(foregroundPackage)
        if (hint?.suggestedContext != null) {
            return DetectionResponse(
                context = hint.suggestedContext,
                userGoal = typedQuestion ?: hint.hintText,
                confidence = 0.90,
                screenDetails = hint.appLabel
            )
        }

        if (!typedQuestion.isNullOrBlank()) {
            val qLower = typedQuestion.lowercase()
            if (qLower.contains("digimon") || qLower.contains("digivolve") || qLower.contains("memory gauge")) {
                return DetectionResponse(
                    context = "game",
                    userGoal = typedQuestion,
                    confidence = 0.95,
                    screenDetails = "Digimon Alysion"
                )
            }
        }
        return null
    }

    fun clearConversation() {
        conversationMemory.clear()
        lastContext = null
        lastSkillId = "general"
        lastSkillName = "General"
    }

    companion object {
        const val MASTER_SYSTEM_PROMPT =
            "You are Sidekick, a screen-aware assistant. Look at the screenshot, identify the context, work out what the user is trying to do, and give short, specific, actionable advice. For games, recommend one concrete next move and explain why in one sentence. If unsure, say so and ask one question."
    }
}
