package com.ledgerflow.app.domain

private val emailShape = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

/** One rule for "is this an email address", shared by the sign-in forms and the view model. */
fun isValidEmail(raw: String): Boolean = emailShape.matches(raw.trim())
