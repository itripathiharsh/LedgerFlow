package com.ledgerflow.app

import com.ledgerflow.app.usage.UsageCount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageCountTest {
    @Test
    fun `sends once a day, only when on, on a real build with a server`() {
        assertTrue(UsageCount.shouldSend(enabled = true, devBuild = false, hasServer = true, lastSentDay = null, today = "2026-12-06"))
        assertTrue(UsageCount.shouldSend(true, false, true, "2026-12-05", "2026-12-06"))
        assertFalse("already sent today", UsageCount.shouldSend(true, false, true, "2026-12-06", "2026-12-06"))
        assertFalse("switched off", UsageCount.shouldSend(false, false, true, null, "2026-12-06"))
        assertFalse("dev build", UsageCount.shouldSend(true, true, true, null, "2026-12-06"))
        assertFalse("no server configured", UsageCount.shouldSend(true, false, false, null, "2026-12-06"))
    }

    @Test
    fun `body carries exactly the five anonymous values`() {
        val json = Json.parseToJsonElement(
            UsageCount.body("00000000-0000-4000-8000-000000000001", 24, "2.4.0", "hinglish", 34),
        ).jsonObject
        assertEquals(setOf("p_install_id", "p_version_code", "p_version_name", "p_lang", "p_sdk"), json.keys)
        assertEquals("24", json["p_version_code"]!!.jsonPrimitive.content)
        assertEquals("hinglish", json["p_lang"]!!.jsonPrimitive.content)
    }

    @Test
    fun `long values are cut to what the server accepts`() {
        val json = Json.parseToJsonElement(UsageCount.body("id", 1, "x".repeat(40), "y".repeat(40), 30)).jsonObject
        assertEquals(20, json["p_version_name"]!!.jsonPrimitive.content.length)
        assertEquals(12, json["p_lang"]!!.jsonPrimitive.content.length)
    }
}
