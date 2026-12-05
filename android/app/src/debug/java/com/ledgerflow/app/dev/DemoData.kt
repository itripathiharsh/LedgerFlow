package com.ledgerflow.app.dev

import androidx.room.withTransaction
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.util.Calendar
import java.util.Random

/**
 * Fake data for the Dev build only (this file lives in the debug source set, so a release never contains it).
 * Every row id starts with [PREFIX] and every fake transaction belongs to a fake account, so [remove] takes all of
 * it away again without touching anything the tester typed in.
 */
object DemoData {
    const val available = true
    const val PREFIX = "demo_"

    private const val DAY = 86_400_000L
    private fun rupees(r: Long) = r * 100L

    /** Loads (or reloads) the fake data. Returns how many transactions were created. */
    suspend fun load(db: LedgerDatabase, nowMs: Long = System.currentTimeMillis()): Int {
        remove(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = nowMs)
        val rnd = Random(42)
        var txCount = 0
        val open = rupees(0)

        fun account(
            id: String, name: String, institution: String, type: String, opening: Long,
            currency: String = "INR", lastFour: String = "", limit: Long = 0L, excluded: Boolean = false,
        ) = AccountEntity(
            id = PREFIX + id, name = name, institution = institution, accountType = type, currency = currency,
            balanceMinor = opening, lastFour = lastFour, creditLimitMinor = limit,
            createdAtEpochMs = nowMs - 120 * DAY, updatedAtEpochMs = nowMs - 120 * DAY,
            openingBalanceMinor = opening, excludeFromStats = excluded,
        )

        val hdfc = PREFIX + "hdfc"; val sbi = PREFIX + "sbi"; val cash = PREFIX + "cash"; val card = PREFIX + "card"
        val usd = PREFIX + "usd"
        val accounts = listOf(
            account("hdfc", "HDFC Savings", "HDFC Bank", "SAVINGS", rupees(250_000), lastFour = "4417"),
            account("sbi", "SBI Salary", "State Bank of India", "CHECKING", rupees(60_000), lastFour = "9012"),
            account("cash", "Demo Wallet", "Cash in hand", "CASH", rupees(4_000)),
            account("card", "ICICI Amazon Pay", "ICICI Bank", "CREDIT_CARD", open, lastFour = "4821", limit = rupees(150_000)),
            account("loan", "Car Loan", "HDFC Bank", "LOAN", rupees(-240_000)),
            account("inv", "Zerodha", "Zerodha Broking", "INVESTMENT", rupees(50_000)),
            account("usd", "Wise USD", "Wise", "SAVINGS", 120_000L, currency = "USD"),
            account("old", "Old Joint Fund", "Left out of stats", "SAVINGS", rupees(10_000), excluded = true),
        )

        fun day(offset: Int, hour: Int = 13): Long = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, offset)
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val txs = ArrayList<TransactionEntity>()
        var n = 0
        fun tx(
            type: String, accountId: String, amountMinor: Long, merchant: String, at: Long,
            category: String? = null, currency: String = "INR", labels: String = "", note: String = "",
            transferTo: String? = null, tag: String = "MANUAL", refund: Boolean = false,
            status: String = TransactionEntity.STATUS_CONFIRMED, fingerprint: String = "", appName: String = "",
            linkType: String = "", linkId: String = "",
        ) {
            n++
            val signed = when (type) {
                "EXPENSE" -> -kotlin.math.abs(amountMinor)
                else -> kotlin.math.abs(amountMinor)
            }
            txs += TransactionEntity(
                id = "${PREFIX}tx_$n", accountId = accountId, transferAccountId = transferTo, categoryId = category,
                categoryIdsCsv = category.orEmpty(), txType = type, amountMinor = signed, currency = currency,
                merchant = merchant, note = note, labelsCsv = labels, sourceTag = tag,
                occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
                reviewStatus = status, paymentAppName = appName, notificationFingerprint = fingerprint,
                originalParsedAmountMinor = if (fingerprint.isNotBlank()) signed else null,
                isRefundOrReversal = refund, linkType = linkType, linkId = linkId,
            )
        }

