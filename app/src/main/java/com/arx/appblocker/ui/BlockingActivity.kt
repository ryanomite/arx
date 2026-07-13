package com.arx.appblocker.ui

import android.app.Activity
import android.content.Context.CONNECTIVITY_SERVICE
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.arx.appblocker.R
import com.arx.appblocker.service.RequiredAppMonitorService

/**
 * Full-screen overlay shown on top of a blocked app, or as a VPN restart reminder.
 */
class BlockingActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var vpnCheckRunnable: Runnable? = null

    companion object {
        const val EXTRA_BLOCKED_PACKAGE = "blocked_package"
        const val EXTRA_VPN_RESTART_PACKAGE = "vpn_restart_package"
        private const val VPN_CHECK_INTERVAL_MS = 10_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blocking)

        val vpnPkg = intent.getStringExtra(EXTRA_VPN_RESTART_PACKAGE)
        if (vpnPkg != null) {
            // VPN restart mode: non-dismissable overlay
            findViewById<TextView>(R.id.tv_blocked_message).text =
                getString(R.string.vpn_restart_message, vpnPkg)
            findViewById<Button>(R.id.btn_go_home).visibility = View.GONE

            // Poll for VPN active state, auto-dismiss when VPN starts
            vpnCheckRunnable = object : Runnable {
                override fun run() {
                    if (isVpnActive()) {
                        RequiredAppMonitorService.overlayShowing.clear()
                        finish()
                    } else {
                        handler.postDelayed(this, VPN_CHECK_INTERVAL_MS)
                    }
                }
            }
            handler.postDelayed(vpnCheckRunnable!!, VPN_CHECK_INTERVAL_MS)
        } else {
            // Normal blocking mode
            val pkg = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE) ?: ""
            findViewById<TextView>(R.id.tv_blocked_message).text =
                getString(R.string.blocked_message, pkg)
            findViewById<Button>(R.id.btn_go_home).setOnClickListener {
                goHome()
            }
        }
    }

    override fun onDestroy() {
        vpnCheckRunnable?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    override fun onBackPressed() {
        val vpnPkg = intent.getStringExtra(EXTRA_VPN_RESTART_PACKAGE)
        if (vpnPkg != null) {
            // VPN mode: non-dismissable, do nothing
        } else {
            goHome()
        }
    }

    private fun isVpnActive(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        finish()
    }
}
