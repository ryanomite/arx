package com.arx.appblocker.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.arx.appblocker.admin.BlockerDeviceAdminReceiver
import com.arx.appblocker.data.AuthManager
import com.arx.appblocker.data.BlockedApps
import com.arx.appblocker.data.BlockedScreens
import com.arx.appblocker.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockedAppsAdapter
    private lateinit var screensAdapter: BlockedScreensAdapter

    private val deviceAdminComponent by lazy {
        ComponentName(this, BlockerDeviceAdminReceiver::class.java)
    }
    private val dpm by lazy {
        getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }

    // Countdown ticker — updates unlock banner every second
    private val handler = Handler(Looper.getMainLooper())
    private val countdownTick = object : Runnable {
        override fun run() {
            updateUnlockSection()
            if (AuthManager.isUnlocked(this@MainActivity) || AuthManager.isUnlockPending(this@MainActivity)) {
                handler.postDelayed(this, 1_000)
            }
        }
    }

    // ── lifecycle ──────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = BlockedAppsAdapter(BlockedApps.getAll(this).toMutableList())
        binding.rvBlockedApps.layoutManager = LinearLayoutManager(this)
        binding.rvBlockedApps.adapter = adapter

        screensAdapter = BlockedScreensAdapter(BlockedScreens.getAll(this).toMutableList())
        binding.rvBlockedScreens.layoutManager = LinearLayoutManager(this)
        binding.rvBlockedScreens.adapter = screensAdapter

        binding.btnAddApp.setOnClickListener { showAppPicker() }
        binding.btnAddScreen.setOnClickListener { showScreenPicker() }
        binding.btnEnableAdmin.setOnClickListener { requestDeviceAdmin() }
        binding.btnEnableAccessibility.setOnClickListener { openAccessibilitySettings() }
        binding.btnSetPassword.setOnClickListener { showSetPasswordDialog() }
        binding.btnUnlock.setOnClickListener { showUnlockDialog() }
        binding.btnLockNow.setOnClickListener { lockNow() }
    }

    override fun onResume() {
        super.onResume()
        updateStatusBanners()
        adapter.updateList(BlockedApps.getAll(this).toMutableList())
        screensAdapter.updateList(BlockedScreens.getAll(this))
        updateUnlockSection()
        if (AuthManager.isUnlocked(this) || AuthManager.isUnlockPending(this)) {
            handler.postDelayed(countdownTick, 1_000)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(countdownTick)
    }

    // ── status banners ─────────────────────────────────────────────────────────

    private fun updateStatusBanners() {
        val adminActive = dpm.isAdminActive(deviceAdminComponent)
        val accessibilityActive = isAccessibilityServiceEnabled()

        binding.bannerAdmin.text = if (adminActive)
            "✓ Device Admin: active (uninstall protected)"
        else
            "⚠ Device Admin: NOT active — tap to enable"

        binding.bannerAccessibility.text = if (accessibilityActive)
            "✓ Blocking service: running"
        else
            "⚠ Blocking service: NOT running — tap to enable"
    }

    // ── unlock section ─────────────────────────────────────────────────────────

    private fun updateUnlockSection() {
        val hasPassword = AuthManager.hasPassword(this)
        val unlocked = AuthManager.isUnlocked(this)
        val unlockPending = AuthManager.isUnlockPending(this)

        binding.btnSetPassword.text = if (hasPassword) "Change Password" else "Set Password"
        // "Change Password" is only shown while unlocked (guards against casual change)
        binding.btnSetPassword.visibility = if (!hasPassword || unlocked) View.VISIBLE else View.GONE
        binding.btnUnlock.visibility = if (hasPassword && !unlocked && !unlockPending) View.VISIBLE else View.GONE
        binding.btnLockNow.visibility = if (unlocked || unlockPending) View.VISIBLE else View.GONE

        if (unlocked) {
            binding.bannerUnlock.visibility = View.VISIBLE
            binding.bannerUnlock.text = "🔓 UNLOCKED — editing allowed until app or phone restart"
            adapter.setRemoveCallback { pkg ->
                BlockedApps.remove(this, pkg)
                adapter.updateList(BlockedApps.getAll(this).toMutableList())
            }
            screensAdapter.setRemoveCallback { rule ->
                BlockedScreens.remove(this, rule)
                screensAdapter.updateList(BlockedScreens.getAll(this))
            }
        } else if (unlockPending) {
            val sec = (AuthManager.remainingWaitMs(this) / 1_000).toInt()
            binding.bannerUnlock.visibility = View.VISIBLE
            binding.bannerUnlock.text =
                "⏳ WAITING — unlock in %d:%02d".format(sec / 60, sec % 60)
            adapter.setRemoveCallback(null)
            screensAdapter.setRemoveCallback(null)
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            screensAdapter.updateList(BlockedScreens.getAll(this))
        } else {
            binding.bannerUnlock.visibility = View.GONE
            adapter.setRemoveCallback(null)
            screensAdapter.setRemoveCallback(null)
            // refresh in case status just changed
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            screensAdapter.updateList(BlockedScreens.getAll(this))
        }
    }

    private fun lockNow() {
        AuthManager.lock(this)
        updateUnlockSection()
        Toast.makeText(this, "Locked", Toast.LENGTH_SHORT).show()
    }

    // ── password dialogs ───────────────────────────────────────────────────────

    private fun showSetPasswordDialog() {
        val et = buildPasswordEditText()
        var firstKeyTime = 0L
        attachPasteBlocker(et, onFirstKey = { firstKeyTime = System.currentTimeMillis() })

        AlertDialog.Builder(this)
            .setTitle(if (AuthManager.hasPassword(this)) "Change Password" else "Set Password")
            .setMessage("Minimum 20 characters. Type it — do not paste.")
            .setView(wrapEditText(et))
            .setPositiveButton("Save") { _, _ ->
                val raw = et.text.toString()
                when {
                    raw.length < 20 ->
                        toast("Password must be at least 20 characters.")
                    firstKeyTime == 0L ->
                        toast("No keystrokes detected — please type the password.")
                    System.currentTimeMillis() - firstKeyTime < AuthManager.MIN_TYPING_MS ->
                        toast("Typed too quickly — please type more slowly.")
                    else -> {
                        AuthManager.setPassword(this, raw)
                        toast("Password saved.")
                        updateUnlockSection()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showUnlockDialog() {
        val et = buildPasswordEditText()
        var firstKeyTime = 0L
        attachPasteBlocker(et, onFirstKey = { firstKeyTime = System.currentTimeMillis() })

        AlertDialog.Builder(this)
            .setTitle("Start 10-minute unlock wait")
            .setMessage("Type your password to start a 10-minute wait. After that, blocking stays off until app/phone restart.")
            .setView(wrapEditText(et))
            .setPositiveButton("Start Wait") { _, _ ->
                val raw = et.text.toString()
                when {
                    firstKeyTime == 0L ->
                        toast("No keystrokes detected — please type the password.")
                    System.currentTimeMillis() - firstKeyTime < AuthManager.MIN_TYPING_MS ->
                        toast("Typed too quickly — please type it manually.")
                    !AuthManager.checkPassword(this, raw) ->
                        toast("Incorrect password.")
                    else -> {
                        AuthManager.beginUnlockWait()
                        updateUnlockSection()
                        handler.postDelayed(countdownTick, 1_000)
                        toast("10-minute wait started. Unlock will stay active until restart.")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── paste-blocking watcher ─────────────────────────────────────────────────

    /**
     * Attaches a TextWatcher that clears the field if more than 1 character is
     * inserted in a single event (paste, autocomplete, swipe-keyboard word, etc.)
     * and notifies [onFirstKey] on the very first individual keystroke.
     */
    private fun attachPasteBlocker(et: EditText, onFirstKey: () -> Unit) {
        var seenFirstChar = false
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // count = chars just inserted; > 1 means paste / batch input
                if (count > 1) {
                    et.post {
                        et.setText("")
                        toast("Paste detected — please type the password character by character.")
                    }
                    return
                }
                if (count == 1 && !seenFirstChar) {
                    seenFirstChar = true
                    onFirstKey()
                }
            }
        })
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private fun buildPasswordEditText(): EditText =
        EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Password (20+ characters)"
        }

    private fun wrapEditText(et: EditText): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(et)
        }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ── app picker ─────────────────────────────────────────────────────────────

    private fun showAppPicker() {
        val pm = packageManager
        val installedApps = pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || allowSystemApp(it.packageName) }
            .sortedBy { pm.getApplicationLabel(it).toString() }

        val labels   = installedApps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val packages = installedApps.map { it.packageName }

        AlertDialog.Builder(this)
            .setTitle("Select app to block")
            .setItems(labels) { _, which ->
                val pkg = packages[which]
                BlockedApps.add(this, pkg)
                adapter.updateList(BlockedApps.getAll(this).toMutableList())
                Toast.makeText(this, "Blocked: $pkg", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun allowSystemApp(pkg: String) = false

    // ── screen picker ──────────────────────────────────────────────────────────

    private fun showScreenPicker() {
        val suggestions = arrayOf(
            "VPN  (com.android.settings)",
            "Private DNS  (com.android.settings)",
            "Accessibility  (com.android.settings)",
            "Custom…"
        )
        AlertDialog.Builder(this)
            .setTitle("Block a Settings screen")
            .setItems(suggestions) { _, which ->
                when (which) {
                    0 -> addScreenRule("com.android.settings", "VPN")
                    1 -> addScreenRule("com.android.settings", "Private DNS")
                    2 -> addScreenRule("com.android.settings", "Accessibility")
                    3 -> showCustomScreenDialog()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addScreenRule(pkg: String, keyword: String) {
        BlockedScreens.add(this, pkg, keyword)
        screensAdapter.updateList(BlockedScreens.getAll(this))
        Toast.makeText(this, "Blocking screen: \"$keyword\" in $pkg", Toast.LENGTH_SHORT).show()
    }

    private fun showCustomScreenDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val etPkg     = EditText(this).apply { hint = "Package (e.g. com.android.settings)" }
        val etKeyword = EditText(this).apply { hint = "Window title keyword (e.g. VPN)" }
        layout.addView(etPkg)
        layout.addView(etKeyword)

        AlertDialog.Builder(this)
            .setTitle("Custom screen block")
            .setView(layout)
            .setPositiveButton("Block") { _, _ ->
                val pkg     = etPkg.text.toString().trim()
                val keyword = etKeyword.text.toString().trim()
                if (pkg.isNotBlank() && keyword.isNotBlank()) {
                    addScreenRule(pkg, keyword)
                } else {
                    Toast.makeText(this, "Both fields required", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── admin / accessibility ──────────────────────────────────────────────────

    private fun requestDeviceAdmin() {
        if (dpm.isAdminActive(deviceAdminComponent)) {
            Toast.makeText(this, "Device Admin already active", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Prevents this app from being uninstalled without first deactivating admin."
            )
        }
        startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "$packageName/com.arx.appblocker.service.BlockerAccessibilityService"
        val enabled  = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }
}
