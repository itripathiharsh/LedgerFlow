package com.ledgerflow.app.domain

import com.ledgerflow.app.i18n.tr
/** "1 item", "2 items". */
fun countOf(count: Int, singular: String, plural: String = "${singular}s"): String =
    "$count ${tr(if (count == 1) singular else plural)}"

// Sentences whose English changes with the number ("1 try", "2 tries"); each form has its own translation.
fun pinTriesLeftText(tries: Int): String =
    if (tries == 1) tr("Incorrect PIN. 1 try left before a delay.") else tr("Incorrect PIN. %s tries left before a delay.", tries)

fun lockoutWaitText(seconds: Long): String =
    if (seconds == 1L) tr("Too many wrong PINs. Try again in 1 second.") else tr("Too many wrong PINs. Try again in %s seconds.", seconds)

fun entriesFoundText(count: Int): String =
    if (count == 1) tr("1 entry found") else tr("%d entries found", count)

fun importEntriesText(count: Int): String =
    if (count == 1) tr("Import 1 entry") else tr("Import %d entries", count)

fun lastWeeksSpendingText(weeks: Int, activeDays: Int): String =
    if (weeks == 1) tr("Last week • %s with spending", countOf(activeDays, "day"))
    else tr("Last %s weeks • %s with spending", weeks, countOf(activeDays, "day"))
