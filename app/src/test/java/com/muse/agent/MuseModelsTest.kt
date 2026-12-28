package com.muse.agent

import com.muse.agent.data.models.OrbState
import com.muse.agent.data.models.VoiceLanguage
import com.muse.agent.ui.components.orbAccentLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MuseModelsTest {

    @Test
    fun supportsEnglishAndTamilLanguages() {
        val codes = VoiceLanguage.entries.map { it.code }
        assertTrue(codes.contains("auto"))
        assertTrue(codes.contains("en"))
        assertTrue(codes.contains("ta"))
        assertEquals("ta-IN", VoiceLanguage.TAMIL.bcp47)
    }

    @Test
    fun orbLabelsReflectAllStates() {
        assertTrue(orbAccentLabel(OrbState.LISTENING).contains("Listening"))
        assertTrue(orbAccentLabel(OrbState.THINKING).contains("Gemini"))
        assertTrue(orbAccentLabel(OrbState.MUTED).contains("Muted"))
        assertTrue(orbAccentLabel(OrbState.SPEAKING).contains("interrupt"))
    }
}