        // Four months of regular life: salary, rent, bills, subscriptions and a transfer to the wallet.
        for (monthsBack in 3 downTo 0) {
            val base = Calendar.getInstance().apply {
                timeInMillis = nowMs; add(Calendar.MONTH, -monthsBack); set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            fun dom(d: Int) = base + (d - 1) * DAY
            fun past(at: Long) = at <= nowMs
            if (past(dom(1))) tx("INCOME", sbi, rupees(65_000), "Acme Corp salary", dom(1), SeedData.CAT_SALARY, labels = "work", tag = "BANK_SYNC")
            if (past(dom(2))) tx("TRANSFER", sbi, rupees(30_000), "To HDFC savings", dom(2), transferTo = hdfc)
            if (past(dom(5))) tx("EXPENSE", hdfc, rupees(18_000), "Rent to landlord", dom(5), SeedData.SUB_RENT, labels = "home")
            if (past(dom(6))) tx("EXPENSE", hdfc, rupees(649), "Netflix", dom(6), SeedData.SUB_STREAMING)
            if (past(dom(7))) tx("EXPENSE", hdfc, rupees(999), "Airtel Broadband", dom(7), SeedData.SUB_INTERNET_MOBILE, labels = "home")
            if (past(dom(9))) tx("EXPENSE", hdfc, rupees(1_600L + rnd.nextInt(600)), "Electricity bill", dom(9), SeedData.SUB_ELECTRICITY, labels = "home")
            if (past(dom(10))) tx("TRANSFER", hdfc, rupees(5_000), "Wallet top-up", dom(10), transferTo = cash)
            if (past(dom(12))) tx("TRANSFER", sbi, rupees(12_000), "Card bill payment", dom(12), transferTo = card)
            if (past(dom(15))) tx("EXPENSE", hdfc, rupees(5_000), "Mutual fund SIP", dom(15), SeedData.SUB_SAVINGS_INVEST, labels = "investing")
            if (past(dom(18))) tx("EXPENSE", hdfc, rupees(8_500), "Car loan EMI", dom(18), SeedData.CAT_EMI_DEBT)
        }

        // Day-to-day spending across the last 100 days.
        val shops = listOf(
            Triple("BigBasket", SeedData.CAT_GROCERIES, 400..2_600), Triple("DMart", SeedData.CAT_GROCERIES, 700..3_200),
            Triple("Swiggy", SeedData.SUB_FOOD_DELIVERY, 180..780), Triple("Zomato", SeedData.SUB_FOOD_DELIVERY, 200..900),
            Triple("Starbucks", SeedData.SUB_COFFEE, 220..640), Triple("Uber", SeedData.SUB_CAB_AUTO, 90..620),
            Triple("Metro card", SeedData.SUB_TRANSIT, 100..500), Triple("HP Petrol Pump", SeedData.SUB_PETROL_DIESEL, 900..2_600),
            Triple("Amazon", SeedData.CAT_SHOPPING, 500..4_200), Triple("Flipkart", SeedData.CAT_SHOPPING, 400..3_500),
            Triple("Apollo Pharmacy", SeedData.SUB_PHARMACY, 150..1_300), Triple("BookMyShow", SeedData.CAT_ENTERTAINMENT, 400..900),
            Triple("Udemy", SeedData.SUB_EDU_ONLINE_COURSES, 449..1_299), Triple("Urban Salon", SeedData.SUB_SALON, 300..1_100),
        )
        for (offset in -100..0) {
            if (rnd.nextInt(100) < 55) {
                val shop = shops[rnd.nextInt(shops.size)]
                val range = shop.third
                val amt = range.first + rnd.nextInt(range.last - range.first + 1)
                val account = when {
                    shop.first in setOf("Amazon", "Flipkart", "Udemy") -> card
                    rnd.nextInt(100) < 18 -> cash
                    else -> hdfc
                }
                val labels = when {
                    shop.first == "Uber" && rnd.nextInt(3) == 0 -> "work"
                    shop.first == "BookMyShow" -> "family"
                    else -> ""
                }
                tx("EXPENSE", account, rupees(amt.toLong()), shop.first, day(offset, 9 + rnd.nextInt(11)), shop.second, labels = labels,
                    tag = if (account == hdfc && rnd.nextInt(3) == 0) "GPAY_AUTO" else "MANUAL")
            }
        }

        // Special cases the screens must handle.
        tx("EXPENSE", hdfc, rupees(349), "Swiggy", day(-1, 20), SeedData.SUB_FOOD_DELIVERY, note = "possible duplicate (1/2)")
        tx("EXPENSE", hdfc, rupees(349), "Swiggy", day(-1, 20) + 4 * 60_000L, SeedData.SUB_FOOD_DELIVERY, note = "possible duplicate (2/2)")
        tx("INCOME", card, rupees(1_299), "Amazon refund", day(-4), SeedData.CAT_REFUNDS, refund = true, note = "returned shoes")
        tx("INCOME", usd, 35_000L, "Upwork payout", day(-12), SeedData.CAT_FREELANCE, currency = "USD", labels = "work")
        tx("EXPENSE", usd, 1_000L, "Notion subscription", day(-8), SeedData.SUB_APPS_CLOUD, currency = "USD")
        tx("EXPENSE", hdfc, rupees(2_400), "IRCTC train tickets", day(-30), SeedData.CAT_TRAVEL, labels = "trip", note = "Goa trip")
        tx("EXPENSE", hdfc, rupees(3_800), "Goa hotel advance", day(-28), SeedData.CAT_TRAVEL, labels = "trip")
        tx("EXPENSE", cash, rupees(1_150), "Birthday gift", day(-15), SeedData.CAT_GIFTS, labels = "family")
        tx("INCOME", hdfc, rupees(3_200), "Interest credited", day(-20), SeedData.SUB_INCOME_DIVIDENDS)
        // Dated in the future: must not count as spent yet.
        tx("EXPENSE", hdfc, rupees(25_000), "Advance rent (future)", day(3), SeedData.SUB_RENT, note = "future-dated, should not count")

        // Goal contribution that is linked to a goal.
        val goalGoa = PREFIX + "goal_goa"
        tx("EXPENSE", hdfc, rupees(2_000), "Goa Trip", day(-6), null, linkType = TransactionEntity.LINK_GOAL, linkId = goalGoa)

        // Waiting for approval: detected from alerts, pasted, typed, one with no account, one refund.
        tx("EXPENSE", hdfc, rupees(540), "Blinkit", day(0, 8), null, tag = "GPAY_AUTO", status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_1", appName = "Google Pay")
        tx("EXPENSE", card, rupees(1_899), "Myntra", day(0, 9), null, tag = "GPAY_AUTO", status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_2", appName = "PhonePe")
        tx("EXPENSE", hdfc, rupees(260), "Chaayos", day(-1, 17), null, tag = "GPAY_AUTO", status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_3", appName = "Paytm")
        tx("EXPENSE", TransactionEntity.UNASSIGNED_ACCOUNT_ID, rupees(799), "Unknown merchant", day(-1, 11), null, tag = "GPAY_AUTO", status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_4", appName = "Google Pay")
        tx("EXPENSE", hdfc, rupees(150), "Tea stall", day(-2, 16), null, status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_5", appName = "Smart Paste")
        tx("INCOME", hdfc, rupees(499), "Swiggy refund", day(-2, 12), null, tag = "GPAY_AUTO", refund = true, status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = "demo_fp_6", appName = "Google Pay")
        tx("EXPENSE", cash, rupees(90), "Auto rickshaw", day(0, 7), SeedData.SUB_CAB_AUTO, status = TransactionEntity.STATUS_PENDING_REVIEW, fingerprint = TransactionEntity.MANUAL_HOLD_PREFIX + "demo_typed_1")

        // Accounts first (their stored balance is the opening one), then every record through the single write path.
        val t = nowMs
        db.withTransaction {
            db.accountDao().upsertAll(accounts)
            // The goal must exist before its contribution is recorded, or the contribution has nothing to count into.
            db.savingsGoalDao().upsertAll(
                listOf(
                    SavingsGoalEntity(goalGoa, "Goa Trip", rupees(40_000), rupees(18_000), "INR", day(120), "flight", "#0284C7", hdfc, "ACTIVE", t, t, unlinkedSavedMinor = rupees(18_000)),
                    SavingsGoalEntity(PREFIX + "goal_emerg", "Emergency Fund", rupees(300_000), rupees(120_000), "INR", day(400), "savings", "#059669", null, "ACTIVE", t, t, unlinkedSavedMinor = rupees(120_000)),
                    SavingsGoalEntity(PREFIX + "goal_laptop", "New Laptop", rupees(80_000), rupees(80_000), "INR", null, "savings", "#7C3AED", null, "REACHED", t, t, unlinkedSavedMinor = rupees(80_000)),
                    SavingsGoalEntity(PREFIX + "goal_gift", "Wedding Gift", rupees(15_000), rupees(2_000), "INR", day(60), "gift", "#DB2777", null, "PAUSED", t, t, unlinkedSavedMinor = rupees(2_000)),
                ),
            )
            txs.forEach { db.recordTransactionAtomic(it) }
            txCount = txs.size
        }

        db.budgetDao().upsertAll(
            listOf(
                BudgetEntity(PREFIX + "b_groc", SeedData.CAT_GROCERIES, "Groceries", rupees(8_000), "INR", "MONTHLY", t, t),
                BudgetEntity(PREFIX + "b_dine", SeedData.CAT_DINING, "Dining out", rupees(2_000), "INR", "MONTHLY", t, t),
                BudgetEntity(PREFIX + "b_trans", SeedData.CAT_TRANSPORT, "Transport", rupees(3_000), "INR", "MONTHLY", t, t),
                BudgetEntity(PREFIX + "b_shop", SeedData.CAT_SHOPPING, "Shopping", rupees(6_000), "INR", "MONTHLY", t, t),
                BudgetEntity(PREFIX + "b_all", null, "Overall monthly", rupees(60_000), "INR", "MONTHLY", t, t),
            ),
        )
        db.plannedPaymentDao().upsertAll(
            listOf(
                PlannedPaymentEntity(PREFIX + "p_rent", hdfc, SeedData.SUB_RENT, "Rent", rupees(18_000), "INR", "EXPENSE", "MONTHLY", day(3), false, t, t, anchorDay = 5),
                PlannedPaymentEntity(PREFIX + "p_nflx", hdfc, SeedData.SUB_STREAMING, "Netflix", rupees(649), "INR", "EXPENSE", "MONTHLY", day(12), true, t, t, anchorDay = 6),
                PlannedPaymentEntity(PREFIX + "p_elec", hdfc, SeedData.SUB_ELECTRICITY, "Electricity (overdue)", rupees(1_800), "INR", "EXPENSE", "MONTHLY", day(-1), false, t, t, anchorDay = 9),
                PlannedPaymentEntity(PREFIX + "p_sip", hdfc, SeedData.SUB_SAVINGS_INVEST, "SIP (missed months)", rupees(5_000), "INR", "EXPENSE", "MONTHLY", day(-100), true, t, t, anchorDay = 15),
                PlannedPaymentEntity(PREFIX + "p_sal", sbi, SeedData.CAT_SALARY, "Salary", rupees(65_000), "INR", "INCOME", "MONTHLY", day(20), false, t, t, anchorDay = 1),
            ),
        )
        db.reminderDao().upsertAll(
            listOf(
                ReminderEntity(PREFIX + "r_card", "ICICI card bill", ReminderEntity.KIND_CARD_DUE, day(2), ReminderEntity.REPEAT_MONTHLY, 12, rupees(12_400), "INR", card, "", 3, null, t, t),
                ReminderEntity(PREFIX + "r_emi", "Car loan EMI", ReminderEntity.KIND_EMI, day(3), ReminderEntity.REPEAT_MONTHLY, 18, rupees(8_500), "INR", hdfc, "", 3, null, t, t),
                ReminderEntity(PREFIX + "r_ins", "Health insurance renewal", ReminderEntity.KIND_INSURANCE, day(25), ReminderEntity.REPEAT_YEARLY, 0, rupees(18_500), "INR", null, "Star Health", 7, null, t, t),
                ReminderEntity(PREFIX + "r_tax", "Advance tax", ReminderEntity.KIND_TAX, day(40), ReminderEntity.REPEAT_QUARTERLY, 0, rupees(22_000), "INR", null, "", 7, null, t, t),
                ReminderEntity(PREFIX + "r_prime", "Amazon Prime", ReminderEntity.KIND_SUBSCRIPTION, day(60), ReminderEntity.REPEAT_YEARLY, 0, rupees(1_499), "INR", null, "", 5, null, t, t),
                ReminderEntity(PREFIX + "r_pass", "Passport renewal", ReminderEntity.KIND_DOCUMENT, day(90), ReminderEntity.REPEAT_NONE, 0, 0L, "INR", null, "Book slot online", 14, null, t, t),
                ReminderEntity(PREFIX + "r_late", "Water bill", ReminderEntity.KIND_BILL, day(-2), ReminderEntity.REPEAT_NONE, 0, rupees(450), "INR", null, "overdue", 3, null, t, t),
                ReminderEntity(PREFIX + "r_done", "Society maintenance", ReminderEntity.KIND_BILL, day(-9), ReminderEntity.REPEAT_NONE, 0, rupees(2_500), "INR", null, "", 3, day(-8), t, t),
            ),
        )
        db.debtDao().upsertAll(
            listOf(
                DebtEntity(PREFIX + "d_rahul", "Rahul Sharma", "LENT", rupees(5_000), rupees(5_000), "INR", null, day(10), "Lent for a trip", "ACTIVE", t, t, unlinkedPaidMinor = 0L, upiId = "rahul@okhdfc"),
                DebtEntity(PREFIX + "d_priya", "Priya Verma", "LENT", rupees(12_000), rupees(4_000), "INR", null, day(-3), "Part paid back", "ACTIVE", t, t, unlinkedPaidMinor = rupees(8_000)),
                DebtEntity(PREFIX + "d_dad", "Dad", "BORROWED", rupees(20_000), rupees(20_000), "INR", null, day(30), "For the deposit", "ACTIVE", t, t, unlinkedPaidMinor = 0L),
                DebtEntity(PREFIX + "d_amit", "Amit", "BORROWED", rupees(3_000), 0L, "INR", null, null, "Settled", "CLOSED", t, t, unlinkedPaidMinor = rupees(3_000)),
            ),
        )
        db.holdingDao().upsertAll(
            listOf(
                HoldingEntity(PREFIX + "h_rel", "RELIANCE", "Reliance Industries", "STOCKS", "NSE", 10.0, rupees(2_450), rupees(2_890), "INR", 120, t, t),
                HoldingEntity(PREFIX + "h_tcs", "TCS", "Tata Consultancy", "STOCKS", "NSE", 5.0, rupees(3_400), rupees(3_310), "INR", -85, t, t),
                HoldingEntity(PREFIX + "h_infy", "INFY", "Infosys", "STOCKS", "NSE", 20.0, rupees(1_380), rupees(1_520), "INR", 45, t, t),
                HoldingEntity(PREFIX + "h_btc", "BTC", "Bitcoin", "CRYPTO", "", 0.015, rupees(5_500_000), rupees(7_200_000), "INR", 210, t, t),
                HoldingEntity(PREFIX + "h_usd", "USDINR", "US Dollar", "FOREX", "", 100.0, 8_250L, 8_420L, "INR", 8, t, t),
            ),
        )
        db.magicRuleDao().upsertAll(
            listOf(
                MagicRuleEntity(PREFIX + "m_swiggy", "swiggy", SeedData.SUB_FOOD_DELIVERY, "", true, t, t),
                MagicRuleEntity(PREFIX + "m_uber", "uber", SeedData.SUB_CAB_AUTO, "work", true, t, t),
                MagicRuleEntity(PREFIX + "m_netflix", "netflix", SeedData.SUB_STREAMING, "", true, t, t),
                MagicRuleEntity(PREFIX + "m_amazon", "amazon", null, "shopping", true, t, t),
            ),
        )
        val weekly = PREFIX + "l_week"; val party = PREFIX + "l_party"; val meds = PREFIX + "l_meds"
        db.shoppingListDao().upsertAll(
            listOf(
                ShoppingListEntity(weekly, "Weekly groceries", SeedData.CAT_GROCERIES, t, t),
                ShoppingListEntity(party, "Birthday party", SeedData.CAT_GIFTS, t, t),
                ShoppingListEntity(meds, "Medicines", SeedData.SUB_PHARMACY, t, t),
            ),
        )
        fun item(id: String, list: String, name: String, price: Long, checked: Boolean = false, label: String = "", value: Double? = null, unit: String = "") =
            ShoppingItemEntity(PREFIX + id, list, name, rupees(price), checked, t, t, quantityLabel = label, quantityValue = value, quantityUnit = unit)
        db.shoppingItemDao().upsertAll(
            listOf(
                item("i1", weekly, "Milk", 120, true, "2 L", 2.0, "L"), item("i2", weekly, "Eggs", 84, false, "12", 12.0, "pcs"),
                item("i3", weekly, "Basmati rice", 450, false, "5 kg", 5.0, "kg"), item("i4", weekly, "Tomatoes", 60, true, "1 kg", 1.0, "kg"),
                item("i5", weekly, "Paneer", 180, false, "250 g", 250.0, "g"),
                item("i6", party, "Cake", 900), item("i7", party, "Balloons", 250, true), item("i8", party, "Return gifts", 1_200),
                item("i9", meds, "Paracetamol", 35, true), item("i10", meds, "Vitamin D", 320),
            ),
        )
        return txCount
    }

    /** Removes every fake row and nothing else. Returns how many accounts were removed. */
    suspend fun remove(db: LedgerDatabase): Int {
        var accounts = 0
        db.withTransaction {
            val sql = db.openHelper.writableDatabase
            fun count(table: String) = sql.query("SELECT COUNT(*) FROM $table WHERE id LIKE '${PREFIX}%'").use { if (it.moveToFirst()) it.getInt(0) else 0 }
            accounts = count("accounts")
            listOf(
                "shopping_items", "shopping_lists", "magic_rules", "holdings", "savings_goals", "debts",
                "reminders", "planned_payments", "budgets", "transactions", "accounts",
            ).forEach { sql.execSQL("DELETE FROM $it WHERE id LIKE '${PREFIX}%'") }
        }
        return accounts
    }
}
