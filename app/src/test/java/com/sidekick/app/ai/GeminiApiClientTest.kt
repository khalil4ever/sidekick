package com.sidekick.app.ai

import com.sidekick.app.data.SidekickPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiApiClientTest {

    private val client = GeminiApiClient()

    @Test
    fun defaultModelIsGemini38Flash() {
        assertEquals("gemini-3.8-flash", SidekickPreferences.DEFAULT_MODEL)
    }

    @Test
    fun maps404AndRetiredModelErrorsToModelUnavailable() {
        val retiredBody = """{"error":{"code":400,"message":"models/gemini-2.5-flash is no longer available to new users. Please update your code to use models/gemini-3.8-flash"}}"""
        assertTrue(client.mapHttpError(400, retiredBody) is GeminiCallResult.ModelUnavailable)

        val notFoundBody = """{"error":{"code":404,"message":"models/unknown-model is not found for API version v1beta"}}"""
        assertTrue(client.mapHttpError(404, notFoundBody) is GeminiCallResult.ModelUnavailable)
    }

    @Test
    fun mapsInvalidApiKeyAndRateLimitCorrectly() {
        val badKeyBody = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}"""
        assertTrue(client.mapHttpError(400, badKeyBody) is GeminiCallResult.InvalidApiKey)
        assertTrue(client.mapHttpError(429, """{"error":{"code":429,"message":"Quota exceeded"}}""") is GeminiCallResult.RateLimited)
    }
}
