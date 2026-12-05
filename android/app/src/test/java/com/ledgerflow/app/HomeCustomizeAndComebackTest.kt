package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.domain.HomeChart
import com.ledgerflow.app.domain.HomeLayout
import com.ledgerflow.app.domain.HomeSection
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.NudgeInput
import com.ledgerflow.app.domain.NudgePlanner
import com.ledgerflow.app.domain.NudgePrefs
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.domain.StoryKind
import com.ledgerflow.app.domain.Stories
import com.ledgerflow.app.domain.WeekSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class HomeCustomizeAndComebackTest {
    private fun acc(id: String) =
        AccountEntity(id, id, "", "SAVINGS", "INR", 0L, "", 0L, "MANUAL", "OK", null, 1L, 1L)

    // ---- the user's Home layout ----

    @Test
    fun defaultLayoutShowsEveryBlock() {
        val layout = HomeLayout()
        assertEquals(HomeSection.entries.toSet(), layout.visibleOrdered().toSet())
        assertEquals(listOf(HomeChart.WEEKLY_BARS), layout.charts)
    }

    @Test
    fun blocksCanBeHiddenMovedAndBroughtBack() {
        var layout = HomeLayout().toggle(HomeSection.NET_WORTH)
        assertFalse(HomeSection.NET_WORTH in layout.visibleOrdered())
        layout = layout.move(HomeSection.RECENT, -1).move(HomeSection.RECENT, -1)
        val order = layout.visibleOrdered()
        assertTrue(order.indexOf(HomeSection.RECENT) < order.indexOf(HomeSection.GOALS))
        layout = layout.toggle(HomeSection.NET_WORTH)
        assertTrue(HomeSection.NET_WORTH in layout.visibleOrdered())
    }

    @Test
    fun everythingCanBeRemovedFromHome() {
        val layout = HomeSection.entries.fold(HomeLayout()) { l, s -> l.toggle(s) }
        assertTrue(layout.visibleOrdered().isEmpty())
        assertEquals(HomeSection.entries.size, layout.fullOrder().size)
    }

    @Test
    fun movingPastAnEndChangesNothing() {
        val layout = HomeLayout()
        assertEquals(layout.fullOrder(), layout.move(layout.fullOrder().first(), -1).fullOrder())
        assertEquals(layout.fullOrder(), layout.move(layout.fullOrder().last(), 1).fullOrder())
    }

    @Test
    fun layoutSurvivesSavingAndReading() {
        val layout = HomeLayout()
            .toggle(HomeSection.GOALS).move(HomeSection.MONTH, -2).toggleChart(HomeChart.CATEGORY_PIE).toggleChart(HomeChart.TOP_MERCHANTS)
            .moveAccount(listOf(acc("a"), acc("b"), acc("c")), "c", -2)
        assertEquals(layout, HomeLayout.decode(layout.encode()))
    }

    @Test
    fun unreadableOrMissingSettingsFallBackToTheDefault() {
        assertEquals(HomeLayout(), HomeLayout.decode(null))
        assertEquals(HomeLayout(), HomeLayout.decode("   "))
        assertEquals(HomeLayout(), HomeLayout.decode("garbage"))
        assertEquals(HomeLayout.DEFAULT_CHARTS, HomeLayout.decode("chart=NOPE").charts)
    }

    @Test
    fun aBlockAddedInALaterVersionStillShows() {
        // An old saved order that lacks some blocks must not hide them.
        val old = HomeLayout.decode("order=ACCOUNTS,RECENT;hidden=;chart=BARS;accounts=")
        assertEquals(HomeSection.entries.toSet(), old.visibleOrdered().toSet())
        assertEquals(listOf(HomeSection.ACCOUNTS, HomeSection.RECENT), old.visibleOrdered().take(2))
    }

    @Test
    fun accountsFollowTheUsersOrderAndNewOnesGoLast() {
        val accounts = listOf(acc("a"), acc("b"), acc("c"), acc("d"))
        val layout = HomeLayout().moveAccount(accounts, "c", -2)
        assertEquals(listOf("c", "a", "b", "d"), layout.orderAccounts(accounts).map { it.id })
        // A new account, and one that was deleted, are both handled.
        val changed = accounts.filter { it.id != "a" } + acc("e")
        assertEquals(listOf("c", "b", "d", "e"), layout.orderAccounts(changed).map { it.id })
    }

    @Test
    fun anyNumberOfChartsCanBeOnAtOnceAndNoneIsValid() {
        var layout = HomeLayout()
        HomeChart.entries.forEach { if (!layout.isChartOn(it)) layout = layout.toggleChart(it) }
        assertEquals(HomeChart.entries.toList(), layout.charts)
        layout = HomeChart.entries.fold(layout) { l, c -> l.toggleChart(c) }
        assertTrue(layout.charts.isEmpty())
        assertEquals(layout, HomeLayout.decode(layout.encode()))
    }

    @Test
    fun chartsAlwaysDrawInTheSameOrderWhateverOrderTheyWerePicked() {
        val layout = HomeLayout(charts = emptyList()).toggleChart(HomeChart.WEEKDAY_SPEND).toggleChart(HomeChart.CATEGORY_PIE)
        assertEquals(listOf(HomeChart.CATEGORY_PIE, HomeChart.WEEKDAY_SPEND), layout.charts)
    }

    @Test
    fun aLayoutSavedByTheOldSingleChartVersionStillReads() {
        assertEquals(listOf(HomeChart.CATEGORY_PIE), HomeLayout.decode("order=ACCOUNTS,MONTH;hidden=;chart=CATEGORY_PIE;accounts=").charts)
        assertTrue(HomeLayout.decode("order=ACCOUNTS,MONTH;hidden=;chart=NONE;accounts=").charts.isEmpty())
        // The charts block was added later; it lands right after "This month", not at the bottom.
        val order = HomeLayout.decode("order=ACCOUNTS,MONTH,RECENT;hidden=;chart=BARS;accounts=").visibleOrdered()
        assertEquals(order.indexOf(HomeSection.MONTH) + 1, order.indexOf(HomeSection.CHARTS))
    }

    @Test
    fun draggingOneAccountOntoAnotherSwapsThemAndNothingElse() {
        val accounts = listOf(acc("a"), acc("b"), acc("c"), acc("d"))
        val layout = HomeLayout().swapAccounts(accounts, "a", "c")
        assertEquals(listOf("c", "b", "a", "d"), layout.orderAccounts(accounts).map { it.id })
        assertEquals(layout, layout.swapAccounts(accounts, "a", "a"))
        assertEquals(layout, layout.swapAccounts(accounts, "a", "missing"))
    }

    // ---- the come-back reminder ----

    private val utc = java.time.ZoneId.of("UTC")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 6, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun plan(now: Long, opened: Long?, sent: Set<String> = emptySet(), prefs: NudgePrefs = NudgePrefs()) =
        NudgePlanner.plan(
            NudgeInput(
                now, "INR", emptyList(), emptyList(), 0, null, WeekSummary(0L, 0L, "", 0), null,
                sent, 0, prefs, utc, lastOpenedAtMs = opened,
            ),
        ).filter { it.moment == Moment.COMEBACK }

    @Test
    fun anAppOpenedTodayOrYesterdayGetsNoComeBackNudge() {
        assertTrue(plan(at(10, 14), opened = at(10, 9)).isEmpty())
        assertTrue(plan(at(10, 14), opened = at(9, 20)).isEmpty())
    }

    @Test
    fun twoDaysAwayGetsOneComeBackNudgeAndRepeatingIsBlocked() {
        val first = plan(at(10, 14), opened = at(8, 9)).single()
        assertEquals("home", first.route)
        assertEquals(2, first.count)
        assertTrue(plan(at(10, 15), opened = at(8, 9), sent = setOf(first.key)).isEmpty())
    }

    @Test
    fun theComeBackNudgeWaitsForTheAfternoonAndRespectsTheSwitch() {
        assertTrue(plan(at(10, 9), opened = at(7, 9)).isEmpty())
        assertTrue(plan(at(10, 14), opened = at(7, 9), prefs = NudgePrefs(idle = false)).isEmpty())
        assertTrue(plan(at(10, 14), opened = null).isEmpty())
    }

    @Test
    fun aLongAbsenceSlowsToWeeklyInsteadOfNaggingEveryTwoDays() {
        val first = plan(at(25, 14), opened = at(1, 9)).single()
        assertTrue(first.key.startsWith("comeback:w"))
        // Two days later, same week bucket or not, the key space is weekly, so it cannot be a fresh daily slot.
        val later = plan(at(26, 14), opened = at(1, 9), sent = setOf(first.key))
        assertTrue(later.all { it.key.startsWith("comeback:w") })
    }

    @Test
    fun everyVoiceHasComeBackWords() {
        NudgeVoice.entries.forEach { voice ->
            val copy = com.ledgerflow.app.domain.NudgeCopy.variants(voice, Moment.COMEBACK)
            assertTrue(voice.name, copy.isNotEmpty())
        }
    }

    // ---- language and the story markers ----

    @Test
    fun theVoiceFollowsTheAppLanguage() {
        assertEquals(NudgeVoice.ENGLISH, NudgeVoice.resolve("", "en", "INR"))
        assertEquals(NudgeVoice.HINDI, NudgeVoice.resolve("", "hi", "INR"))
        assertEquals(NudgeVoice.HINGLISH, NudgeVoice.resolve("", "hinglish", "INR"))
        // An explicit stored choice still wins.
        assertEquals(NudgeVoice.PLAIN, NudgeVoice.resolve("PLAIN", "hinglish", "INR"))
    }

    @Test
    fun storyCirclesAreLabelledInTheChosenLanguage() {
        val english = Stories.circleLabel(StoryKind.TIGHT_DAY, NudgeVoice.ENGLISH, "")
        val hinglish = Stories.circleLabel(StoryKind.TIGHT_DAY, NudgeVoice.HINGLISH, "")
        val hindi = Stories.circleLabel(StoryKind.TIGHT_DAY, NudgeVoice.HINDI, "")
        assertEquals("Tight day", english)
        assertEquals("Tight din", hinglish)
        assertTrue(hindi.any { it.code in 0x0900..0x097F })
        assertNotEquals(english, hinglish)
        // A budget or goal circle keeps the name the user gave it.
        assertEquals("Food", Stories.circleLabel(StoryKind.BUDGET, NudgeVoice.HINDI, "Food"))
    }
}
