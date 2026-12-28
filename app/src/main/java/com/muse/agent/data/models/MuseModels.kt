package com.muse.agent.data.models

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED
}

enum class VoiceLanguage(val code: String, val label: String, val bcp47: String) {
    AUTO("auto", "Auto EN/TA", "en-IN"),
    ENGLISH("en", "English", "en-IN"),
    TAMIL("ta", "தமிழ் (Tamil)", "ta-IN")
}

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val language: String = "auto",
    val timestampMs: Long = System.currentTimeMillis(),
    val toolSummary: String = ""
)

data class MemoryItem(
    val id: String,
    val category: String,
    val key: String,
    val value: String,
    val source: String = "user"
)

data class DeviceInfo(
    val id: String,
    val name: String,
    val deviceType: String,
    val online: Boolean,
    val isRevoked: Boolean = false
)

data class TaskItem(
    val id: String,
    val targetDevice: String,
    val action: String,
    val status: String,
    val errorMessage: String? = null
)

data class ApprovalItem(
    val id: String,
    val targetDevice: String,
    val action: String,
    val reason: String,
    val riskLevel: String = "high"
)

data class MuseSettings(
    val backendUrl: String = "http://10.0.2.2:8000",
    val deviceToken: String = "",
    val deviceName: String = "My-Android-Phone",
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-helium",
    val enableDirectSearch: Boolean = false,
    val language: VoiceLanguage = VoiceLanguage.AUTO,
    val speechRate: Float = 1.0f,
    val wakePhraseEnabled: Boolean = false,
    val continuousVoice: Boolean = false,
    val micMuted: Boolean = false,
    val autoSpeakReplies: Boolean = true
)

data class AttachmentPayload(
    val filename: String,
    val mimeType: String,
    val dataBase64: String
)

data class BackendHealth(
    val reachable: Boolean = false,
    val geminiConfigured: Boolean = false,
    val geminiModel: String = "unknown",
    val connectedDevices: Int = 0,
    val webSearchProvider: String = "duckduckgo"
)

data class PairingPayload(
    val serverUrl: String,
    val code: String,
    val label: String = "MUSE Device"
)
