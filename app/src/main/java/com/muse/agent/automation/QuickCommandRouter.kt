package com.muse.agent.automation

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

data class QuickIntentResult(
    val handled: Boolean,
    val reply: String = ""
)

/**
 * Handles common phone actions (Amazon/YouTube/Google/Gmail/Canva search & app opening)
 * instantly via Android Intents — works even offline or when API quota is exhausted.
 */
object QuickCommandRouter {

    fun parseSearchUrl(prompt: String): Pair<String, String>? {
        val text = prompt.trim()
        val lower = text.lowercase()

        // Amazon search: "Search Amazon for laptop under 50000" / "Open Amazon and search for ..." / "Find ... on Amazon"
        val amazonMatch = Regex("""(?i)(?:search|find)\s+amazon\s+(?:for\s+)?(.+)$""").find(text)
            ?: Regex("""(?i)amazon.*?(?:search(?:\s+for)?|find)\s+(.+)$""").find(text)
            ?: Regex("""(?i)(?:search(?:\s+for)?|find)\s+(.+?)\s+on\s+amazon""").find(text)
        if (amazonMatch != null) {
            val q = amazonMatch.groupValues[1].trim()
            val enc = URLEncoder.encode(q, "UTF-8")
            return "Amazon search for \"$q\"" to "https://www.amazon.in/s?k=$enc"
        }

        // YouTube search: "Search YouTube for ..." / "Open YouTube and play ..." / "Find ... on YouTube"
        val ytMatch = Regex("""(?i)(?:search|find|play)\s+youtube\s+(?:for\s+)?(.+)$""").find(text)
            ?: Regex("""(?i)youtube.*?(?:search(?:\s+for)?|play|find)\s+(.+)$""").find(text)
            ?: Regex("""(?i)(?:search(?:\s+for)?|play|find)\s+(.+?)\s+on\s+youtube""").find(text)
        if (ytMatch != null) {
            val q = ytMatch.groupValues[1].trim()
            val enc = URLEncoder.encode(q, "UTF-8")
            return "YouTube search for \"$q\"" to "https://www.youtube.com/results?search_query=$enc"
        }

        // Direct open website commands
        return when {
            lower in listOf("open canva", "launch canva") || lower.contains("open canva") ->
                "Canva" to "https://www.canva.com"
            lower in listOf("open gmail", "check gmail", "open email") ->
                "Gmail" to "https://mail.google.com"
            lower in listOf("open amazon") ->
                "Amazon" to "https://www.amazon.in"
            lower in listOf("open youtube") ->
                "YouTube" to "https://www.youtube.com"
            lower.startsWith("search google for ") -> {
                val q = text.removePrefix("search google for ").removePrefix("Search Google for ").trim()
                "Google search for \"$q\"" to "https://www.google.com/search?q=${URLEncoder.encode(q, "UTF-8")}"
            }
            else -> null
        }
    }

    fun tryHandleLocally(context: Context, prompt: String): QuickIntentResult {
        val target = parseSearchUrl(prompt) ?: return QuickIntentResult(handled = false)
        val (label, url) = target
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            QuickIntentResult(
                handled = true,
                reply = "Opened $label on your phone!\n$url"
            )
        } catch (e: Exception) {
            QuickIntentResult(
                handled = true,
                reply = "I prepared $label ($url), but couldn't launch a browser: ${e.message}"
            )
        }
    }
}
