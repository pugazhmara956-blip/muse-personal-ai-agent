package com.muse.agent

import com.muse.agent.pairing.PairingCodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PairingCodeParserTest {

    @Test
    fun parsesQrJsonPayload() {
        val raw = """{"app":"MUSE","version":1,"server_url":"http://192.168.1.50:8000/","code":"abcd-2345","label":"Laptop"}"""
        val parsed = PairingCodeParser.parse(raw)
        assertNotNull(parsed)
        assertEquals("http://192.168.1.50:8000", parsed?.serverUrl)
        assertEquals("ABCD-2345", parsed?.code)
        assertEquals("Laptop", parsed?.label)
    }

    @Test
    fun parsesPipeFormat() {
        val parsed = PairingCodeParser.parse("https://muse.example.com|WXYZ-6789")
        assertNotNull(parsed)
        assertEquals("https://muse.example.com", parsed?.serverUrl)
        assertEquals("WXYZ-6789", parsed?.code)
    }

    @Test
    fun parsesBareCodeWithFallbackUrl() {
        val parsed = PairingCodeParser.parse("qrst-9988", "http://10.0.2.2:8000")
        assertNotNull(parsed)
        assertEquals("http://10.0.2.2:8000", parsed?.serverUrl)
        assertEquals("QRST-9988", parsed?.code)
    }

    @Test
    fun rejectsInvalidInput() {
        assertNull(PairingCodeParser.parse(""))
        assertNull(PairingCodeParser.parse("invalid!"))
        assertNull(PairingCodeParser.parse("""{"server_url":"","code":""}"""))
    }
}
