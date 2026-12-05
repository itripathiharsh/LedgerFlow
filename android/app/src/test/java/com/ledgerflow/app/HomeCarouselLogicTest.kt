package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.ui.screens.dotWindow
import com.ledgerflow.app.ui.screens.isDebtAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCarouselLogicTest {
    private fun acc(type: String, balance: Long) =
        AccountEntity("id", "n", "", type, "INR", balance, "", 0L, "MANUAL", "OK", null, 1L, 1L)

    @Test
    fun cardsAndLoansOwingMoneyAreDebtAndOtherAccountsAreAssets() {
        assertTrue(isDebtAccount(acc("CREDIT_CARD", -5_000L)))
        assertTrue(isDebtAccount(acc("LOAN", -100_000L)))
        assertTrue(isDebtAccount(acc("OVERDRAFT", -1_000L)))
        // A card paid past zero is the user's money, and an ordinary account that dips below zero is still an asset account.
        assertFalse(isDebtAccount(acc("CREDIT_CARD", 2_000L)))
        assertFalse(isDebtAccount(acc("SAVINGS", 10_000L)))
        assertFalse(isDebtAccount(acc("CHECKING", -500L)))
        assertFalse(isDebtAccount(acc("CASH", 0L)))
        assertFalse(isDebtAccount(acc("INVESTMENT", 99L)))
    }

    @Test
    fun aNewCardWithNothingOwedStillReadsAsDebt() {
        assertTrue(isDebtAccount(acc("CREDIT_CARD", 0L)))
        assertTrue(isDebtAccount(acc("LOAN", 0L)))
    }

    @Test
    fun dotsShowEveryAccountUpToSevenThenSlideWithoutHidingAny() {
        assertEquals(0 until 1, dotWindow(1, 0))
        assertEquals(0 until 7, dotWindow(7, 6))
        assertEquals(0 until 7, dotWindow(30, 0))
        assertEquals(0 until 7, dotWindow(30, 2))
        assertEquals(7 until 14, dotWindow(30, 10))
        assertEquals(23 until 30, dotWindow(30, 29))
        // The current page is always one of the dots.
        for (n in 1..40) for (c in 0 until n) assertTrue(c in dotWindow(n, c))
    }
}
