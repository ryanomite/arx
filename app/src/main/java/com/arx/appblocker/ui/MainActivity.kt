package com.arx.appblocker.ui

import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.arx.appblocker.R
import com.arx.appblocker.admin.BlockerDeviceAdminReceiver
import com.arx.appblocker.data.AuthManager
import com.arx.appblocker.data.BlockedApps
import com.arx.appblocker.data.BlockedScreens
import com.arx.appblocker.data.FailureTracker
import com.arx.appblocker.data.RequiredApps
import com.arx.appblocker.data.WhitelistedApps
import com.arx.appblocker.databinding.ActivityMainBinding
import com.arx.appblocker.service.RequiredAppMonitorService
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockedAppsAdapter
    private lateinit var requiredAdapter: BlockedAppsAdapter
    private lateinit var whitelistAdapter: BlockedAppsAdapter
    private lateinit var screensAdapter: BlockedScreensAdapter
    private var serviceWarningShown = false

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

        AuthManager.migrateIfNeeded(this)

        adapter = BlockedAppsAdapter(BlockedApps.getAll(this).toMutableList())
        binding.rvBlockedApps.layoutManager = LinearLayoutManager(this)
        binding.rvBlockedApps.adapter = adapter

        requiredAdapter = BlockedAppsAdapter(RequiredApps.getAll(this).toMutableList())
        binding.rvRequiredApps.layoutManager = LinearLayoutManager(this)
        binding.rvRequiredApps.adapter = requiredAdapter

        whitelistAdapter = BlockedAppsAdapter(WhitelistedApps.getAll(this).toMutableList())
        binding.rvWhitelistedApps.layoutManager = LinearLayoutManager(this)
        binding.rvWhitelistedApps.adapter = whitelistAdapter
        whitelistAdapter.setRemoveCallback { pkg ->
            WhitelistedApps.remove(this, pkg)
            whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
        }

        screensAdapter = BlockedScreensAdapter(BlockedScreens.getAll(this).toMutableList())
        binding.rvBlockedScreens.layoutManager = LinearLayoutManager(this)
        binding.rvBlockedScreens.adapter = screensAdapter

        binding.btnAddApp.setOnClickListener { showBlockAppPicker() }
        binding.btnAddRequiredApp.setOnClickListener { showRequiredAppPicker() }
        binding.btnAddWhitelistApp.setOnClickListener { showWhitelistAppPicker() }
        binding.btnAddScreen.setOnClickListener { showScreenPicker() }
        binding.btnEnableAdmin.setOnClickListener { toggleDeviceAdmin() }
        binding.btnEnableAccessibility.setOnClickListener { toggleAccessibility() }
        binding.btnSetPassword.setOnClickListener { showSetPasswordDialog() }
        binding.btnUnlock.setOnClickListener { showUnlockDialog() }
        binding.btnLockNow.setOnClickListener { lockNow() }
        binding.btnExportConfig.setOnClickListener { exportConfig() }
        binding.btnImportConfig.setOnClickListener { importConfig() }

        binding.btnLogFailure.setOnClickListener {
            FailureTracker.logFailure(this)
            toast("Failure logged")
            updateFailureSection()
        }
        binding.btnLogFailure.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.orange))

        binding.etWebhookUrl.setText(FailureTracker.getWebhookUrl(this))
        binding.etWebhookUrl.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val url = binding.etWebhookUrl.text.toString().trim()
                FailureTracker.setWebhookUrl(this, url)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceButtons()
        adapter.updateList(BlockedApps.getAll(this).toMutableList())
        requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
        whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
        screensAdapter.updateList(BlockedScreens.getAll(this))
        ensureRequiredAppMonitorRunning()
        updateFailureSection()
        updateUnlockSection()
        if (AuthManager.isUnlocked(this) || AuthManager.isUnlockPending(this)) {
            handler.postDelayed(countdownTick, 1_000)
        }
        requestBatteryOptimizationExemption()
        warnIfAccessibilityDisabled()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(countdownTick)
    }

    // ── service buttons ────────────────────────────────────────────────────────

    private fun updateServiceButtons() {
        val adminActive = dpm.isAdminActive(deviceAdminComponent)
        val accessibilityActive = isAccessibilityServiceEnabled()
        val locked = AuthManager.hasPassword(this) && !AuthManager.isUnlocked(this)

        val greenTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.lime_primary))
        val orangeTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.orange))
        val grayTint = ColorStateList.valueOf(Color.GRAY)

        // Device Admin button: locked → can't disable (can still enable)
        if (adminActive && locked) {
            binding.btnEnableAdmin.text = "Device Admin (Locked)"
            binding.btnEnableAdmin.backgroundTintList = grayTint
            binding.btnEnableAdmin.isEnabled = false
        } else {
            binding.btnEnableAdmin.text = if (adminActive) "Disable Device Admin" else "Enable Device Admin"
            binding.btnEnableAdmin.backgroundTintList = if (adminActive) greenTint else orangeTint
            binding.btnEnableAdmin.isEnabled = true
        }

        // Accessibility button: locked → can't disable (can still enable)
        if (accessibilityActive && locked) {
            binding.btnEnableAccessibility.text = "Blocking Service (Locked)"
            binding.btnEnableAccessibility.backgroundTintList = grayTint
            binding.btnEnableAccessibility.isEnabled = false
        } else {
            binding.btnEnableAccessibility.text = if (accessibilityActive) "Disable Blocking Service" else "Enable Blocking Service"
            binding.btnEnableAccessibility.backgroundTintList = if (accessibilityActive) greenTint else orangeTint
            binding.btnEnableAccessibility.isEnabled = true
        }
    }

    // ── failure section ──────────────────────────────────────────────────────

    private fun updateFailureSection() {
        binding.tvFailureStreak.text = "Time since last failure: ${FailureTracker.getTimeSinceLastFailure(this)}"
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

        // Whitelist can only be added to while unlocked (removal is always allowed)
        val locked = hasPassword && !unlocked
        binding.btnAddWhitelistApp.visibility = if (locked) View.GONE else View.VISIBLE

        if (unlocked) {
            val sec = (AuthManager.remainingUnlockMs(this) / 1_000).toInt()
            binding.bannerUnlock.visibility = View.VISIBLE
            binding.bannerUnlock.text =
                "🔓 UNLOCKED — auto-lock in %d:%02d".format(sec / 60, sec % 60)
            binding.btnImportConfig.visibility = View.VISIBLE
            adapter.setRemoveCallback { pkg ->
                BlockedApps.remove(this, pkg)
                adapter.updateList(BlockedApps.getAll(this).toMutableList())
            }
            requiredAdapter.setRemoveCallback { pkg ->
                RequiredApps.remove(this, pkg)
                requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
                ensureRequiredAppMonitorRunning()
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
            binding.btnImportConfig.visibility = View.GONE
            adapter.setRemoveCallback(null)
            requiredAdapter.setRemoveCallback(null)
            screensAdapter.setRemoveCallback(null)
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
            whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
            screensAdapter.updateList(BlockedScreens.getAll(this))
        } else {
            binding.bannerUnlock.visibility = View.GONE
            binding.btnImportConfig.visibility = if (hasPassword) View.GONE else View.VISIBLE
            adapter.setRemoveCallback(null)
            requiredAdapter.setRemoveCallback(null)
            screensAdapter.setRemoveCallback(null)
            // refresh in case status just changed
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
            whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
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
            .setTitle("Start 20-minute unlock wait")
            .setMessage("Type your password to start a 20-minute wait. After that, blocking turns off for 10 minutes, then auto-locks.")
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
                        AuthManager.beginUnlockWait(this@MainActivity)
                        updateUnlockSection()
                        handler.postDelayed(countdownTick, 1_000)
                        toast("20-minute wait started. Unlock will auto-lock 10 minutes after activation.")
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
            setTextColor(Color.BLACK)
            setHintTextColor(Color.DKGRAY)
        }

    private fun wrapEditText(et: EditText): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(et)
        }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ── battery optimization ─────────────────────────────────────────────────

    private fun requestBatteryOptimizationExemption() {
        val prefs = getSharedPreferences("arx_ui", MODE_PRIVATE)
        if (prefs.getBoolean("battery_exempt_asked", false)) return

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return

        prefs.edit().putBoolean("battery_exempt_asked", true).apply()

        AlertDialog.Builder(this)
            .setTitle("Keep Arx Running")
            .setMessage("Android's battery optimization may stop Arx from blocking apps in the background. Allow Arx to run without restrictions?")
            .setPositiveButton("Allow") { _, _ ->
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    // ── accessibility health warning ────────────────────────────────────────

    private fun warnIfAccessibilityDisabled() {
        if (serviceWarningShown) return
        if (isAccessibilityServiceEnabled()) return
        serviceWarningShown = true

        AlertDialog.Builder(this)
            .setTitle("Blocking Service Disabled")
            .setMessage("The Arx Blocking Service is not running. Apps and settings will not be blocked.")
            .setPositiveButton("Open Settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton("Dismiss", null)
            .show()
    }

    // ── app picker ─────────────────────────────────────────────────────────────

    private fun showBlockAppPicker() {
        showAppPickerDialog(
            title = "Select app to block",
            onPackageSelected = { pkg ->
                BlockedApps.add(this, pkg)
                adapter.updateList(BlockedApps.getAll(this).toMutableList())
                Toast.makeText(this, "Blocked: $pkg", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showRequiredAppPicker() {
        showAppPickerDialog(
            title = "Select VPN app to require",
            onPackageSelected = { pkg ->
                RequiredApps.add(this, pkg)
                requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
                ensureRequiredAppMonitorRunning()
                Toast.makeText(this, "Required VPN app: $pkg", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showWhitelistAppPicker() {
        showAppPickerDialog(
            title = "Select app to whitelist",
            onPackageSelected = { pkg ->
                WhitelistedApps.add(this, pkg)
                whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
                Toast.makeText(this, "Whitelisted: $pkg", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showAppPickerDialog(title: String, onPackageSelected: (String) -> Unit) {
        val pm = packageManager
        val installedApps = pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || allowSystemApp(it.packageName) }
            .sortedBy { pm.getApplicationLabel(it).toString() }

        val labels   = installedApps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val packages = installedApps.map { it.packageName }
        val options = labels + arrayOf("Custom...")

        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(options) { _, which ->
                if (which == packages.size) {
                    showCustomPackageDialog(onPackageSelected)
                } else {
                    onPackageSelected(packages[which])
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── config export / import ─────────────────────────────────────────────────

    private fun exportConfig() {
        val json = buildJsonConfig()
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Arx Config", json))
        Toast.makeText(this, "Configuration copied to clipboard", Toast.LENGTH_LONG).show()
    }

    private fun buildJsonConfig(): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("password_hash", AuthManager.getStoredHash(this) ?: "")
        root.put("blocked_apps", JSONArray(BlockedApps.getAll(this).toList()))
        root.put("whitelisted_apps", JSONArray(WhitelistedApps.getAll(this).toList()))
        val screens = JSONArray()
        BlockedScreens.getAll(this).forEach { rule ->
            screens.put(JSONObject().apply {
                put("package", rule.packageName)
                put("keyword", rule.titleKeyword)
            })
        }
        root.put("blocked_screens", screens)
        root.put("required_apps", JSONArray(RequiredApps.getAll(this).toList()))
        root.put("last_failure_ms", FailureTracker.getLastFailureTime(this))
        root.put("webhook_url", FailureTracker.getWebhookUrl(this))
        return root.toString(2)
    }

    private fun importConfig() {
        if (!AuthManager.isUnlocked(this) && AuthManager.hasPassword(this)) {
            Toast.makeText(this, "Cannot import while locked. Unlock first.", Toast.LENGTH_LONG).show()
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: run {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val text = clip.getItemAt(0)?.text?.toString() ?: run {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val root = JSONObject(text)
            if (root.optInt("version", 0) != 1) {
                Toast.makeText(this, "Unsupported config version", Toast.LENGTH_SHORT).show()
                return
            }
            if (root.has("password_hash")) {
                val hash = root.getString("password_hash")
                if (hash.isNotBlank()) AuthManager.setStoredHash(this, hash)
                else AuthManager.clearPassword(this)
            }
            if (root.has("blocked_apps")) {
                val arr = root.getJSONArray("blocked_apps")
                val pkgs = (0 until arr.length()).map { arr.getString(it) }.toSet()
                BlockedApps.replaceAll(this, pkgs)
            }
            if (root.has("whitelisted_apps")) {
                val arr = root.getJSONArray("whitelisted_apps")
                val pkgs = (0 until arr.length()).map { arr.getString(it) }.toSet()
                WhitelistedApps.replaceAll(this, pkgs)
            }
            if (root.has("blocked_screens")) {
                val arr = root.getJSONArray("blocked_screens")
                val rules = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    BlockedScreens.ScreenRule(o.getString("package"), o.getString("keyword"))
                }
                BlockedScreens.replaceAll(this, rules)
            }
            if (root.has("required_apps")) {
                val arr = root.getJSONArray("required_apps")
                val pkgs = (0 until arr.length()).map { arr.getString(it) }.toSet()
                RequiredApps.replaceAll(this, pkgs)
            }
            if (root.has("last_failure_ms")) {
                val prefs = getSharedPreferences("arx_failure", MODE_PRIVATE)
                prefs.edit().putLong("last_failure_ms", root.getLong("last_failure_ms")).apply()
            }
            if (root.has("webhook_url")) {
                FailureTracker.setWebhookUrl(this, root.getString("webhook_url"))
                binding.etWebhookUrl.setText(FailureTracker.getWebhookUrl(this))
            }
            Toast.makeText(this, "Configuration imported from clipboard", Toast.LENGTH_LONG).show()
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
            whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
            screensAdapter.updateList(BlockedScreens.getAll(this))
            updateFailureSection()
            updateUnlockSection()
        } catch (e: Exception) {
            Toast.makeText(this, "Invalid config: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ── app picker ─────────────────────────────────────────────────────────────

    private fun showCustomPackageDialog(onPackageSelected: (String) -> Unit) {
        val et = EditText(this).apply {
            hint = "Package/pattern (e.g. com.reddit.frontpage, *torrent*, or /regex/)"
            setTextColor(Color.BLACK)
            setHintTextColor(Color.DKGRAY)
        }

        AlertDialog.Builder(this)
            .setTitle("Custom package")
            .setMessage("Enter an exact package name, wildcard pattern (* and ?), or regex pattern wrapped in /slashes/ to block. For require, use exact package names only.")
            .setView(wrapEditText(et))
            .setPositiveButton("Add") { _, _ ->
                val pkg = et.text.toString().trim()
                if (pkg.isBlank()) {
                    toast("Package name is required.")
                } else {
                    onPackageSelected(pkg)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Suppress("UNUSED_PARAMETER")
    private fun allowSystemApp(pkg: String) = false

    private fun ensureRequiredAppMonitorRunning() {
        val intent = Intent(this, RequiredAppMonitorService::class.java)
        if (RequiredApps.getAll(this).isEmpty()) {
            stopService(intent)
            return
        }
        ContextCompat.startForegroundService(this, intent)
    }

    // ── screen picker ──────────────────────────────────────────────────────────

    private fun showScreenPicker() {
        val suggestions = arrayOf(
            "VPN  (com.android.settings)",
            "Private DNS  (com.android.settings)",
            "Accessibility  (com.android.settings)",
            "App info  (com.android.settings)",
            "App battery usage  (com.android.settings)",
            "Arx Blocking Service  (com.android.settings)",
            "Privacy controls  (com.android.settings)",
            "Security & privacy  (com.android.settings)",
            "Custom…"
        )
        AlertDialog.Builder(this)
            .setTitle("Block a Settings screen")
            .setItems(suggestions) { _, which ->
                when (which) {
                    0 -> addScreenRule("com.android.settings", "VPN")
                    1 -> addScreenRule("com.android.settings", "Private DNS")
                    2 -> addScreenRule("com.android.settings", "Accessibility")
                    3 -> addScreenRule("com.android.settings", "App info")
                    4 -> addScreenRule("com.android.settings", "App battery usage")
                    5 -> addScreenRule("com.android.settings", "Arx Blocking Service")
                    6 -> addScreenRule("com.android.settings", "Privacy controls")
                    7 -> addScreenRule("com.android.settings", "Security & privacy")
                    8 -> showCustomScreenDialog()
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
        val etPkg = EditText(this).apply {
            hint = "Package (e.g. com.android.settings)"
            setTextColor(Color.BLACK)
            setHintTextColor(Color.DKGRAY)
        }
        val etKeyword = EditText(this).apply {
            hint = "Window title keyword (e.g. VPN)"
            setTextColor(Color.BLACK)
            setHintTextColor(Color.DKGRAY)
        }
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

    private fun toggleDeviceAdmin() {
        if (AuthManager.hasPassword(this) && !AuthManager.isUnlocked(this) && dpm.isAdminActive(deviceAdminComponent)) {
            Toast.makeText(this, "Cannot disable Device Admin while locked", Toast.LENGTH_SHORT).show()
            return
        }
        if (dpm.isAdminActive(deviceAdminComponent)) {
            dpm.removeActiveAdmin(deviceAdminComponent)
            Toast.makeText(this, "Device Admin deactivated", Toast.LENGTH_SHORT).show()
            updateServiceButtons()
        } else {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Prevents this app from being uninstalled without first deactivating admin."
                )
            }
            startActivity(intent)
        }
    }

    private fun toggleAccessibility() {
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
