package com.muse.agent

import com.muse.agent.data.remote.DirectGeminiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectGeminiClientTest {

    @Test
    fun detectsLikelyApiKeysAndValidUrls() {
        assertTrue(DirectGeminiClient.isLikelyApiKey("AQ.Ab8ExampleFakeKey123"))
        assertTrue(DirectGeminiClient.isLikelyApiKey("AIzaSyFakeExampleKey123"))
        assertFalse(DirectGeminiClient.isLikelyApiKey("http://192.168.1.50:8000"))

        assertTrue(DirectGeminiClient.isValidHttpUrl("http://192.168.1.50:8000"))
        assertTrue(DirectGeminiClient.isValidHttpUrl("https://muse.example.com"))
        assertFalse(DirectGeminiClient.isValidHttpUrl("AQ.Ab8ExampleFakeKey123"))
        assertFalse(DirectGeminiClient.isValidHttpUrl(""))
    }

    @Test
    fun redactsApiKeyFromErrorMessages() {
        val redacted = DirectGeminiClient.redactKey("Bad key AQ.SecretTest999 failed", "AQ.SecretTest999")
        assertFalse(redacted.contains("AQ.SecretTest999"))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
    }

    @Test
    fun parsesInteractionsStepsResponse() {
        val json = """
            {
              "id": "int_123",
              "steps": [
                {"type": "google_search_call"},
                {
                  "type": "model_output",
                  "content": [
                    {"type": "text", "text": "Hello from MUSE!"}
                  ]
                }
              ]
            }
        """.trimIndent()
        val res = DirectGeminiClient.parseInteractionResponse(json)
        assertEquals("int_123", res.interactionId)
        assertEquals("Hello from MUSE!", res.reply)
        assertTrue(res.usedSearch)
    }
}
