package com.ledgerflow.app.ui

/** Android text sizes are floats; this keeps that conversion in the UI layer, away from the money code. */
fun textSizeOf(sp: Int): Float = sp.toFloat()
