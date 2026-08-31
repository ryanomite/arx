package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit
import java.net.HttpURLConnection
import java.net.URL

object FailureTracker {

    private const val PREFS_NAME = "arx_failure"
    private const val KEY_LAST_FAILURE_MS = "last_failure_ms"
    private const val KEY_WEBHOOK_URL = "webhook_url"
    private const val KEY_SUCCESS_WEBHOOK_URL = "success_webhook_url"

    fun getLastFailureTime(context: Context): Long =
        prefs(context).getLong(KEY_LAST_FAILURE_MS, 0L)

    fun getWebhookUrl(context: Context): String =
        prefs(context).getString(KEY_WEBHOOK_URL, "") ?: ""

    fun setWebhookUrl(context: Context, url: String) {
        prefs(context).edit { putString(KEY_WEBHOOK_URL, url) }
    }

    fun getSuccessWebhookUrl(context: Context): String =
        prefs(context).getString(KEY_SUCCESS_WEBHOOK_URL, "") ?: ""

    fun setSuccessWebhookUrl(context: Context, url: String) {
        prefs(context).edit { putString(KEY_SUCCESS_WEBHOOK_URL, url) }
    }

    fun logFailure(context: Context) {
        val now = System.currentTimeMillis()
        prefs(context).edit { putLong(KEY_LAST_FAILURE_MS, now) }
        fireWebhook(getWebhookUrl(context))
    }

    fun logSuccess(context: Context) {
        fireWebhook(getSuccessWebhookUrl(context))
    }

    fun getTimeSinceLastFailure(context: Context): String {
        val lastMs = getLastFailureTime(context)
        if (lastMs == 0L) return "No failures logged yet"

        val elapsed = System.currentTimeMillis() - lastMs
        val totalHours = elapsed / (1000L * 60 * 60)
        val days = totalHours / 24
        val hours = (totalHours % 24).toInt()

        return when {
            days > 0 -> "$days day${if (days != 1L) "s" else ""}, $hours hour${if (hours != 1) "s" else ""}"
            hours > 0 -> "$hours hour${if (hours != 1) "s" else ""}"
            else -> "Less than 1 hour"
        }
    }

    private fun fireWebhook(url: String) {
        if (url.isBlank()) return
        Thread {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.connect()
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
                // Fire-and-forget; webhook failure is non-critical
            }
        }.start()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
