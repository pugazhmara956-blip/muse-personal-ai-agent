package com.muse.agent.data.remote

import com.muse.agent.data.models.AttachmentPayload
import com.muse.agent.data.models.MemoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DirectGeminiResult(
    val interactionId: String?,
    val reply: String,
    val usedSearch: Boolean = false,
    val usedModel: String = "gemini-helium"
)

/**
 * Talks directly to the official Google Gemini Interactions REST API using the user's
 * own API key stored in EncryptedSharedPreferences.
 *
 * Includes smart free-tier resilience:
 *  - Google Search grounding is optional (OFF by default to prevent free-tier 429 errors).
 *  - On HTTP 429, automatically retries without google_search and falls back through
 *    lighter current Gemini/Gemma models before showing a clear, friendly message.
 *
 * SECURITY: Never hardcode API keys, and always redact keys from error text.
 */
object DirectGeminiClient {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val FALLBACK_MODELS = listOf(
        "gemini-helium",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemma-4-31b-it"
    )

    fun isLikelyApiKey(value: String): Boolean {
        val v = value.trim()
        return (v.startsWith("AQ.") || v.startsWith("AIza")) && !v.startsWith("http")
    }

    fun isValidHttpUrl(value: String): Boolean {
        val v = value.trim().lowercase()
        return (v.startsWith("http://") || v.startsWith("https://")) && v.length > 10
    }

    fun redactKey(text: String, apiKey: String): String {
        val k = apiKey.trim()
        return if (k.length >= 6) text.replace(k, "[REDACTED_KEY]") else text
    }

    fun buildFallbackChain(preferredModel: String): List<String> {
        val clean = preferredModel.trim().ifBlank { "gemini-helium" }
        return (listOf(clean) + FALLBACK_MODELS).distinct()
    }

    fun buildSystemInstruction(memories: List<MemoryItem>, languageCode: String): String {
        val langRule = when (languageCode) {
            "ta" -> "Respond primarily in natural Tamil (தமிழ்), keeping code and URLs in English."
            "en" -> "Respond in clear, natural English."
            else -> "Respond in the same language the user uses (supports English, Tamil / தமிழ், and Tanglish)."
        }
        val memBlock = if (memories.isEmpty()) {
            "(No saved memories yet.)"
        } else {
            memories.take(30).joinToString("\n") { "- [${it.category}] ${it.key}: ${it.value}" }
        }
        return """
            You are MUSE, a warm, intelligent personal AI assistant running on the user's Android phone.
            Language rule: $langRule
            Answer ANY general knowledge, science, math, coding, writing, business, or daily-life question clearly and concisely.
            Never ask for or store passwords or payment details.

            User personal memory:
            $memBlock
        """.trimIndent()
    }

    fun parseInteractionResponse(rawJson: String, usedModel: String = "gemini-helium"): DirectGeminiResult {
        val obj = JSONObject(rawJson)
        val interactionId = obj.optString("id").ifBlank { null }
        val textParts = mutableListOf<String>()
        var usedSearch = false

        val steps = obj.optJSONArray("steps")
        if (steps != null) {
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                when (step.optString("type")) {
                    "google_search_call", "google_search_result" -> usedSearch = true
                    "model_output" -> {
                        val content = step.optJSONArray("content") ?: continue
                        for (j in 0 until content.length()) {
                            val item = content.optJSONObject(j) ?: continue
                            if (item.optString("type") == "text") {
                                val t = item.optString("text").trim()
                                if (t.isNotEmpty()) textParts.add(t)
                            }
                        }
                    }
                }
            }
        }

        val reply = if (textParts.isNotEmpty()) {
            textParts.joinToString("\n\n")
        } else {
            obj.optString("output_text").trim().ifBlank { "I received an empty response from Gemini." }
        }

