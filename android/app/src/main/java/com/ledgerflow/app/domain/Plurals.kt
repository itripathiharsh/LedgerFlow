package com.ledgerflow.app.domain

import com.ledgerflow.app.i18n.tr
/** "1 item", "2 items". */
fun countOf(count: Int, singular: String, plural: String = "${singular}s"): String =
    "$count ${tr(if (count == 1) singular else plural)}"
