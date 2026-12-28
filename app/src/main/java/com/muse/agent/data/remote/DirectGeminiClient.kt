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
    val usedSearch: Boolean = false
)

/**
 * Allows MUSE Android to talk directly to the official Google Gemini Interactions REST API
 * using a user-supplied API key stored securely in EncryptedSharedPreferences.
 *
 * SECURITY: Never hardcode an API key in source code or APKs, and never log/echo the key.
 */
object DirectGeminiClient {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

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
            Use Google Search when current information is needed.
            Never ask for or store passwords or payment details.

            User personal memory:
            $memBlock
        """.trimIndent()
    }

    fun parseInteractionResponse(rawJson: String): DirectGeminiResult {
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

        return DirectGeminiResult(interactionId = interactionId, reply = reply, usedSearch = usedSearch)
    }

    suspend fun chat(
        apiKey: String,
        model: String,
        message: String,
        languageCode: String,
        memories: List<MemoryItem>,
        previousInteractionId: String?,
        attachments: List<AttachmentPayload> = emptyList()
    ): Result<DirectGeminiResult> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Gemini API key is empty."))

        runCatching {
            val payload = JSONObject()
                .put("model", model.trim().ifBlank { "gemini-helium" })
                .put("system_instruction", buildSystemInstruction(memories, languageCode))
                .put("tools", JSONArray().put(JSONObject().put("type", "google_search")))

            if (!previousInteractionId.isNullOrBlank()) {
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

            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                if (!resp.isSuccessful) {
                    val safe = redactKey(raw, key).take(400)
                    error("Gemini API HTTP ${resp.code}: $safe")
                }
                parseInteractionResponse(raw)
            }
        }
    }
}
