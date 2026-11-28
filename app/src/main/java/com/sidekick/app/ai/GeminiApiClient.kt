package com.sidekick.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed class GeminiCallResult {
    data class Success(val text: String) : GeminiCallResult()
    data object NoInternet : GeminiCallResult()
    data class InvalidApiKey(val details: String) : GeminiCallResult()
    data class ModelUnavailable(val details: String) : GeminiCallResult()
    data class RateLimited(val details: String) : GeminiCallResult()
    data class Failure(val message: String) : GeminiCallResult()
}

/**
 * Lightweight OkHttp + Kotlinx Serialization client for the Gemini Generative Language REST API.
 */
class GeminiApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    suspend fun generateContent(
        apiKey: String,
        model: String,
        requestPayload: GeminiRequest
    ): GeminiCallResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiCallResult.InvalidApiKey("No Gemini API key configured.")
        }

        val cleanModel = model.trim().removePrefix("models/").ifEmpty {
            com.sidekick.app.data.SidekickPreferences.DEFAULT_MODEL
        }
        val url = "$BASE_URL/models/$cleanModel:generateContent"
        val bodyString = json.encodeToString(requestPayload)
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

                val text = parsed.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.mapNotNull { it.text }
                    ?.joinToString("\n")
                    ?.trim()

                if (text.isNullOrBlank()) {
                    GeminiCallResult.Failure("Gemini returned an empty answer. Try again.")
                } else {
                    GeminiCallResult.Success(text)
                }
            }
        } catch (_: UnknownHostException) {
            GeminiCallResult.NoInternet
        } catch (_: ConnectException) {
            GeminiCallResult.NoInternet
        } catch (_: SocketTimeoutException) {
            GeminiCallResult.Failure("Request timed out. Check your connection and try again.")
        } catch (e: IOException) {
            GeminiCallResult.Failure(e.message ?: "Network error while contacting Gemini.")
        } catch (e: Exception) {
            GeminiCallResult.Failure(e.message ?: "Unexpected error while contacting Gemini.")
        }
    }

    internal fun mapHttpError(code: Int, body: String): GeminiCallResult {
        val apiMessage = try {
            json.decodeFromString<GeminiResponse>(body).error?.message
        } catch (_: Exception) {
            null
        }
        val lower = (apiMessage ?: body).lowercase()

        return when {
            code == 404 ||
                lower.contains("no longer available") ||
                lower.contains("is not found") ||
                lower.contains("not found for api version") ||
                lower.contains("retired") ||
                lower.contains("deprecated") -> {
                GeminiCallResult.ModelUnavailable(
                    apiMessage ?: "Model not found or unavailable (HTTP $code)."
                )
            }
            code == 401 || code == 403 ||
                (code == 400 && (lower.contains("api key") || lower.contains("api_key"))) -> {
                GeminiCallResult.InvalidApiKey(
                    apiMessage ?: "Your Gemini API key was rejected. Check it in Settings."
                )
            }
            code == 429 -> {
                GeminiCallResult.RateLimited(
                    apiMessage ?: "Rate limit reached. Wait a moment and try again."
                )
            }
            else -> {
                GeminiCallResult.Failure(
                    apiMessage ?: "Gemini request failed (HTTP $code)."
                )
            }
        }
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
