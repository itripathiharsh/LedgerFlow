package com.ledgerflow.app.support

import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

/** Where people write to about bugs, ideas and questions. The website shows the same address. */
const val SUPPORT_EMAIL = "harsh.tripathi.cs@gmail.com"

/** What a support email is about. [subject] goes after the app name in the subject line. */
enum class SupportTopic(val subject: String) {
    BUG("Bug report"),
    FEATURE("Feature idea"),
    QUESTION("Question"),
}

/**
 * The address, subject and body of a support email. Only the app version and the phone model
 * are added: nothing from the user's records goes into it.
 */
internal fun supportMailUri(
    topic: SupportTopic,
    versionName: String,
    versionCode: Long,
    androidRelease: String,
    device: String,
    bodyIntro: String,
): String {
    val subject = "PennyMere: ${topic.subject}"
    val body = buildString {
        append(bodyIntro)
        append("\n\n\n---\n")
        append("App: PennyMere $versionName ($versionCode)\n")
        append("Android: $androidRelease\n")
        append("Phone: $device\n")
    }
    return "mailto:$SUPPORT_EMAIL?subject=${encode(subject)}&body=${encode(body)}"
}

/** Percent-encodes for a mailto link; spaces become %20, as mail apps expect, not "+". */
private fun encode(text: String): String =
    URLEncoder.encode(text, Charsets.UTF_8.name()).replace("+", "%20")

/** Opens the user's email app on a new support email. */
fun supportMailIntent(uri: String): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse(uri))
