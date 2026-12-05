package com.ledgerflow.app.util

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/** The payment intent for a UPI link, and a check that some app on the phone can handle it. */
object UpiIntents {
    fun payIntent(link: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))

    /**
     * A chooser never fails when nothing can handle the link (the system just shows an empty sheet), so
     * ask the package manager first. The manifest declares a `<queries>` entry for the `upi` scheme so
     * this sees the payment apps on Android 11+.
     */
    fun hasHandler(pm: PackageManager, intent: Intent): Boolean = runCatching {
        val found = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        found.isNotEmpty()
    }.getOrDefault(false)
}
