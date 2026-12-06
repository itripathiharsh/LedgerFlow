package com.ledgerflow.app

import com.ledgerflow.app.support.SUPPORT_EMAIL
import com.ledgerflow.app.support.SupportTopic
import com.ledgerflow.app.support.supportMailUri
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportMailTest {
    private fun uri(topic: SupportTopic) = supportMailUri(
        topic = topic,
        versionName = "2.2.0",
        versionCode = 23,
        androidRelease = "14",
        device = "Google Pixel 8",
        bodyIntro = "Tell me & more?",
    )

    private fun part(uri: String, key: String): String {
        val raw = uri.substringAfter("?").split("&").first { it.startsWith("$key=") }.substringAfter("=")
        return URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    }

    @Test
    fun `goes to the support address with a subject per topic`() {
        val bug = uri(SupportTopic.BUG)
        assertTrue(bug.startsWith("mailto:$SUPPORT_EMAIL?"))
        assertEquals("PennyMere: Bug report", part(bug, "subject"))
        assertEquals("PennyMere: Feature idea", part(uri(SupportTopic.FEATURE), "subject"))
        assertEquals("PennyMere: Question", part(uri(SupportTopic.QUESTION), "subject"))
    }

    @Test
    fun `body carries the version and phone, and special characters survive`() {
        val link = uri(SupportTopic.BUG)
        assertFalse("spaces must be %20, not +", link.contains("+"))
        val body = part(link, "body")
        assertTrue(body.startsWith("Tell me & more?"))
        assertTrue(body.contains("App: PennyMere 2.2.0 (23)"))
        assertTrue(body.contains("Android: 14"))
        assertTrue(body.contains("Phone: Google Pixel 8"))
    }
}
