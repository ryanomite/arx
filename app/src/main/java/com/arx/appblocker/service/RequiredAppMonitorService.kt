package com.arx.appblocker.service

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context.CONNECTIVITY_SERVICE
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.arx.appblocker.R
import com.arx.appblocker.data.RequiredApps
import com.arx.appblocker.ui.BlockingActivity

class RequiredAppMonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val consecutiveFailures = mutableMapOf<String, Int>()

    private val poller = object : Runnable {
        override fun run() {
            val requiredPackages = RequiredApps.getAll(this@RequiredAppMonitorService)
            if (requiredPackages.isEmpty()) {
                stopSelf()
                return
            }

            requiredPackages.forEach(::ensureRequiredAppRunning)
            checkAccessibilityServiceHealth()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Arx required VPN app monitor")
                .setContentText("Checks required VPN apps and relaunches them if needed.")
                .setOngoing(true)
                .build()
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(poller)
        handler.postDelayed(poller, CHECK_INTERVAL_MS)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(poller)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun ensureRequiredAppRunning(packageName: String) {
        if (isVpnActive()) {
            overlayShowing.clear()
            return
        }

        // If overlay is already showing for this package, don't interfere
        if (packageName in overlayShowing) return

        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val runningProcesses = activityManager.runningAppProcesses.orEmpty()
        val isRunning = runningProcesses.any { process ->
            process.processName == packageName ||
                process.processName.startsWith("$packageName:") ||
                process.pkgList?.contains(packageName) == true
        } ||
            activityManager.getRunningServices(Int.MAX_VALUE)
                .orEmpty()
                .any { it.service.packageName == packageName }

        if (isRunning) {
            consecutiveFailures.remove(packageName)
            return
        }

        // App is not running — try to start its service directly, then fall back to activity
        var started = tryStartVpnService(packageName)
        if (!started) {
            started = tryStartAppActivity(packageName)
        }

        // Re-check whether the app is actually running now.
        // An activity that just shows an error dialog won't leave a persistent process.
        val runningNow = activityManager.runningAppProcesses.orEmpty().any { process ->
            process.processName == packageName ||
                process.processName.startsWith("$packageName:") ||
                process.pkgList?.contains(packageName) == true
        } ||
            activityManager.getRunningServices(Int.MAX_VALUE)
                .orEmpty()
                .any { it.service.packageName == packageName }

        if (runningNow) {
            consecutiveFailures.remove(packageName)
        } else {
            val failures = (consecutiveFailures[packageName] ?: 0) + 1
            consecutiveFailures[packageName] = failures
            if (failures >= 2) {
                showVpnRestartOverlay(packageName)
            }
        }
    }

    private fun tryStartAppActivity(packageName: String): Boolean {
        return try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (launchIntent != null) {
                startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start activity for $packageName: ${e.message}")
            false
        }
    }

    private fun tryStartVpnService(packageName: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            val packageInfo = packageManager.getPackageInfo(packageName, PackageManager.GET_SERVICES)
            val services = packageInfo.services ?: return false

            for (serviceInfo in services) {
                if (serviceInfo.name.isEmpty()) continue
                try {
                    val intent = Intent().apply {
                        component = ComponentName(packageName, serviceInfo.name)
                    }
                    startForegroundService(intent)
                    Log.i(TAG, "Started service ${serviceInfo.name} for $packageName")
                    return true
                } catch (_: Exception) { }
            }
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query services for $packageName: ${e.message}")
            false
        }
    }

    private fun showVpnRestartOverlay(packageName: String) {
        overlayShowing.add(packageName)
        val intent = Intent(this, BlockingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(BlockingActivity.EXTRA_VPN_RESTART_PACKAGE, packageName)
        }
        startActivity(intent)
    }

    private fun checkAccessibilityServiceHealth() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (isAccessibilityServiceEnabled()) {
            nm.cancel(ACCESSIBILITY_HEALTH_NOTIFICATION_ID)
        } else {
            val openSettings = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pending = PendingIntent.getActivity(
                this, 0, openSettings,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, HEALTH_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Arx Blocking Service Disabled")
                .setContentText("Tap to re-enable the blocking service.")
                .setContentIntent(pending)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(ACCESSIBILITY_HEALTH_NOTIFICATION_ID, notification)
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "$packageName/com.arx.appblocker.service.BlockerAccessibilityService"
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }

    private fun isVpnActive(): Boolean {
        val connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val monitorChannel = NotificationChannel(
            CHANNEL_ID,
            "Required VPN app monitor",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(monitorChannel)

        val healthChannel = NotificationChannel(
            HEALTH_CHANNEL_ID,
            "Service health alerts",
            NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(healthChannel)
    }

    companion object {
        private const val TAG = "ArxMonitor"
        private const val CHANNEL_ID = "required_app_monitor"
        private const val HEALTH_CHANNEL_ID = "service_health"
        private const val NOTIFICATION_ID = 1001
        private const val ACCESSIBILITY_HEALTH_NOTIFICATION_ID = 1002
        private const val CHECK_INTERVAL_MS = 30_000L

        /** Packages whose VPN-restart overlay is currently showing. */
        val overlayShowing = mutableSetOf<String>()
    }
}