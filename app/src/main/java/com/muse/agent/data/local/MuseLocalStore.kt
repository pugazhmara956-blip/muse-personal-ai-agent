package com.muse.agent.data.local

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.muse.agent.data.models.ChatMessage
import com.muse.agent.data.models.MemoryItem
import com.muse.agent.data.models.MuseSettings
import com.muse.agent.data.models.VoiceLanguage

class MuseLocalStore(context: Context) : SQLiteOpenHelper(context, "muse_local.db", null, 1) {

    private val prefs: SharedPreferences = createSecurePrefs(context)

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "muse_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.getSharedPreferences("muse_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS messages (
                id TEXT PRIMARY KEY,
                conversation_id TEXT NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                language TEXT NOT NULL,
                tool_summary TEXT NOT NULL DEFAULT '',
                timestamp_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memories (
                id TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                mem_key TEXT NOT NULL,
                mem_value TEXT NOT NULL,
                source TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS messages")
        db.execSQL("DROP TABLE IF EXISTS memories")
        onCreate(db)
    }

    fun loadSettings(): MuseSettings {
        val langCode = prefs.getString("language", "auto") ?: "auto"
        val lang = VoiceLanguage.entries.find { it.code == langCode } ?: VoiceLanguage.AUTO
        return MuseSettings(
            backendUrl = prefs.getString("backend_url", "http://10.0.2.2:8000") ?: "http://10.0.2.2:8000",
            deviceToken = prefs.getString("device_token", "") ?: "",
            deviceName = prefs.getString("device_name", "My-Android-Phone") ?: "My-Android-Phone",
            geminiApiKey = prefs.getString("gemini_api_key", "") ?: "",
            geminiModel = prefs.getString("gemini_model", "gemini-helium") ?: "gemini-helium",
            enableDirectSearch = prefs.getBoolean("enable_direct_search", false),
            language = lang,
            speechRate = prefs.getFloat("speech_rate", 1.0f),
            wakePhraseEnabled = prefs.getBoolean("wake_phrase", false),
            continuousVoice = prefs.getBoolean("continuous_voice", false),
            micMuted = prefs.getBoolean("mic_muted", false),
            autoSpeakReplies = prefs.getBoolean("auto_speak", true)
        )
    }

    fun saveSettings(s: MuseSettings) {
        prefs.edit()
            .putString("backend_url", s.backendUrl.trim().trimEnd('/'))
            .putString("device_token", s.deviceToken.trim())
            .putString("device_name", s.deviceName.trim())
            .putString("gemini_api_key", s.geminiApiKey.trim())
            .putString("gemini_model", s.geminiModel.trim().ifBlank { "gemini-helium" })
            .putBoolean("enable_direct_search", s.enableDirectSearch)
            .putString("language", s.language.code)
            .putFloat("speech_rate", s.speechRate)
            .putBoolean("wake_phrase", s.wakePhraseEnabled)
            .putBoolean("continuous_voice", s.continuousVoice)
            .putBoolean("mic_muted", s.micMuted)
            .putBoolean("auto_speak", s.autoSpeakReplies)
            .apply()
    }

    fun getLastConversationId(): String? = prefs.getString("last_conv_id", null)
    fun setLastConversationId(id: String?) {
        prefs.edit().putString("last_conv_id", id).apply()
    }

    fun getDirectInteractionId(): String? = prefs.getString("direct_interaction_id", null)
    fun setDirectInteractionId(id: String?) {
        prefs.edit().putString("direct_interaction_id", id).apply()
    }

    fun saveMessage(msg: ChatMessage) {
        val cv = ContentValues().apply {
            put("id", msg.id)
            put("conversation_id", msg.conversationId)
            put("role", msg.role)
            put("content", msg.content)
            put("language", msg.language)
            put("tool_summary", msg.toolSummary)
            put("timestamp_ms", msg.timestampMs)
        }
        writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadMessages(limit: Int = 100): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        val cursor = readableDatabase.rawQuery(
            "SELECT id, conversation_id, role, content, language, tool_summary, timestamp_ms " +
                "FROM messages ORDER BY timestamp_ms ASC LIMIT ?",
            arrayOf(limit.toString())
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    ChatMessage(
                        id = it.getString(0),
                        conversationId = it.getString(1),
                        role = it.getString(2),
                        content = it.getString(3),
                        language = it.getString(4),
                        toolSummary = it.getString(5),
                        timestampMs = it.getLong(6)
                    )
                )
            }
        }
        return list
    }

    fun clearMessages() {
        writableDatabase.delete("messages", null, null)
        setLastConversationId(null)
        setDirectInteractionId(null)
    }

    fun upsertLocalMemory(item: MemoryItem) {
        val cv = ContentValues().apply {
            put("id", item.id)
            put("category", item.category)
            put("mem_key", item.key)
            put("mem_value", item.value)
            put("source", item.source)
        }
        writableDatabase.insertWithOnConflict("memories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteLocalMemory(id: String) {
        writableDatabase.delete("memories", "id = ?", arrayOf(id))
    }

    fun replaceMemories(items: List<MemoryItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("memories", null, null)
            items.forEach { m ->
                val cv = ContentValues().apply {
                    put("id", m.id)
                    put("category", m.category)
                    put("mem_key", m.key)
                    put("mem_value", m.value)
                    put("source", m.source)
                }
                db.insert("memories", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadLocalMemories(): List<MemoryItem> {
        val list = mutableListOf<MemoryItem>()
        val cursor = readableDatabase.rawQuery(
            "SELECT id, category, mem_key, mem_value, source FROM memories",
            null
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    MemoryItem(
                        id = it.getString(0),
                        category = it.getString(1),
                        key = it.getString(2),
                        value = it.getString(3),
                        source = it.getString(4)
                    )
                )
            }
        }
        return list
    }
}
