package com.ledgerflow.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class StoryTone { GOOD, WATCH, BAD, INFO }

enum class StoryKind { LEARNING, MONTH_END, TIGHT_DAY, COMING_UP, BUDGET, GOAL, PACE }

/** A line under a story's figure. Dates and amounts stay raw so the screen can format or hide them. */
data class StoryRow(val label: String, val amountMinor: Long? = null, val date: LocalDate? = null)

data class Story(
    val kind: StoryKind,
    val tone: StoryTone,
    val emoji: String,
    /** The big number, if the story has one. */
    val figureMinor: Long?,
    /** The witty headline. */
    val headline: String,
    /** A plain sentence saying what the figure means; {amount} and {amount2} are filled by the screen. */
    val explanation: String,
    val secondMinor: Long? = null,
    val date: LocalDate? = null,
    val name: String = "",
    val count: Int = 0,
    val rows: List<StoryRow> = emptyList(),
) {
    val id: String get() = if (name.isBlank()) kind.name else "${kind.name}:$name"
}

/** Turns a forecast into a handful of short cards, the most pressing first. */
object Stories {
    private enum class Line {
        LEARNING, MONTH_GOOD, MONTH_THIN, MONTH_SHORT, TIGHT_OK, TIGHT_SHORT, COMING, QUIET,
        BUDGET_FINE, BUDGET_RISK, BUDGET_OVER, GOAL_ON, GOAL_LATE, GOAL_IDLE, PACE_LESS, PACE_MORE,
    }

    private val hinglish = mapOf(
        Line.LEARNING to "Abhi aapko jaan raha hoon 🤓",
        Line.MONTH_GOOD to "Month end sorted lag raha hai 😎",
        Line.MONTH_THIN to "Month end thoda tight hai 😬",
        Line.MONTH_SHORT to "Month se pehle paisa khatam ho sakta hai 🚨",
        Line.TIGHT_OK to "Sabse patla din bhi sambhal jayega 💪",
        Line.TIGHT_SHORT to "Is din wallet haath khade kar dega 🙈",
        Line.COMING to "Aane wale 7 din ka kharcha 👀",
        Line.QUIET to "7 din shaanti. Enjoy 🧘",
        Line.BUDGET_FINE to "Budget abhi line mein hai ✅",
        Line.BUDGET_RISK to "Yeh budget fisalne wala hai 🛝",
        Line.BUDGET_OVER to "Budget ne limit paar kar di 💥",
        Line.GOAL_ON to "Sapna time pe aa raha hai ✨",
        Line.GOAL_LATE to "Goal ko thodi aur khuraak chahiye 🍼",
        Line.GOAL_IDLE to "Goal akela pada hai 🥺",
        Line.PACE_LESS to "Pichhle mahine se kam kharcha. Wah! 👏",
        Line.PACE_MORE to "Kharcha pichhle mahine se tez hai 🏎️",
    )

    private val hindi = mapOf(
        Line.LEARNING to "अभी आपको समझ रहा हूँ 🤓",
        Line.MONTH_GOOD to "महीने का अंत आराम से निकलेगा 😎",
        Line.MONTH_THIN to "महीने के अंत में हाथ थोड़ा तंग रहेगा 😬",
        Line.MONTH_SHORT to "महीना खत्म होने से पहले पैसे खत्म हो सकते हैं 🚨",
        Line.TIGHT_OK to "सबसे तंग दिन भी निकल जाएगा 💪",
        Line.TIGHT_SHORT to "इस दिन बटुआ हाथ खड़े कर देगा 🙈",
        Line.COMING to "अगले 7 दिन का खर्च 👀",
        Line.QUIET to "7 दिन शांति है। मज़े करो 🧘",
        Line.BUDGET_FINE to "बजट अभी काबू में है ✅",
        Line.BUDGET_RISK to "यह बजट फिसलने वाला है 🛝",
        Line.BUDGET_OVER to "बजट सीमा पार कर गया 💥",
        Line.GOAL_ON to "सपना समय पर पूरा होगा ✨",
        Line.GOAL_LATE to "लक्ष्य को थोड़ी और खुराक चाहिए 🍼",
        Line.GOAL_IDLE to "लक्ष्य अकेला पड़ा है 🥺",
        Line.PACE_LESS to "पिछले महीने से कम खर्च। वाह! 👏",
        Line.PACE_MORE to "खर्च पिछले महीने से तेज़ है 🏎️",
    )

