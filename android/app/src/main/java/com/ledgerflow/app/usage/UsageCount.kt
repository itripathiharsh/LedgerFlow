package com.ledgerflow.app.usage

import android.content.Context
import android.os.Build
import com.ledgerflow.app.BuildConfig
import com.ledgerflow.app.i18n.I18n
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Counts how many installs open the app each day, so the developer knows whether people use it.
 *
 * At most once a day, when the app is opened, it sends a random id made on this phone (not linked to
 * any account, name, email or record), the app version, the app language and the Android version.
 * Nothing about money or records is ever sent. On by default; Settings > Privacy and security turns
 * it off, which also forgets the id. Dev builds never send it.
 */
object UsageCount {
    private const val FILE = "pennymere_usage_count"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ID = "install_id"
    private const val KEY_LAST_DAY = "last_sent_day"
    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        val edit = prefs(context).edit().putBoolean(KEY_ENABLED, enabled)
        // Turning it off forgets the id, so turning it back on later counts as a new install.
        if (!enabled) edit.remove(KEY_ID).remove(KEY_LAST_DAY)
        edit.apply()
    }

    /** True when a count should be sent today: switched on, a real build, and not yet sent today. */
    internal fun shouldSend(enabled: Boolean, devBuild: Boolean, hasServer: Boolean, lastSentDay: String?, today: String): Boolean =
        enabled && !devBuild && hasServer && lastSentDay != today

    /** The JSON body for `record_app_open`. Only these five values ever leave the phone. */
    internal fun body(installId: String, versionCode: Long, versionName: String, lang: String, sdk: Int): String =
        buildJsonObject {
            put("p_install_id", installId)
            put("p_version_code", versionCode)
            put("p_version_name", versionName.take(20))
            put("p_lang", lang.take(12))
            put("p_sdk", sdk)
        }.toString()

    /** Sends today's count if it is due. Safe to call on every app open; failures are retried next open. */
    suspend fun sendIfDue(context: Context) = withContext(Dispatchers.IO) {
        val p = prefs(context)
        val today = LocalDate.now(zone).toString()
        val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
        val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
        if (!shouldSend(isEnabled(context), BuildConfig.DEV_BUILD, baseUrl.isNotEmpty() && key.isNotEmpty(), p.getString(KEY_LAST_DAY, null), today)) {
            return@withContext
        }
        val id = p.getString(KEY_ID, null) ?: UUID.randomUUID().toString().also { p.edit().putString(KEY_ID, it).apply() }
        val info = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionCode = info?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
        } ?: return@withContext
        val versionName = info.versionName.orEmpty()
        val request = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/record_app_open")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .post(body(id, versionCode, versionName, I18n.voiceLanguage, Build.VERSION.SDK_INT).toRequestBody("application/json".toMediaType()))
            .build()
        val sent = runCatching { client.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
        if (sent) p.edit().putString(KEY_LAST_DAY, today).apply()
    }
}
