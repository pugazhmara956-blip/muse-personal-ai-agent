package com.muse.agent.pairing

import com.muse.agent.data.models.PairingPayload
import org.json.JSONObject

object PairingCodeParser {
    /**
     * Parses a QR code JSON payload produced by the MUSE backend/CLI,
     * OR a simple "SERVER_URL|CODE" / bare "ABCD-1234" string.
     */
    fun parse(raw: String, fallbackServerUrl: String = ""): PairingPayload? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // JSON QR format: {"app":"MUSE","server_url":"...","code":"ABCD-1234","label":"..."}
        if (trimmed.startsWith("{")) {
            return try {
                val obj = JSONObject(trimmed)
                val code = obj.optString("code", "").trim().uppercase()
                val url = obj.optString("server_url", fallbackServerUrl).trim().trimEnd('/')
                val label = obj.optString("label", "MUSE Device")
                if (code.length < 4 || url.isEmpty()) null
                else PairingPayload(serverUrl = url, code = code, label = label)
            } catch (_: Exception) {
                null
            }
        }

        // Pipe format: https://host:8000|ABCD-1234
        if (trimmed.contains("|")) {
            val parts = trimmed.split("|", limit = 2)
            val url = parts[0].trim().trimEnd('/')
            val code = parts[1].trim().uppercase()
            return if (code.length >= 4 && url.isNotEmpty()) {
                PairingPayload(serverUrl = url, code = code)
            } else null
        }

        // Bare code format: ABCD-1234
        val normalized = trimmed.uppercase()
        val validCode = normalized.matches(Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$")) ||
            normalized.matches(Regex("^[A-Z0-9]{6,12}$"))
        return if (validCode && fallbackServerUrl.isNotBlank()) {
            PairingPayload(serverUrl = fallbackServerUrl.trimEnd('/'), code = normalized)
        } else null
    }
}
