package com.arx.appblocker.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.arx.appblocker.R

/**
 * Full-screen activity shown on top of a blocked app.
 * The only action is to go home.
 */
class BlockingActivity : Activity() {

    companion object {
        const val EXTRA_BLOCKED_PACKAGE = "blocked_package"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blocking)

        val pkg = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE) ?: ""
        findViewById<TextView>(R.id.tv_blocked_message).text =
            getString(R.string.blocked_message, pkg)

        findViewById<Button>(R.id.btn_go_home).setOnClickListener {
            goHome()
        }
    }

    override fun onBackPressed() {
        goHome()
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        finish()
    }

    // Re-show ourselves if the user somehow navigates back to the blocked app
    override fun onResume() {
        super.onResume()
        // The accessibility service will re-trigger if they go back to the blocked app,
        // so no extra work needed here.
    }
}
