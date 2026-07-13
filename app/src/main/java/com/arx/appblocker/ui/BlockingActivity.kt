package com.arx.appblocker.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.arx.appblocker.R
import com.arx.appblocker.service.RequiredAppMonitorService

/**
 * Full-screen overlay shown on top of a blocked app, or as a VPN restart reminder.
 */
class BlockingActivity : Activity() {

    companion object {
        const val EXTRA_BLOCKED_PACKAGE = "blocked_package"
        const val EXTRA_VPN_RESTART_PACKAGE = "vpn_restart_package"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blocking)

        val vpnPkg = intent.getStringExtra(EXTRA_VPN_RESTART_PACKAGE)
        if (vpnPkg != null) {
            // VPN restart mode: dismissible overlay
            findViewById<TextView>(R.id.tv_blocked_message).text =
                getString(R.string.vpn_restart_message, vpnPkg)
            findViewById<Button>(R.id.btn_go_home).apply {
                text = "Dismiss"
               setOnClickListener {
                   RequiredAppMonitorService.overlayShowing.remove(vpnPkg)
                   finish()
               }
            }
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

    override fun onBackPressed() {
        val vpnPkg = intent.getStringExtra(EXTRA_VPN_RESTART_PACKAGE)
        if (vpnPkg != null) {
            RequiredAppMonitorService.overlayShowing.remove(vpnPkg)
            finish()
        } else {
            goHome()
        }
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
