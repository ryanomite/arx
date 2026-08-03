package com.arx.appblocker.service

import android.accessibilityservice.AccessibilityService
import android.content.Context.CONNECTIVITY_SERVICE
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.view.accessibility.AccessibilityEvent
import com.arx.appblocker.data.AuthManager
import com.arx.appblocker.data.BlockedApps
import com.arx.appblocker.data.BlockedScreens
import com.arx.appblocker.data.WhitelistedApps
import com.arx.appblocker.ui.BlockingActivity

class BlockerAccessibilityService : AccessibilityService() {

    private val vpnHandler = Handler(Looper.getMainLooper())
    private var vpnOverlayView: View? = null

    private val vpnCheckRunnable = object : Runnable {
        override fun run() {
            checkVpn()
            vpnHandler.postDelayed(this, VPN_CHECK_INTERVAL_MS)
        }
    }

    // ── lifecycle ──────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        super.onServiceConnected()
        vpnHandler.postDelayed(vpnCheckRunnable, VPN_CHECK_INTERVAL_MS)
    }

    override fun onDestroy() {
        vpnHandler.removeCallbacks(vpnCheckRunnable)
        removeOverlay()
        super.onDestroy()
    }

    // ── accessibility events (app blocking) ────────────────────────────────

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg == packageName) return
        if (AuthManager.isUnlocked(this)) return
        if (WhitelistedApps.contains(this, pkg)) return

        val windowTitle = event.text.joinToString(" ") { it ?: "" }
        val className = event.className?.toString() ?: ""

        val shouldBlock = BlockedApps.contains(this, pkg) ||
            BlockedScreens.matches(this, pkg, windowTitle, className)

        if (shouldBlock) {
            val intent = Intent(this, BlockingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(BlockingActivity.EXTRA_BLOCKED_PACKAGE, pkg)
            }
            startActivity(intent)
        }
    }

    override fun onInterrupt() = Unit

    // ── VPN monitoring ─────────────────────────────────────────────────────

    private fun checkVpn() {
        if (isVpnActive()) {
            removeOverlay()
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
            vpnHandler.postDelayed({ showOverlay() }, HOME_DELAY_MS)
        }
    }

    private fun isVpnActive(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    // ── overlay ────────────────────────────────────────────────────────────

    private fun showOverlay() {
        if (vpnOverlayView != null) return

        val container = FrameLayout(this).apply {
            setBackgroundColor(0xCC000000.toInt())
            addView(LinearLayout(this@BlockerAccessibilityService).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(64, 64, 64, 64)
                addView(TextView(this@BlockerAccessibilityService).apply {
                    text = "\u26A0\uFE0F"
                    textSize = 64f
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@BlockerAccessibilityService).apply {
                    text = "VPN is not connected.\nYour device is not protected."
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    setPadding(0, 32, 0, 0)
                })
                addView(TextView(this@BlockerAccessibilityService).apply {
                    text = "Restart your VPN from Quick Settings."
                    textSize = 14f
                    setTextColor(0xFFAAAAAA.toInt())
                    gravity = Gravity.CENTER
                    setPadding(0, 24, 0, 0)
                })
            })
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        wm.addView(container, params)
        vpnOverlayView = container
        Log.i(TAG, "VPN overlay shown")
    }

    private fun removeOverlay() {
        val view = vpnOverlayView ?: return
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            wm.removeView(view)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to remove VPN overlay: ${e.message}")
        }
        vpnOverlayView = null
    }

    companion object {
        private const val TAG = "ArxAccessibility"
        private const val VPN_CHECK_INTERVAL_MS = 10_000L
        private const val HOME_DELAY_MS = 300L
    }
}