        return DirectGeminiResult(
            interactionId = interactionId,
            reply = reply,
            usedSearch = usedSearch,
            usedModel = usedModel
        )
    }

    fun formatFriendlyError(code: Int, rawBody: String, apiKey: String): String {
        val safe = redactKey(rawBody, apiKey)
        if (code == 429) {
            return "Your Gemini API key has hit its quota / rate limit (HTTP 429) across all fallback models.\n\n" +
                "How to fix:\n" +
                "1. Open https://aistudio.google.com/rate-limit to check your quota.\n" +
                "2. Make sure your key belongs to a project with active Gemini API quota (or free-tier allowance).\n" +
                "3. Try switching model to \"3.5-flash-lite\" in Settings, or wait a minute and retry.\n\n" +
                "Tip: Commands like \"Search Amazon for ...\", \"Open YouTube\", \"Open Canva\", or \"Open Gmail\" work instantly on your phone with zero API quota!"
        }
        if (code == 401 || code == 403) {
            return "Gemini API authentication failed (HTTP $code). Please verify your API key in Settings > Direct Phone AI."
        }
        return "Gemini API HTTP $code: ${safe.take(320)}"
    }

    suspend fun chat(
        apiKey: String,
        model: String,
        message: String,
        languageCode: String,
        memories: List<MemoryItem>,
        previousInteractionId: String?,
        attachments: List<AttachmentPayload> = emptyList(),
        enableGoogleSearch: Boolean = false
    ): Result<DirectGeminiResult> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Gemini API key is empty."))

        val chain = buildFallbackChain(model)
        var lastCode = 0
        var lastRaw = ""

        for (candidateModel in chain) {
            val attempts = if (enableGoogleSearch) listOf(true, false) else listOf(false)
            for (useSearch in attempts) {
                val payload = JSONObject()
                    .put("model", candidateModel)
                    .put("system_instruction", buildSystemInstruction(memories, languageCode))

                if (useSearch) {
                    payload.put("tools", JSONArray().put(JSONObject().put("type", "google_search")))
                }
                // Only reuse previousInteractionId on the primary preferred model to avoid cross-model mismatch
                if (candidateModel == chain.first() && !previousInteractionId.isNullOrBlank()) {
                    payload.put("previous_interaction_id", previousInteractionId)
                }

                if (attachments.isEmpty()) {
                    payload.put("input", message)
                } else {
                    val inputArr = JSONArray()
                    attachments.forEach { att ->
                        val type = when {
                            att.mimeType.startsWith("image/") -> "image"
                            att.mimeType.startsWith("audio/") -> "audio"
                            else -> "document"
                        }
                        inputArr.put(
                            JSONObject()
                                .put("type", type)
                                .put("mime_type", att.mimeType)
                                .put("data", att.dataBase64)
                        )
                    }
                    inputArr.put(JSONObject().put("type", "text").put("text", message))
                    payload.put("input", inputArr)
                }

                val req = Request.Builder()
                    .url(ENDPOINT)
                    .header("x-goog-api-key", key)
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()

                try {
                    val outcome: Pair<Int, String>? = http.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string() ?: "{}"
                        if (resp.isSuccessful) {
                            return@withContext Result.success(parseInteractionResponse(raw, candidateModel))
                        }
                        if (resp.code == 429 || resp.code == 404 || (resp.code == 400 && useSearch)) {
                            Pair(resp.code, raw)
                        } else {
                            return@withContext Result.failure(
                                IllegalStateException(formatFriendlyError(resp.code, raw, key))
                            )
                        }
                    }
                    if (outcome != null) {
                        lastCode = outcome.first
                        lastRaw = outcome.second
                    }
                } catch (exc: Exception) {
                    return@withContext Result.failure(
                        IllegalStateException("Network error contacting Gemini: ${redactKey(exc.message ?: "unknown", key)}")
                    )
                }
            }
        }

        Result.failure(IllegalStateException(formatFriendlyError(lastCode, lastRaw, key)))
    }
}
