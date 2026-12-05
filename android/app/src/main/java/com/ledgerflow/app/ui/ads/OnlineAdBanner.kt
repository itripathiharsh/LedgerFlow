package com.ledgerflow.app.ui.ads

import com.ledgerflow.app.i18n.tr
import com.google.android.ump.UserMessagingPlatform
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.ads.mediation.admob.AdMobAdapter
import android.os.Bundle
import android.content.ContextWrapper
import android.app.Activity
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.ledgerflow.app.BuildConfig
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.util.NetworkMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object AdMobGate {
    private const val SAMPLE_TEST_PREFIX = "ca-app-pub-3940256099942544"
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false

    // Once the user has declined, the consent check is not repeated on every Home visit this session.
    @Volatile
    private var consentDeclined = false

    fun isConfiguredAdUnit(): Boolean {
        // Ads are a test-build experiment only. A release (the app people install) never shows or even starts ads,
        // whatever unit id is configured. Turning them on for release is a deliberate code change, not a setting.
        if (!BuildConfig.DEBUG) return false
        return BuildConfig.ADMOB_BANNER_UNIT_ID.trim().isNotBlank()
    }

    /** Shows the consent form where the law requires one. Returns whether ads may be requested. */
    private suspend fun gatherConsent(context: Context): Boolean {
        val activity = context.findActivity() ?: return false
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val information = UserMessagingPlatform.getConsentInformation(activity)
                fun finish() {
                    if (cont.isActive) cont.resume(information.canRequestAds())
                }
                information.requestConsentInfoUpdate(
                    activity,
                    ConsentRequestParameters.Builder().build(),
                    { UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { finish() } },
                    { finish() },
                )
            }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /** Whether the user must be offered a way to change the ad consent they gave. */
    fun offersPrivacyChoices(context: Context): Boolean =
        isConfiguredAdUnit() &&
            UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyChoices(context: Context) {
        consentDeclined = false
        context.findActivity()?.let { UserMessagingPlatform.showPrivacyOptionsForm(it) { _ -> } }
    }

    /** Ads are never personalised. */
    fun adRequest(): AdRequest = AdRequest.Builder()
        .addNetworkExtrasBundle(AdMobAdapter::class.java, Bundle().apply { putString("npa", "1") })
        .build()

    suspend fun ensureInitializedWhenOnline(context: Context): Boolean {
        if (!NetworkMonitor.isOnline(context)) return false
        if (initialized) return true
        if (consentDeclined) return false
        // Under the lock, so two Home screens cannot ask (or show the consent form) at the same time.
        return initMutex.withLock {
            if (!NetworkMonitor.isOnline(context)) return@withLock false
            if (initialized) return@withLock true
            if (consentDeclined) return@withLock false
            if (!gatherConsent(context)) {
                if (context.findActivity() != null) consentDeclined = true
                return@withLock false
            }
            withContext(Dispatchers.Main) {
                val completed = withTimeoutOrNull(8_000L) {
                    suspendCancellableCoroutine { cont ->
                        try {
                            MobileAds.initialize(context.applicationContext) {
                                if (cont.isActive) cont.resume(true)
                            }
                        } catch (_: Throwable) {
                            if (cont.isActive) cont.resume(false)
                        }
                    }
                } ?: false
                if (completed) initialized = true
                completed
            }
        }
    }
}

/**
 * Minimal, non-intrusive Google AdMob banner:
 *  - Strictly checks internet connectivity before initializing or requesting an ad.
 *  - Renders zero UI footprint when offline or when no ad fills, keeping core UX clean & unbroken.
 */
@Composable
fun OnlineOnlyAdBanner(
    modifier: Modifier = Modifier,
) {
    if (!AdMobGate.isConfiguredAdUnit()) {
        return
    }
    val context = LocalContext.current
    var isOnline by remember { mutableStateOf(false) }
    var sdkReady by remember { mutableStateOf(false) }
    var adLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        NetworkMonitor.observeOnline(context).collect { online ->
            isOnline = online
            if (online && !sdkReady) {
                sdkReady = AdMobGate.ensureInitializedWhenOnline(context)
            }
            if (!online) {
                adLoaded = false
            }
        }
    }

    if (!isOnline || !sdkReady) {
        return
    }

    val adView = remember(context) {
        runCatching {
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        adLoaded = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        adLoaded = false
                    }
                }
                loadAd(AdMobGate.adRequest())
            }
        }.getOrNull()
    } ?: return

    DisposableEffect(adView) {
        onDispose {
            adLoaded = false
            runCatching { adView.destroy() }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (adLoaded) SurfaceCard else Color.Transparent,
        border = if (adLoaded) BorderStroke(1.dp, BorderSubtle) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (adLoaded) Modifier.padding(vertical = 6.dp, horizontal = 12.dp) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (adLoaded) {
                Text(
                    text = tr("Sponsored"),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = MutedSlate,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            AndroidView(
                factory = { adView },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
