package com.arx.appblocker.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.arx.appblocker.data.RequiredApps

/**
 * On boot (or app update), check whether the Accessibility Service is still enabled.
 * If not, bring the user back to the main activity so they re-enable it.
 */
class BootReceiver : BroadcastReceiver() {

    private val handledActions = setOf(
        Intent.ACTION_BOOT_COMPLETED,
        "android.intent.action.QUICKBOOT_POWERON",
        Intent.ACTION_MY_PACKAGE_REPLACED
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in handledActions) return
        if (!isAccessibilityServiceEnabled(context)) {
            val launch = context.packageManager
                .getLaunchIntentForPackage(context.packageName)
                ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            launch?.let { context.startActivity(it) }
        }
        if (RequiredApps.getAll(context).isNotEmpty()) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RequiredAppMonitorService::class.java)
            )
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = "${context.packageName}/" +
                "com.arx.appblocker.service.BlockerAccessibilityService"
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }
}