    private val english = mapOf(
        Line.LEARNING to "Still getting to know you 🤓",
        Line.MONTH_GOOD to "Month end is looking comfy 😎",
        Line.MONTH_THIN to "Month end could get snug 😬",
        Line.MONTH_SHORT to "The money may run out before the month does 🚨",
        Line.TIGHT_OK to "Even your thinnest day holds up 💪",
        Line.TIGHT_SHORT to "Your wallet taps out on this day 🙈",
        Line.COMING to "Here comes the next 7 days 👀",
        Line.QUIET to "7 quiet days. Enjoy 🧘",
        Line.BUDGET_FINE to "Budget is behaving ✅",
        Line.BUDGET_RISK to "This budget is about to slip 🛝",
        Line.BUDGET_OVER to "This budget has left the building 💥",
        Line.GOAL_ON to "Your goal is on schedule ✨",
        Line.GOAL_LATE to "This goal needs feeding 🍼",
        Line.GOAL_IDLE to "This goal feels forgotten 🥺",
        Line.PACE_LESS to "Spending less than last month. Nice! 👏",
        Line.PACE_MORE to "Spending faster than last month 🏎️",
    )

    private val plain = mapOf(
        Line.LEARNING to "Collecting your history",
        Line.MONTH_GOOD to "Month end looks fine",
        Line.MONTH_THIN to "Month end looks tight",
        Line.MONTH_SHORT to "You may run short before month end",
        Line.TIGHT_OK to "Your lowest day in the next 30 days",
        Line.TIGHT_SHORT to "You may go below zero",
        Line.COMING to "Due in the next 7 days",
        Line.QUIET to "Nothing due this week",
        Line.BUDGET_FINE to "Budget on track",
        Line.BUDGET_RISK to "Budget may be crossed",
        Line.BUDGET_OVER to "Budget crossed",
        Line.GOAL_ON to "Goal on track",
        Line.GOAL_LATE to "Goal behind schedule",
        Line.GOAL_IDLE to "No recent savings for this goal",
        Line.PACE_LESS to "Lower spending than last month",
        Line.PACE_MORE to "Higher spending than last month",
    )

    private val plainHindi = mapOf(
        Line.LEARNING to "आपका रिकॉर्ड जमा हो रहा है",
        Line.MONTH_GOOD to "महीने का अंत ठीक दिख रहा है",
        Line.MONTH_THIN to "महीने के अंत में पैसे कम रहेंगे",
        Line.MONTH_SHORT to "महीने के अंत से पहले पैसे कम पड़ सकते हैं",
        Line.TIGHT_OK to "अगले 30 दिनों में सबसे कम बैलेंस वाला दिन",
        Line.TIGHT_SHORT to "बैलेंस शून्य से नीचे जा सकता है",
        Line.COMING to "अगले 7 दिन में देय",
        Line.QUIET to "इस हफ़्ते कुछ देय नहीं",
        Line.BUDGET_FINE to "बजट सही चल रहा है",
        Line.BUDGET_RISK to "बजट पार हो सकता है",
        Line.BUDGET_OVER to "बजट पार हो गया",
        Line.GOAL_ON to "लक्ष्य समय पर है",
        Line.GOAL_LATE to "लक्ष्य पीछे चल रहा है",
        Line.GOAL_IDLE to "इस लक्ष्य में हाल में बचत नहीं हुई",
        Line.PACE_LESS to "पिछले महीने से कम खर्च",
        Line.PACE_MORE to "पिछले महीने से ज़्यादा खर्च",
    )

    /** The name under a story circle, in the voice of the app language. Budget and goal stories use their own name. */
    fun circleLabel(kind: StoryKind, voice: NudgeVoice, name: String): String = when (kind) {
        StoryKind.BUDGET, StoryKind.GOAL -> name
        else -> when (voice) {
            NudgeVoice.HINGLISH -> mapOf(
                StoryKind.LEARNING to "Seekh rahe", StoryKind.MONTH_END to "Month end", StoryKind.TIGHT_DAY to "Tight din",
                StoryKind.COMING_UP to "Agle 7 din", StoryKind.PACE to "Raftaar",
            )
            NudgeVoice.HINDI, NudgeVoice.PLAIN_HINDI -> mapOf(
                StoryKind.LEARNING to "सीख रहे", StoryKind.MONTH_END to "महीने का अंत", StoryKind.TIGHT_DAY to "तंग दिन",
                StoryKind.COMING_UP to "अगले 7 दिन", StoryKind.PACE to "रफ़्तार",
            )
            else -> mapOf(
                StoryKind.LEARNING to "Learning", StoryKind.MONTH_END to "Month end", StoryKind.TIGHT_DAY to "Tight day",
                StoryKind.COMING_UP to "Next 7 days", StoryKind.PACE to "Pace",
            )
        }.getValue(kind)
    }

