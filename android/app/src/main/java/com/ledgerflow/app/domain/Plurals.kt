package com.ledgerflow.app.domain

/** "1 item", "2 items". */
fun countOf(count: Int, singular: String, plural: String = "${singular}s"): String =
    "$count ${if (count == 1) singular else plural}"
