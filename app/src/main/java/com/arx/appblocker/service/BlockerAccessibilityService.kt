package com.arx.appblocker.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.arx.appblocker.data.BlockedApps
import com.arx.appblocker.ui.BlockingActivity

class BlockerAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        // Never block ourselves
        if (pkg == packageName) return

        if (BlockedApps.contains(this, pkg)) {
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
}
