package com.arx.appblocker.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.arx.appblocker.data.AuthManager
import com.arx.appblocker.data.BlockedApps
import com.arx.appblocker.data.BlockedScreens
import com.arx.appblocker.ui.BlockingActivity

class BlockerAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        // Never block ourselves
        if (pkg == packageName) return

        // Skip all blocking during the 5-minute unlock window
        if (AuthManager.isUnlocked(this)) return

        val shouldBlock = BlockedApps.contains(this, pkg) ||
            run {
                // Collect all text from the event (window title, content descriptions, etc.)
                val windowTitle = event.text.joinToString(" ") { it ?: "" }
                BlockedScreens.matches(this, pkg, windowTitle)
            }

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
}
