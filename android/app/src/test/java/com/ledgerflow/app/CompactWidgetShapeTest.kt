package com.ledgerflow.app

import com.ledgerflow.app.widget.CompactWidgetShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactWidgetShapeTest {
    @Test
    fun aSlimBarKeepsOnlyTheButtons() {
        val bar = CompactWidgetShape.of(widthDp = 250, heightDp = 60)
        assertFalse(bar.showBalance)
        assertFalse(bar.showHeader)
        assertFalse(bar.showStats)
        assertTrue(bar.showPasteButton)
    }

    @Test
    fun aSquareTileShowsTheBalanceAndTrimsButtons() {
        val tile = CompactWidgetShape.of(widthDp = 160, heightDp = 150)
        assertTrue(tile.showBalance)
        assertTrue(tile.showStats)
        assertFalse(tile.showPasteButton)
        assertTrue(tile.shortLabel)
        assertFalse(tile.showIncome)
    }

    @Test
    fun aWideCardShowsEverything() {
        val card = CompactWidgetShape.of(widthDp = 320, heightDp = 200)
        assertTrue(card.showHeader && card.showBalance && card.showStats && card.showIncome)
        assertEquals(36, card.balanceSp)
    }
}