    private fun line(voice: NudgeVoice, line: Line): String = when (voice) {
        NudgeVoice.HINGLISH -> hinglish
        NudgeVoice.ENGLISH -> english
        NudgeVoice.HINDI -> hindi
        NudgeVoice.PLAIN -> plain
        NudgeVoice.PLAIN_HINDI -> plainHindi
    }.getValue(line)

    /** Explanations are ordinary app text, so they go through the app's translations. */
    fun build(forecast: Forecast, voice: NudgeVoice, translate: (String) -> String = { it }): List<Story> {
        val stories = mutableListOf<Story>()
        val today = forecast.today
        // Dates without an amount count too: the week is not quiet if something is due in it.
        // Today and the six days after it: seven days.
        val soon = forecast.events.filter { ChronoUnit.DAYS.between(today, it.date) in 0..6 && it.amountMinor <= 0L }
        val soonTotal = soon.sumOf { -it.amountMinor }
        val coming = Story(
            kind = StoryKind.COMING_UP,
            // Only real money due can outweigh what is in hand; an overdrawn start with nothing due is not trouble here.
            tone = if (soonTotal > 0L && soonTotal > forecast.startMinor) StoryTone.BAD else if (soon.isEmpty()) StoryTone.GOOD else StoryTone.INFO,
            emoji = "📅",
            figureMinor = soonTotal.takeIf { it > 0L },
            headline = line(voice, if (soon.isEmpty()) Line.QUIET else Line.COMING),
            explanation = translate(
                if (soon.isEmpty()) "Nothing is due in the next 7 days." else "Due in the next 7 days."
            ),
            rows = soon.take(5).map { StoryRow(it.title, (-it.amountMinor).takeIf { amount -> amount > 0L }, it.date) },
        )

        if (forecast.readiness == Readiness.LEARNING) {
            stories += Story(
                kind = StoryKind.LEARNING, tone = StoryTone.INFO, emoji = "🌱", figureMinor = null,
                headline = line(voice, Line.LEARNING),
                explanation = translate(
                    "A forecast needs about two weeks of records and at least 10 expenses. Keep adding them and it gets sharper."
                ),
                count = forecast.daysOfHistory,
            )
            // Dates are known even without history.
            if (soon.isNotEmpty()) stories += coming
            return stories
        }

        val end = forecast.monthEnd
        val monthOfSpending = forecast.dailySpendMinor * 30
        val shortBeforeEnd = forecast.runsOutOn?.let { !it.isAfter(end.date) } == true
        val endLine = when {
            end.expectedMinor < 0L || shortBeforeEnd -> Line.MONTH_SHORT
            end.expectedMinor < monthOfSpending / 4 || end.lowMinor < 0L -> Line.MONTH_THIN
            else -> Line.MONTH_GOOD
        }
        stories += Story(
            kind = StoryKind.MONTH_END,
            tone = when (endLine) {
                Line.MONTH_SHORT -> StoryTone.BAD
                Line.MONTH_THIN -> StoryTone.WATCH
                else -> StoryTone.GOOD
            },
            emoji = "🔮",
            figureMinor = end.expectedMinor,
            headline = line(voice, endLine),
            explanation = translate("Expected money in hand on the last day of the month, after card dues."),
            date = end.date,
            rows = listOf(
                StoryRow(translate("In hand today"), forecast.startMinor),
                StoryRow(translate("Likely low end"), end.lowMinor),
                StoryRow(translate("Likely high end"), end.highMinor),
                StoryRow(translate("Everyday spending per day"), forecast.dailySpendMinor),
            ),
        )

        val low = forecast.runsOutOn?.takeIf { ChronoUnit.DAYS.between(today, it) <= 60 }
        val lowPoint = forecast.points.firstOrNull { it.date == low } ?: forecast.lowest
        if (low != null || forecast.lowest.date != today) {
            stories += Story(
                kind = StoryKind.TIGHT_DAY,
                tone = if (lowPoint.expectedMinor < 0L) StoryTone.BAD else StoryTone.INFO,
                emoji = if (lowPoint.expectedMinor < 0L) "🚨" else "📉",
                figureMinor = lowPoint.expectedMinor,
                headline = line(voice, if (lowPoint.expectedMinor < 0L) Line.TIGHT_SHORT else Line.TIGHT_OK),
                explanation = translate(
                    if (low != null) "On this day the expected figure first goes below zero."
                    else "The lowest expected figure in the next 30 days."
                ),
                date = lowPoint.date,
                rows = forecast.events.filter { ChronoUnit.DAYS.between(it.date, lowPoint.date) in 0..6 && it.amountMinor < 0L }
                    .take(5).map { StoryRow(it.title, -it.amountMinor, it.date) },
            )
        }
        stories += coming

        // The budget closest to trouble.
        forecast.budgets.maxByOrNull { it.projectedMinor.toDouble() / it.limitMinor.coerceAtLeast(1L) }?.let { budget ->
            val over = budget.spentMinor >= budget.limitMinor
            val risk = !over && budget.projectedMinor > budget.limitMinor
            stories += Story(
                kind = StoryKind.BUDGET,
                tone = if (over) StoryTone.BAD else if (risk) StoryTone.WATCH else StoryTone.GOOD,
                emoji = "🎯",
                figureMinor = budget.projectedMinor,
                headline = line(voice, if (over) Line.BUDGET_OVER else if (risk) Line.BUDGET_RISK else Line.BUDGET_FINE),
                explanation = translate("Expected spending in this budget by month end."),
                secondMinor = budget.limitMinor,
                date = budget.crossesOn,
                name = budget.name,
                rows = listOf(
                    StoryRow(translate("Spent so far"), budget.spentMinor),
                    StoryRow(translate("Limit"), budget.limitMinor),
                ) + listOfNotNull(budget.crossesOn?.let { StoryRow(translate("Limit reached around"), date = it) }),
            )
        }

        forecast.goals.minByOrNull { it.targetDate ?: LocalDate.MAX }?.let { goal ->
            val late = goal.targetDate != null && (goal.reachedOn == null || goal.reachedOn.isAfter(goal.targetDate))
            val idle = goal.reachedOn == null
            stories += Story(
                kind = StoryKind.GOAL,
                tone = if (idle || late) StoryTone.WATCH else StoryTone.GOOD,
                emoji = "🏁",
                figureMinor = goal.remainingMinor,
                headline = line(voice, if (idle) Line.GOAL_IDLE else if (late) Line.GOAL_LATE else Line.GOAL_ON),
                explanation = translate("Still to save for this goal."),
                name = goal.name,
                date = goal.reachedOn,
                rows = listOfNotNull(
                    goal.reachedOn?.let { StoryRow(translate("Full at this pace by"), date = it) },
                    goal.targetDate?.let { StoryRow(translate("Your target date"), date = it) },
                    goal.neededPerMonthMinor?.let { StoryRow(translate("Needed per month"), it) },
                ),
            )
        }

        forecast.spentSameDaysLastMonthMinor?.takeIf { it > 0L && forecast.today.dayOfMonth >= 5 }?.let { before ->
            val now = forecast.spentThisMonthMinor
            if (abs(now - before) * 10 >= before) {
                val less = now < before
                stories += Story(
                    kind = StoryKind.PACE,
                    tone = if (less) StoryTone.GOOD else StoryTone.WATCH,
                    emoji = if (less) "🐢" else "🏎️",
                    figureMinor = abs(now - before),
                    headline = line(voice, if (less) Line.PACE_LESS else Line.PACE_MORE),
                    explanation = translate(
                        if (less) "Less spent than in the same days of last month."
                        else "More spent than in the same days of last month."
                    ),
                    rows = listOf(
                        StoryRow(translate("This month so far"), now),
                        StoryRow(translate("Same days last month"), before),
                    ),
                )
            }
        }
        // Trouble first; otherwise the order above.
        return stories.sortedBy { if (it.tone == StoryTone.BAD) 0 else 1 }
    }
}
