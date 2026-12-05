package com.ledgerflow.app

import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.NotificationParser.NotificationParseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Real-device QA (2026-12-05): an incoming Google Pay payment was captured, an outgoing one was not.
 * These tests pin that the PARSER reads both directions for the wordings payment apps use.
 * The payloads are representative test inputs written for this test, NOT captured from the phone.
 */
class PaymentDirectionTest {
    private fun inspect(title: String, text: String) =
        NotificationParser.inspectNotification(title = title, text = text, defaultCurrency = "INR", sourceApp = "Google Pay")

    private fun assertOutgoing(title: String, text: String, minor: Long) {
        val r = inspect(title, text)
        assertEquals("title=$title text=$text", NotificationParseKind.PAYMENT, r.kind)
        val p = assertNotNull(r.payment).let { r.payment!! }
        assertEquals("EXPENSE", p.txType)
        assertEquals(-minor, p.amountMinor)
        assertEquals("INR", p.currency)
    }

    private fun assertIncoming(title: String, text: String, minor: Long) {
        val r = inspect(title, text)
        assertEquals("title=$title text=$text", NotificationParseKind.PAYMENT, r.kind)
        val p = r.payment!!
        assertEquals("INCOME", p.txType)
        assertEquals(minor, p.amountMinor)
    }

    @Test
    fun incomingWordings() {
        assertIncoming("Mr KSHITIJ TRIPATHI paid you ₹20.00", "", 2_000)
        assertIncoming("Google Pay", "Mr KSHITIJ TRIPATHI sent you ₹20", 2_000)
        assertIncoming("Money received", "₹20.00 received from Mr KSHITIJ TRIPATHI", 2_000)
    }

    @Test
    fun outgoingWordings() {
        assertOutgoing("Google Pay", "You paid ₹2 to Mr KSHITIJ TRIPATHI", 200)
        assertOutgoing("Payment successful", "₹2 paid to Kshitij Tripathi", 200)
        assertOutgoing("Paid ₹2.00 to Kshitij Tripathi", "", 200)
        assertOutgoing("Google Pay", "You sent ₹2.00 to Kshitij Tripathi", 200)
        assertOutgoing("Payment to Kshitij Tripathi", "₹2.00", 200)
        assertOutgoing("₹2 sent to Kshitij Tripathi", "UPI Ref 123456789012", 200)
    }

    @Test
    fun aRewardNotificationIsNeverAPayment() {
        val r = inspect("You earned a reward!", "Tap to reveal")
        assertEquals(NotificationParseKind.IGNORED, r.kind)
    }
}
