package com.ledgerflow.app.domain

import java.math.BigDecimal
import java.net.URLEncoder

/** One friend's part of a shared bill. */
data class FriendShare(val name: String, val amountMinor: Long)

object BillSplit {
    const val MAX_FRIENDS = 20

    /** Splits evenly; any leftover paise go one each to the first people. */
    fun equalShares(totalMinor: Long, people: Int): List<Long> {
        if (totalMinor <= 0L || people <= 0) return emptyList()
        val each = totalMinor / people
        val spare = (totalMinor % people).toInt()
        return List(people) { each + if (it < spare) 1L else 0L }
    }

    /** What stops this split from being saved, or null when it adds up. */
    fun problem(totalMinor: Long, myShareMinor: Long, friends: List<FriendShare>): String? = when {
        totalMinor <= 0L -> "Enter the bill amount"
        friends.isEmpty() -> "Add at least one friend"
        friends.size > MAX_FRIENDS -> "A bill can be split with up to 20 friends"
        friends.any { it.name.isBlank() } -> "Every friend needs a name"
        friends.map { it.name.trim().lowercase() }.distinct().size != friends.size -> "Two friends have the same name"
        myShareMinor < 0L || friends.any { it.amountMinor <= 0L } -> "Every share must be more than zero"
        myShareMinor + friends.sumOf { it.amountMinor } != totalMinor -> "The shares do not add up to the bill"
        else -> null
    }
}

/** Builds the standard UPI payment link that payment apps on the phone understand. */
object UpiLink {
    private val upiId = Regex("""^[A-Za-z0-9._\-]{2,256}@[A-Za-z][A-Za-z0-9.\-]{1,63}$""")

    fun isValidId(id: String): Boolean = upiId.matches(id.trim())

    /** Null when the ID or amount cannot be used. UPI deals in rupees only. */
    fun build(payeeId: String, payeeName: String, amountMinor: Long, note: String): String? {
        if (!isValidId(payeeId) || amountMinor <= 0L) return null
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val amount = BigDecimal.valueOf(amountMinor, 2).toPlainString()
        return buildString {
            append("upi://pay?pa=").append(payeeId.trim())
            if (payeeName.isNotBlank()) append("&pn=").append(encode(payeeName.trim().take(50)))
            append("&am=").append(amount).append("&cu=INR")
            if (note.isNotBlank()) append("&tn=").append(encode(note.trim().take(80)))
        }
    }
}
