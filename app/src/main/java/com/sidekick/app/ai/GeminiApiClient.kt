package com.sidekick.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

sealed class GeminiCallResult {
    data class Success(val text: String, val usedModel: String = "") : GeminiCallResult()
    data object NoInternet : GeminiCallResult()
    data class InvalidApiKey(val details: String) : GeminiCallResult()
    data class ModelUnavailable(val details: String) : GeminiCallResult()
    data class RetryableError(val httpCode: Int?, val details: String) : GeminiCallResult()
    data class BadRequest(val message: String) : GeminiCallResult()
    data object Overloaded : GeminiCallResult()
    data object QuotaExceeded : GeminiCallResult()
    data class Failure(val message: String) : GeminiCallResult()
}

data class ModelTestResult(
    val model: String,
    val isOk: Boolean,
    val httpCode: Int?,
    val summary: String
)

/**
 * Lightweight OkHttp + Kotlinx Serialization client for the Gemini Generative Language REST API.
 *
 * - Connect timeout 10s, total call timeout 20s per attempt so all backup models fit comfortably inside 60s.
 * - Retries 503/429/500/504/timeout once after ~2s jitter, then falls back through independent backup models.
 * - Caps overall retry/fallback budget at ~60s so the spinner never hangs.
 * - Sends thinkingLevel "low" only to gemini-3.8-flash (never "minimal", none to other models).
 */
class GeminiApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val retryDelayProvider: () -> Long = { RETRY_BASE_DELAY_MS + Random.nextLong(-250L, 350L) }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    /**
     * Executes a single attempt against [model].
     */
    suspend fun generateContent(
        apiKey: String,
        model: String,
        requestPayload: GeminiRequest
    ): GeminiCallResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiCallResult.InvalidApiKey("Check your Gemini API key in Settings")
        }

        val cleanModel = model.trim().removePrefix("models/").ifEmpty {
            com.sidekick.app.data.SidekickPreferences.DEFAULT_MODEL
        }
        val adjustedPayload = applyThinkingConfigForModel(cleanModel, requestPayload)
        val url = "$BASE_URL/models/$cleanModel:generateContent"
        val bodyString = json.encodeToString(adjustedPayload)
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey.trim())
            .post(bodyString.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    return@withContext mapHttpError(response.code, responseBody)
                }

                val parsed = try {
                    json.decodeFromString<GeminiResponse>(responseBody)
                } catch (_: Exception) {
                    return@withContext GeminiCallResult.Failure(
                        "Received an unexpected response from Gemini."
                    )
                }

                val parts = parsed.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    .orEmpty()

                val text = parts
                    .filter { it.thought != true }
                    .mapNotNull { it.text }
                    .joinToString("\n")
                    .trim()
                    .ifEmpty {
                        parts.mapNotNull { it.text }.joinToString("\n").trim()
                    }

                if (text.isBlank()) {
                    GeminiCallResult.Failure("Gemini returned an empty answer. Try again.")
                } else {
                    GeminiCallResult.Success(text = text, usedModel = cleanModel)
                }
            }
        } catch (_: UnknownHostException) {
            GeminiCallResult.NoInternet
        } catch (_: ConnectException) {
            GeminiCallResult.NoInternet
        } catch (_: SocketTimeoutException) {
            GeminiCallResult.RetryableError(null, "Request timed out")
        } catch (_: InterruptedIOException) {
            GeminiCallResult.RetryableError(null, "Request timed out")
        } catch (e: IOException) {
            val msg = e.message.orEmpty().lowercase()
            if (msg.contains("timeout") || msg.contains("canceled")) {
                GeminiCallResult.RetryableError(null, "Request timed out")
            } else {
                GeminiCallResult.Failure("Network error while contacting Gemini.")
            }
        } catch (_: Exception) {
            GeminiCallResult.Failure("Unexpected error while contacting Gemini.")
        }
    }

    /**
     * Tries each model in [orderedModels] within [overallTimeoutMs] (~60s max):
     * - On 503/429/500/504/timeout: retries the same model once after ~2s jitter, then moves to next backup.
     * - On 401/403: stops immediately with InvalidApiKey.
     * - On 404/unavailable: skips immediately to next model.
     * - On 400: stops immediately with a short error (no retry).
     */
    suspend fun generateContentWithFallback(
        apiKey: String,
        orderedModels: List<String>,
        requestPayload: GeminiRequest,
        overallTimeoutMs: Long = OVERALL_TIMEOUT_MS,
        onStatusUpdate: (String) -> Unit = {}
    ): GeminiCallResult {
        if (apiKey.isBlank()) {
            return GeminiCallResult.InvalidApiKey("Check your Gemini API key in Settings")
        }
        val models = orderedModels
            .map { it.trim().removePrefix("models/") }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { com.sidekick.app.data.SidekickPreferences.DEFAULT_MODELS }

        val result = withTimeoutOrNull(overallTimeoutMs) {
            executeFallbackLoop(
                models = models,
                onStatusUpdate = onStatusUpdate,
                callModel = { m -> generateContent(apiKey, m, requestPayload) }
            )
        }
        return result ?: GeminiCallResult.Overloaded
    }

    /**
     * Pure testable retry & fallback state machine.
     */
    internal suspend fun executeFallbackLoop(
        models: List<String>,
        onStatusUpdate: (String) -> Unit = {},
        callModel: suspend (String) -> GeminiCallResult
    ): GeminiCallResult {
        var sawRetryable = false
        var sawQuota429 = true
        var retryableCount = 0
        var sawUnavailable = false
        var gemini38Failed = false
        var lastFailure: GeminiCallResult? = null

        for ((index, model) in models.withIndex()) {
            // Google automatically routes gemini-3.7-flash to gemini-3.8-flash;
            // if gemini-3.8-flash already failed in this pass, skip redundant alias attempts
            // unless gemini-3.7-flash is the only remaining model in a custom 2-item list without others.
            if (model == "gemini-3.7-flash" && gemini38Failed && models.size > 2) {
                continue
            }

            if (index > 0) {
                onStatusUpdate("Gemini is busy, trying a backup model ($model)...")
            }

            var attempt = 0
            while (attempt < 2) {
                when (val outcome = callModel(model)) {
                    is GeminiCallResult.Success -> {
                        return outcome.copy(usedModel = outcome.usedModel.ifBlank { model })
                    }

                    is GeminiCallResult.InvalidApiKey -> return outcome
                    is GeminiCallResult.NoInternet -> return outcome
                    is GeminiCallResult.BadRequest -> return outcome

                    is GeminiCallResult.ModelUnavailable -> {
                        sawUnavailable = true
                        if (model == "gemini-3.8-flash") gemini38Failed = true
                        break // Skip this model immediately, try next
                    }

                    is GeminiCallResult.RetryableError -> {
                        sawRetryable = true
                        retryableCount++
                        if (outcome.httpCode != 429) {
                            sawQuota429 = false
                        }
                        if (model == "gemini-3.8-flash") gemini38Failed = true
                        if (attempt == 0) {
                            onStatusUpdate("Gemini is busy, trying a backup model...")
                            delay(retryDelayProvider().coerceAtLeast(0L))
                            attempt++
                        } else {
                            break // Already retried once; move to next backup model
                        }
                    }

                    is GeminiCallResult.Overloaded -> {
                        sawRetryable = true
                        sawQuota429 = false
                        break
                    }

                    is GeminiCallResult.QuotaExceeded -> {
                        sawRetryable = true
                        retryableCount++
                        break
                    }

                    is GeminiCallResult.Failure -> {
                        lastFailure = outcome
                        break
                    }
                }
            }
        }

        return when {
            sawRetryable && retryableCount > 0 && sawQuota429 -> GeminiCallResult.QuotaExceeded
            sawRetryable -> GeminiCallResult.Overloaded
            sawUnavailable -> GeminiCallResult.ModelUnavailable("All configured models are unavailable.")
            lastFailure != null -> lastFailure
            else -> GeminiCallResult.Overloaded
        }
    }

    /**
     * Sends a tiny text-only ping to [model] for the Settings "Test connection" button.
     */
    suspend fun testModelConnection(
        apiKey: String,
        model: String
    ): ModelTestResult = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().removePrefix("models/")
        if (apiKey.isBlank()) {
            return@withContext ModelTestResult(cleanModel, false, null, "No API key")
        }

        val payload = applyThinkingConfigForModel(
            cleanModel,
            GeminiRequest(
                contents = listOf(
                    GeminiContent(role = "user", parts = listOf(GeminiPart(text = "Reply with OK.")))
                ),
                generationConfig = GeminiGenerationConfig(
                    maxOutputTokens = 32
                )
            )
        )

        val request = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:generateContent")
            .header("x-goog-api-key", apiKey.trim())
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    ModelTestResult(cleanModel, true, code, "HTTP $code OK")
                } else {
                    val reason = try {
                        json.decodeFromString<GeminiResponse>(body).error?.status
                    } catch (_: Exception) {
                        null
                    }
                    val label = if (!reason.isNullOrBlank()) "HTTP $code ($reason)" else "HTTP $code"
                    ModelTestResult(cleanModel, false, code, label)
                }
            }
        } catch (_: UnknownHostException) {
            ModelTestResult(cleanModel, false, null, "No internet")
        } catch (_: ConnectException) {
            ModelTestResult(cleanModel, false, null, "No internet")
        } catch (_: SocketTimeoutException) {
            ModelTestResult(cleanModel, false, null, "Timeout")
        } catch (_: InterruptedIOException) {
            ModelTestResult(cleanModel, false, null, "Timeout")
        } catch (_: Exception) {
            ModelTestResult(cleanModel, false, null, "Error")
        }
    }

    internal fun applyThinkingConfigForModel(
        model: String,
        requestPayload: GeminiRequest
    ): GeminiRequest {
        val cleanModel = model.trim().removePrefix("models/")
        val baseConfig = requestPayload.generationConfig ?: GeminiGenerationConfig()
        val adjustedConfig = if (cleanModel == MODEL_WITH_LOW_THINKING) {
            // Gemini 3.8 Flash deprecates temperature and supports thinkingLevel "low" | "medium" | "high"
            baseConfig.copy(
                temperature = null,
                thinkingConfig = GeminiThinkingConfig(thinkingLevel = "LOW")
            )
        } else {
            baseConfig.copy(thinkingConfig = null)
        }
        return requestPayload.copy(generationConfig = adjustedConfig)
    }

    internal fun mapHttpError(code: Int, body: String): GeminiCallResult {
        val apiMessage = try {
            json.decodeFromString<GeminiResponse>(body).error?.message
        } catch (_: Exception) {
            null
        }
        val lower = (apiMessage ?: body).lowercase()

        return when {
            code == 401 || code == 403 ||
                (code == 400 && (lower.contains("api key") || lower.contains("api_key"))) -> {
                GeminiCallResult.InvalidApiKey("Check your Gemini API key in Settings")
            }

            code == 404 ||
                lower.contains("no longer available") ||
                lower.contains("is not found") ||
                lower.contains("not found for api version") ||
                lower.contains("retired") ||
                lower.contains("deprecated") -> {
                GeminiCallResult.ModelUnavailable("Model unavailable (HTTP $code)")
            }

            code == 503 || code == 429 || code == 500 || code == 504 -> {
                GeminiCallResult.RetryableError(code, "Server busy (HTTP $code)")
            }

            code == 400 -> {
                val shortReason = sanitizeShortReason(apiMessage)
                GeminiCallResult.BadRequest(shortReason)
            }

            else -> {
                GeminiCallResult.Failure("Request failed (HTTP $code). Please try again.")
            }
        }
    }

    private fun sanitizeShortReason(apiMessage: String?): String {
        val cleaned = apiMessage?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.startsWith("{") || cleaned.startsWith("[")) {
            return "Gemini could not process this request (HTTP 400)."
        }
        val singleLine = cleaned.lineSequence().firstOrNull()?.trim().orEmpty()
        return if (singleLine.length > 110) {
            singleLine.take(107) + "..."
        } else {
            singleLine
        }
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MODEL_WITH_LOW_THINKING = "gemini-3.8-flash"
        private const val RETRY_BASE_DELAY_MS = 1_800L
        const val OVERALL_TIMEOUT_MS = 60_000L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
