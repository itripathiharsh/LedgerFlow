package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity

/** The blocks of the Home screen the user can show, hide and reorder. The ad banner and the header are fixed. */
enum class HomeSection { STORIES, ACCOUNTS, NET_WORTH, PENDING, COMING_UP, MONTH, BUDGETS, GOALS, RECENT }

/** What the "This month" block draws below its three figures. */
enum class HomeChart { BARS, CATEGORY_PIE, NONE }

/**
 * How the user arranged Home: which blocks, in what order, which chart, and which account comes first.
 * Pure data with a plain-text form, so it is easy to store and to test. Unknown or new blocks never
 * disappear: anything not listed is added after the listed ones, still visible.
 */
data class HomeLayout(
    val order: List<HomeSection> = DEFAULT_ORDER,
    val hidden: Set<HomeSection> = emptySet(),
    val chart: HomeChart = HomeChart.BARS,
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

    fun withChart(value: HomeChart) = copy(chart = value)

    /** The accounts in the user's order; accounts not in the saved order follow, in their usual order. */
    fun orderAccounts(accounts: List<AccountEntity>): List<AccountEntity> {
        if (accountOrder.isEmpty()) return accounts
        val rank = accountOrder.withIndex().associate { it.value to it.index }
        val known = accounts.filter { it.id in rank }.sortedBy { rank.getValue(it.id) }
        return known + accounts.filter { it.id !in rank }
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
        "chart=" + chart.name,
        "accounts=" + accountOrder.joinToString(","),
    ).joinToString(";")

    companion object {
        val DEFAULT_ORDER = listOf(
            HomeSection.STORIES, HomeSection.ACCOUNTS, HomeSection.NET_WORTH, HomeSection.PENDING,
            HomeSection.COMING_UP, HomeSection.MONTH, HomeSection.BUDGETS, HomeSection.GOALS, HomeSection.RECENT,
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
            val order = sections(fields["order"]).ifEmpty { DEFAULT_ORDER }
            return HomeLayout(
                order = order,
                hidden = sections(fields["hidden"]).toSet(),
                chart = HomeChart.entries.firstOrNull { it.name == fields["chart"] } ?: HomeChart.BARS,
                accountOrder = fields["accounts"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
            )
        }
    }
}
