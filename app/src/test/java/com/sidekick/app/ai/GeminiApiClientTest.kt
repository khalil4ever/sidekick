package com.sidekick.app.ai

import com.sidekick.app.data.SidekickPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiApiClientTest {

    private val client = GeminiApiClient(retryDelayProvider = { 0L })

    @Test
    fun defaultModelListMatchesIndependentBackends() {
        assertEquals(
            listOf(
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite",
                "gemini-3.6-flash",
                "gemini-3.1-flash-lite"
            ),
            SidekickPreferences.DEFAULT_MODELS
        )
    }

    @Test
    fun stickyModelPrioritizedWithinTenMinutesAndExpiresAfter() {
        val base = SidekickPreferences.DEFAULT_MODELS
        val now = 1_000_000L

        val withinWindow = SidekickPreferences.orderModelsWithSticky(
            configuredModels = base,
            lastWorkingModel = "gemini-3.5-flash-lite",
            lastWorkingAtMs = now - 5 * 60 * 1000L,
            nowMs = now
        )
        assertEquals(
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-3.8-flash",
                "gemini-3.6-flash",
                "gemini-3.1-flash-lite"
            ),
            withinWindow
        )

        val expired = SidekickPreferences.orderModelsWithSticky(
            configuredModels = base,
            lastWorkingModel = "gemini-3.5-flash-lite",
            lastWorkingAtMs = now - 11 * 60 * 1000L,
            nowMs = now
        )
        assertEquals(base, expired)
    }

    @Test
    fun thinkingConfigLowOnlyForGemini38FlashAndStripsTemperature() {
        val baseReq = GeminiRequest(
            contents = listOf(GeminiContent(role = "user", parts = listOf(GeminiPart(text = "hi")))),
            generationConfig = GeminiGenerationConfig(temperature = 0.35, maxOutputTokens = 800)
        )

        val req38 = client.applyThinkingConfigForModel("gemini-3.8-flash", baseReq)
        assertEquals("LOW", req38.generationConfig?.thinkingConfig?.thinkingLevel)
        assertNull(req38.generationConfig?.temperature)

        val req36 = client.applyThinkingConfigForModel("gemini-3.6-flash", baseReq)
        assertNull(req36.generationConfig?.thinkingConfig)
        assertEquals(0.35, req36.generationConfig?.temperature ?: 0.0, 0.001)

        val req35 = client.applyThinkingConfigForModel("gemini-3.5-flash-lite", baseReq)
        assertNull(req35.generationConfig?.thinkingConfig)
    }

    @Test
    fun mapsHttpErrorsAccordingToRetryPolicy() {
        val retiredBody = """{"error":{"code":400,"message":"models/gemini-2.5-flash is no longer available to new users."}}"""
        assertTrue(client.mapHttpError(400, retiredBody) is GeminiCallResult.ModelUnavailable)
        assertTrue(client.mapHttpError(404, """{"error":{"message":"not found"}}""") is GeminiCallResult.ModelUnavailable)

        assertTrue(client.mapHttpError(503, """{"error":{"message":"high demand"}}""") is GeminiCallResult.RetryableError)
        assertTrue(client.mapHttpError(429, """{"error":{"message":"quota"}}""") is GeminiCallResult.RetryableError)
        assertTrue(client.mapHttpError(500, "{}") is GeminiCallResult.RetryableError)
        assertTrue(client.mapHttpError(504, "{}") is GeminiCallResult.RetryableError)

        assertTrue(client.mapHttpError(401, "{}") is GeminiCallResult.InvalidApiKey)
        assertTrue(client.mapHttpError(403, "{}") is GeminiCallResult.InvalidApiKey)

        val badReq = client.mapHttpError(400, """{"error":{"message":"Invalid JSON payload"}}""")
        assertTrue(badReq is GeminiCallResult.BadRequest)
    }

    @Test
    fun retries503OnceThenSkipsRouted37AliasAndReaches35FlashLite() = runTest {
        val calls = mutableListOf<String>()
        val statuses = mutableListOf<String>()

        val result = client.executeFallbackLoop(
            models = listOf("gemini-3.8-flash", "gemini-3.7-flash", "gemini-3.5-flash-lite"),
            onStatusUpdate = { statuses.add(it) }
        ) { model ->
            calls.add(model)
            if (model == "gemini-3.8-flash") {
                GeminiCallResult.RetryableError(503, "busy")
            } else {
                GeminiCallResult.Success(text = "ok", usedModel = model)
            }
        }

        assertEquals(listOf("gemini-3.8-flash", "gemini-3.8-flash", "gemini-3.5-flash-lite"), calls)
        assertTrue(result is GeminiCallResult.Success)
        assertEquals("gemini-3.5-flash-lite", (result as GeminiCallResult.Success).usedModel)
        assertTrue(statuses.any { it.contains("Gemini is busy", ignoreCase = true) })
    }

    @Test
    fun skips404ImmediatelyAndStopsOn401Or400() = runTest {
        val calls404 = mutableListOf<String>()
        val res404 = client.executeFallbackLoop(listOf("m1", "m2")) { model ->
            calls404.add(model)
            if (model == "m1") GeminiCallResult.ModelUnavailable("404")
            else GeminiCallResult.Success("ok", model)
        }
        assertEquals(listOf("m1", "m2"), calls404)
        assertTrue(res404 is GeminiCallResult.Success)

        val calls401 = mutableListOf<String>()
        val res401 = client.executeFallbackLoop(listOf("m1", "m2")) { model ->
            calls401.add(model)
            GeminiCallResult.InvalidApiKey("bad key")
        }
        assertEquals(listOf("m1"), calls401)
        assertTrue(res401 is GeminiCallResult.InvalidApiKey)

        val calls400 = mutableListOf<String>()
        val res400 = client.executeFallbackLoop(listOf("m1", "m2")) { model ->
            calls400.add(model)
            GeminiCallResult.BadRequest("Bad request")
        }
        assertEquals(listOf("m1"), calls400)
        assertTrue(res400 is GeminiCallResult.BadRequest)
    }

    @Test
    fun returnsOverloadedFor503AndQuotaExceededForAll429() = runTest {
        val res503 = client.executeFallbackLoop(listOf("m1", "m2")) {
            GeminiCallResult.RetryableError(503, "high demand")
        }
        assertTrue(res503 is GeminiCallResult.Overloaded)

        val res429 = client.executeFallbackLoop(listOf("m1", "m2")) {
            GeminiCallResult.RetryableError(429, "quota")
        }
        assertTrue(res429 is GeminiCallResult.QuotaExceeded)
    }
}
