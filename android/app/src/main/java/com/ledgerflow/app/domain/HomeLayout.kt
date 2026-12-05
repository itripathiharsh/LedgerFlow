package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity

/** The blocks of the Home screen the user can show, hide and reorder. The ad banner and the header are fixed. */
enum class HomeSection { STORIES, ACCOUNTS, NET_WORTH, PENDING, COMING_UP, MONTH, CHARTS, BUDGETS, GOALS, RECENT }

/** The charts the user can add to Home. Any number can be on at once; none is a valid choice. */
enum class HomeChart {
    WEEKLY_BARS, CATEGORY_PIE, MONTHLY_TREND, DAILY_SPEND, SAVINGS_LINE, ACCOUNT_SPLIT, TOP_MERCHANTS, WEEKDAY_SPEND,
}

/**
 * How the user arranged Home: which blocks, in what order, which chart, and which account comes first.
 * Pure data with a plain-text form, so it is easy to store and to test. Unknown or new blocks never
 * disappear: anything not listed is added after the listed ones, still visible.
 */
data class HomeLayout(
    val order: List<HomeSection> = DEFAULT_ORDER,
    val hidden: Set<HomeSection> = emptySet(),
    val charts: List<HomeChart> = DEFAULT_CHARTS,
    val accountOrder: List<String> = emptyList(),
) {
    /** Every block in the user's order, including hidden ones (for the customize screen). */
    fun fullOrder(): List<HomeSection> = order.distinct() + HomeSection.entries.filter { it !in order }

    /** The blocks to draw, in order. */
    fun visibleOrdered(): List<HomeSection> = fullOrder().filter { it !in hidden }

    fun isVisible(section: HomeSection) = section !in hidden

    fun toggle(section: HomeSection): HomeLayout =
        copy(order = fullOrder(), hidden = if (section in hidden) hidden - section else hidden + section)

    /** Moves [section] up (-1) or down (+1) among all blocks; at an end it stays. */
    fun move(section: HomeSection, delta: Int): HomeLayout {
        val list = fullOrder().toMutableList()
        val from = list.indexOf(section)
        val to = from + delta
        if (from < 0 || to !in list.indices) return copy(order = list)
        list.removeAt(from)
        list.add(to, section)
        return copy(order = list)
    }

    fun isChartOn(chart: HomeChart) = chart in charts

    /** Switches one chart on or off; the others stay as they are. Charts always draw in the same order. */
    fun toggleChart(chart: HomeChart): HomeLayout {
        val next = if (chart in charts) charts - chart else charts + chart
        return copy(charts = HomeChart.entries.filter { it in next })
    }

    /** The accounts in the user's order; accounts not in the saved order follow, in their usual order. */
    fun orderAccounts(accounts: List<AccountEntity>): List<AccountEntity> {
        if (accountOrder.isEmpty()) return accounts
        val rank = accountOrder.withIndex().associate { it.value to it.index }
        val known = accounts.filter { it.id in rank }.sortedBy { rank.getValue(it.id) }
        return known + accounts.filter { it.id !in rank }
    }

    /** Puts two accounts in each other's places (a drag of one card onto another). */
    fun swapAccounts(accounts: List<AccountEntity>, accountId: String, otherId: String): HomeLayout {
        val ids = orderAccounts(accounts).map { it.id }.toMutableList()
        val a = ids.indexOf(accountId)
        val b = ids.indexOf(otherId)
        if (a < 0 || b < 0 || a == b) return this
        ids[a] = otherId
        ids[b] = accountId
        return copy(accountOrder = ids)
    }

    /** Moves an account up or down in the shown order and returns the layout to save. */
    fun moveAccount(accounts: List<AccountEntity>, accountId: String, delta: Int): HomeLayout {
        val ids = orderAccounts(accounts).map { it.id }.toMutableList()
        val from = ids.indexOf(accountId)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return this
        ids.removeAt(from)
        ids.add(to, accountId)
        return copy(accountOrder = ids)
    }

    fun encode(): String = listOf(
        "order=" + order.joinToString(",") { it.name },
        "hidden=" + hidden.joinToString(",") { it.name },
        "charts=" + charts.joinToString(",") { it.name },
        "accounts=" + accountOrder.joinToString(","),
    ).joinToString(";")

    companion object {
        val DEFAULT_CHARTS = listOf(HomeChart.WEEKLY_BARS)

        val DEFAULT_ORDER = listOf(
            HomeSection.STORIES, HomeSection.ACCOUNTS, HomeSection.NET_WORTH, HomeSection.PENDING,
            HomeSection.COMING_UP, HomeSection.MONTH, HomeSection.CHARTS, HomeSection.BUDGETS, HomeSection.GOALS, HomeSection.RECENT,
        )

        /** Reads what [encode] wrote; anything unreadable falls back to the default layout. */
        fun decode(text: String?): HomeLayout {
            if (text.isNullOrBlank()) return HomeLayout()
            val fields = text.split(';').mapNotNull {
                val cut = it.indexOf('=')
                if (cut <= 0) null else it.substring(0, cut) to it.substring(cut + 1)
            }.toMap()
            fun sections(raw: String?) = raw.orEmpty().split(',').mapNotNull { name ->
                HomeSection.entries.firstOrNull { it.name == name.trim() }
            }
            val saved = sections(fields["order"]).ifEmpty { DEFAULT_ORDER }
            // Charts became a block of their own; for a layout saved before that, they go right after "This month".
            val order = if (HomeSection.CHARTS in saved || HomeSection.MONTH !in saved) saved else
                saved.flatMap { if (it == HomeSection.MONTH) listOf(it, HomeSection.CHARTS) else listOf(it) }
            // An older version stored a single "chart="; keep what the user picked. "charts=" may be empty on purpose.
            val picked = when {
                fields.containsKey("charts") ->
                    fields["charts"].orEmpty().split(',').mapNotNull { n -> HomeChart.entries.firstOrNull { it.name == n.trim() } }
                fields["chart"] == "NONE" -> emptyList()
                fields["chart"] == "BARS" -> listOf(HomeChart.WEEKLY_BARS)
                fields["chart"] == "CATEGORY_PIE" -> listOf(HomeChart.CATEGORY_PIE)
                else -> DEFAULT_CHARTS
            }
            val charts = HomeChart.entries.filter { it in picked }
            return HomeLayout(
                order = order,
                hidden = sections(fields["hidden"]).toSet(),
                charts = charts,
                accountOrder = fields["accounts"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
            )
        }
    }
}
