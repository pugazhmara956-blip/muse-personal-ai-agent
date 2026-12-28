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

    @Test
    fun buildsFallbackChainWithoutDuplicates() {
        val chain = DirectGeminiClient.buildFallbackChain("gemini-3.5-flash-lite")
        assertEquals("gemini-3.5-flash-lite", chain.first())
        assertTrue(chain.contains("gemini-helium"))
        assertTrue(chain.contains("gemma-4-31b-it"))
        assertEquals(chain.size, chain.distinct().size)
    }

    @Test
    fun formatsFriendly429QuotaMessage() {
        val msg = DirectGeminiClient.formatFriendlyError(429, """{"error":"too_many_requests"}""", "AQ.Fake123")
        assertTrue(msg.contains("quota"))
        assertTrue(msg.contains("aistudio.google.com/rate-limit"))
        assertFalse(msg.contains("AQ.Fake123"))
    }

    @Test
    fun quickCommandRouterParsesAmazonAndYoutube() {
        val amazon = com.muse.agent.automation.QuickCommandRouter.parseSearchUrl(
            "Search Amazon for a laptop under 50000 rupees"
        )
        assertTrue(amazon != null && amazon.second.startsWith("https://www.amazon.in/s?k="))
        val yt = com.muse.agent.automation.QuickCommandRouter.parseSearchUrl(
            "search youtube for Tamil coding tutorial"
        )
        assertTrue(yt != null && yt.second.startsWith("https://www.youtube.com/results?search_query="))
        val canva = com.muse.agent.automation.QuickCommandRouter.parseSearchUrl("Open Canva")
        assertEquals("https://www.canva.com", canva?.second)
    }
}
