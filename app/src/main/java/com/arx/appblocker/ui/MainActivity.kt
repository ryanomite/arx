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
import androidx.activity.result.contract.ActivityResultContracts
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
import com.arx.appblocker.data.UnlockManager
import com.arx.appblocker.data.WhitelistedApps
import com.arx.appblocker.databinding.ActivityMainBinding
import com.arx.appblocker.service.RequiredAppMonitorService
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: BlockedAppsAdapter
    private lateinit var requiredAdapter: BlockedAppsAdapter
    private lateinit var whitelistAdapter: BlockedAppsAdapter
    private lateinit var screensAdapter: BlockedScreensAdapter
    private lateinit var windowsAdapter: ScheduleWindowsAdapter
    private var serviceWarningShown = false

    private val deviceAdminComponent by lazy {
        ComponentName(this, BlockerDeviceAdminReceiver::class.java)
    }
    private val dpm by lazy {
        getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }

    private val barcodeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val scanned = result.data?.getStringExtra(BarcodeScanActivity.EXTRA_SCANNED) ?: ""
                if (scanned.isNotBlank()) {
                    if (bannerPendingSetPassword2) {
                        bannerPendingSetPassword2 = false
                        if (scanned.length >= UnlockManager.MIN_PASSWORD_LENGTH) {
                            UnlockManager.setPassword2(this, scanned)
                            toast("Password 2 (barcode) saved.")
                        } else {
                            toast("Barcode value too short — must be ${UnlockManager.MIN_PASSWORD_LENGTH}+ chars.")
                        }
                    } else if (UnlockManager.clearObstacle2(this, scanned)) {
                        toast("Barcode accepted — obstacle 2 cleared.")
                        updateUnlockSection()
                    } else {
                        toast("Barcode value did not match Password 2. Both password entries forgotten.")
                        updateUnlockSection()
                    }
                } else {
                    toast("No barcode value detected.")
                }
            } else {
                bannerPendingSetPassword2 = false
                toast("Scan cancelled.")
            }
        }

    private var bannerPendingSetPassword2: Boolean = false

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

        windowsAdapter = ScheduleWindowsAdapter(
            UnlockManager.getScheduleWindows(this).toMutableList(),
            onRemove = null
        )
        binding.rvScheduleWindows.layoutManager = LinearLayoutManager(this)
        binding.rvScheduleWindows.adapter = windowsAdapter

        binding.btnAddApp.setOnClickListener { showBlockAppPicker() }
        binding.btnAddRequiredApp.setOnClickListener { showRequiredAppPicker() }
        binding.btnAddWhitelistApp.setOnClickListener { showWhitelistAppPicker() }
        binding.btnAddScreen.setOnClickListener { showScreenPicker() }
        binding.btnAddWindow.setOnClickListener { showAddWindowDialog() }
        binding.btnEnableAdmin.setOnClickListener { toggleDeviceAdmin() }
        binding.btnEnableAccessibility.setOnClickListener { toggleAccessibility() }
        binding.btnSetPassword1.setOnClickListener { showSetPassword1Dialog() }
        binding.btnSetPassword2.setOnClickListener { showSetPassword2Dialog() }
        binding.btnClearObstacle1.setOnClickListener { showClearObstacle1Dialog() }
        binding.btnScanObstacle2.setOnClickListener { launchBarcodeScanner() }
        binding.btnCheckTime.setOnClickListener { checkTimeAndUnlock() }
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

        binding.btnLogSuccess.setOnClickListener {
            FailureTracker.logSuccess(this)
            toast("Success logged")
        }
        binding.btnLogSuccess.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.lime_primary))

        binding.etWebhookUrl.setText(FailureTracker.getWebhookUrl(this))
        binding.etWebhookUrl.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                FailureTracker.setWebhookUrl(this, binding.etWebhookUrl.text.toString().trim())
            }
        }

        binding.etSuccessWebhookUrl.setText(FailureTracker.getSuccessWebhookUrl(this))
        binding.etSuccessWebhookUrl.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                FailureTracker.setSuccessWebhookUrl(this, binding.etSuccessWebhookUrl.text.toString().trim())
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
        windowsAdapter.updateList(UnlockManager.getScheduleWindows(this).toMutableList())
        ensureRequiredAppMonitorRunning()
        updateFailureSection()
        updateUnlockSection()
        requestBatteryOptimizationExemption()
        warnIfAccessibilityDisabled()
    }

    override fun onPause() {
        super.onPause()
        binding.etWebhookUrl.clearFocus()
        binding.etSuccessWebhookUrl.clearFocus()
    }

    // ── service buttons ────────────────────────────────────────────────────────

    private fun updateServiceButtons() {
        val adminActive = dpm.isAdminActive(deviceAdminComponent)
        val accessibilityActive = isAccessibilityServiceEnabled()
        val locked = AuthManager.hasPassword(this) && !AuthManager.isUnlocked(this)

        val greenTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.lime_primary))
        val orangeTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.orange))
        val grayTint = ColorStateList.valueOf(Color.GRAY)

        if (adminActive && locked) {
            binding.btnEnableAdmin.text = "Device Admin (Locked)"
            binding.btnEnableAdmin.backgroundTintList = grayTint
            binding.btnEnableAdmin.isEnabled = false
        } else {
            binding.btnEnableAdmin.text = if (adminActive) "Disable Device Admin" else "Enable Device Admin"
            binding.btnEnableAdmin.backgroundTintList = if (adminActive) greenTint else orangeTint
            binding.btnEnableAdmin.isEnabled = true
        }

        if (accessibilityActive && locked) {
            binding.btnEnableAccessibility.text = "Blocking Service (Locked)"
            binding.btnEnableAccessibility.backgroundTintList = grayTint
            binding.btnEnableAccessibility.isEnabled = false
        } else {
            binding.btnEnableAccessibility.text =
                if (accessibilityActive) "Disable Blocking Service" else "Enable Blocking Service"
            binding.btnEnableAccessibility.backgroundTintList =
                if (accessibilityActive) greenTint else orangeTint
            binding.btnEnableAccessibility.isEnabled = true
        }
    }

    // ── failure section ──────────────────────────────────────────────────────

    private fun updateFailureSection() {
        binding.tvFailureStreak.text =
            "Time since last failure: ${FailureTracker.getTimeSinceLastFailure(this)}"
    }

    // ── unlock section ─────────────────────────────────────────────────────────

    private fun updateUnlockSection() {
        val hasPw1 = UnlockManager.hasPassword1(this)
        val hasPw2 = UnlockManager.hasPassword2(this)
        val bothSet = hasPw1 && hasPw2
        val complete = UnlockManager.hasCompleteConfig(this)
        val unlocked = UnlockManager.isUnlocked(this)
        val locked = !unlocked
        val obs1 = UnlockManager.isObstacle1Cleared()
        val obs2 = UnlockManager.isObstacle2Cleared()

        // ── LOCK / UNLOCK state banner ──
        if (unlocked) {
            binding.bannerUnlock.visibility = View.VISIBLE
            binding.bannerUnlock.background =
                ContextCompat.getDrawable(this, R.drawable.banner_unlock_bg)
            binding.bannerUnlock.text = if (complete) {
                "🔓 UNLOCKED — blocks are off"
            } else {
                "🔓 UNLOCKED — set both passwords and a window to lock"
            }
        } else {
            binding.bannerUnlock.visibility = View.GONE
        }

        // ── Password configuration: editable while unlocked, or whenever that
        //    password isn't set yet (so a partial config can always complete).
        binding.btnSetPassword1.visibility =
            if (unlocked || !hasPw1) View.VISIBLE else View.GONE
        binding.btnSetPassword2.visibility =
            if (unlocked || !hasPw2) View.VISIBLE else View.GONE

        // ── LOCKED: enter each password to clear its obstacle (remembered).
        binding.btnClearObstacle1.visibility =
            if (locked && bothSet && !obs1) View.VISIBLE else View.GONE
        binding.btnScanObstacle2.visibility =
            if (locked && bothSet && !obs2) View.VISIBLE else View.GONE

        // ── UNLOCK button: locked + both obstacles cleared → verify NTP window.
        binding.btnCheckTime.visibility =
            if (locked && bothSet && obs1 && obs2) View.VISIBLE else View.GONE

        // ── LOCK button: while unlocked.
        binding.btnLockNow.visibility = if (unlocked) View.VISIBLE else View.GONE

        // ── Import config: only while unlocked.
        binding.btnImportConfig.visibility = if (unlocked) View.VISIBLE else View.GONE

        // ── Whitelist add: only while unlocked.
        binding.btnAddWhitelistApp.visibility = if (unlocked) View.VISIBLE else View.GONE

        // ── Schedule window add: only while unlocked.
        binding.btnAddWindow.visibility = if (unlocked) View.VISIBLE else View.GONE

        // ── Removal callbacks: block/screen/required/window removal only while unlocked.
        if (unlocked) {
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
            windowsAdapter.setRemoveCallback { index ->
                UnlockManager.removeScheduleWindow(this, index)
                windowsAdapter.updateList(UnlockManager.getScheduleWindows(this).toMutableList())
                updateUnlockSection()
            }
        } else {
            adapter.setRemoveCallback(null)
            requiredAdapter.setRemoveCallback(null)
            screensAdapter.setRemoveCallback(null)
            windowsAdapter.setRemoveCallback(null)
        }
    }

    private fun checkTimeAndUnlock() {
        binding.btnCheckTime.isEnabled = false
        toast("Contacting NTP server...")

        Thread {
            val result = UnlockManager.attemptUnlock(this)
            runOnUiThread {
                binding.btnCheckTime.isEnabled = true
                when (result) {
                    is UnlockManager.UnlockResult.Success -> {
                        toast("Unlocked!")
                        updateUnlockSection()
                        updateServiceButtons()
                    }
                    UnlockManager.UnlockResult.NtpUnavailable -> {
                        toast("Could not reach NTP server. Password entry forgotten — try both again.")
                        updateUnlockSection()
                    }
                    UnlockManager.UnlockResult.ObstaclesNotCleared -> {
                        toast("Clear both password obstacles first.")
                        updateUnlockSection()
                    }
                    is UnlockManager.UnlockResult.OutsideWindow -> {
                        toast("Not in an unlock window (${result.windowDesc}). Password entry forgotten — try both again.")
                        updateUnlockSection()
                    }
                }
            }
        }.start()
    }

    private fun lockNow() {
        if (!UnlockManager.hasCompleteConfig(this)) {
            toast("Cannot lock — set both passwords and at least one window first.")
            return
        }
        UnlockManager.lock(this)
        updateUnlockSection()
        updateServiceButtons()
        toast("Locked")
    }

    // ── password dialogs ───────────────────────────────────────────────────────

    private fun showSetPassword1Dialog() {
        val et = buildPasswordEditText("Password 1 (20+ chars)")
        var firstKeyTime = 0L
        attachPasteBlocker(et, onFirstKey = { firstKeyTime = System.currentTimeMillis() })

        fun submit() {
            val raw = et.text.toString()
            when {
                raw.length < UnlockManager.MIN_PASSWORD_LENGTH ->
                    toast("Password must be at least 20 characters.")
                firstKeyTime == 0L ->
                    toast("No keystrokes detected — please type the password.")
                System.currentTimeMillis() - firstKeyTime < UnlockManager.MIN_TYPING_MS ->
                    toast("Typed too quickly — please type more slowly.")
                else -> {
                    UnlockManager.setPassword1(this, raw)
                    toast("Password 1 saved.")
                }
            }
        }

        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        AlertDialog.Builder(this)
            .setTitle("Set Password 1")
            .setMessage("Minimum 20 characters. Type it — do not paste.")
            .setView(wrapEditText(et))
            .setPositiveButton("Save") { _, _ -> submit() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Scans a barcode whose raw value becomes Password 2. Runs while unlocked. */
    private fun showSetPassword2Dialog() {
        AlertDialog.Builder(this)
            .setTitle("Set Password 2 (barcode)")
            .setMessage("Password 2 is the raw value of a barcode (QR or Code39/128). Scanning the barcode during unlock must produce this same value. After an unlock window is granted, scan the barcode here to save it.")
            .setPositiveButton("Scan Barcode") { _, _ ->
                launchBarcodeScanner(setPassword2 = true)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showClearObstacle1Dialog() {
        val et = buildPasswordEditText("Password 1")
        var firstKeyTime = 0L
        attachPasteBlocker(et, onFirstKey = { firstKeyTime = System.currentTimeMillis() })

        fun submit() {
            val raw = et.text.toString()
            when {
                firstKeyTime == 0L ->
                    toast("Please type the password.")
                System.currentTimeMillis() - firstKeyTime < UnlockManager.MIN_TYPING_MS ->
                    toast("Typed too quickly — please type it manually.")
                !UnlockManager.clearObstacle1(this, raw) -> {
                    toast("Incorrect password. Both password entries forgotten.")
                    updateUnlockSection()
                }
                else -> {
                    toast("Obstacle 1 cleared.")
                    updateUnlockSection()
                }
            }
        }

        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        AlertDialog.Builder(this)
            .setTitle("Type Password 1")
            .setMessage("Type your first password to clear obstacle 1.")
            .setView(wrapEditText(et))
            .setPositiveButton("Submit Password") { _, _ -> submit() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun launchBarcodeScanner(setPassword2: Boolean = false) {
        bannerPendingSetPassword2 = setPassword2
        barcodeLauncher.launch(Intent(this, BarcodeScanActivity::class.java))
    }

    // ── paste-blocking watcher ─────────────────────────────────────────────────

    private fun attachPasteBlocker(et: EditText, onFirstKey: () -> Unit) {
        var seenFirstChar = false
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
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

    // ── schedule window dialog ────────────────────────────────────────────────

    private fun showAddWindowDialog() {
        val days = listOf(
            DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY
        )
        val dayNames = days.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }.toTypedArray()
        val hours = (0..23).map { h ->
            when (h) {
                0 -> "12am"
                12 -> "12pm"
                in 1..11 -> "${h}am"
                else -> "${h - 12}pm"
            }
        }.toTypedArray()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val spinnerDay = ArrayAdapterSpinner(this, dayNames)
        val spinnerStart = ArrayAdapterSpinner(this, hours)
        val spinnerEnd = ArrayAdapterSpinner(this, hours)
        layout.addView(spinnerDay)
        layout.addView(spinnerStart)
        layout.addView(spinnerEnd)

        AlertDialog.Builder(this)
            .setTitle("Add unlock window (Central Time)")
            .setView(layout)
            .setPositiveButton("Add") { _, _ ->
                val day = days[spinnerDay.spinner.selectedItemPosition]
                val start = spinnerStart.spinner.selectedItemPosition
                val end = spinnerEnd.spinner.selectedItemPosition
                if (start >= end) {
                    toast("End hour must be after start hour.")
                    return@setPositiveButton
                }
                UnlockManager.addScheduleWindow(this, day, start, end)
                windowsAdapter.updateList(UnlockManager.getScheduleWindows(this).toMutableList())
                updateUnlockSection()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private fun buildPasswordEditText(hint: String): EditText =
        EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            this.hint = hint
            setTextColor(Color.BLACK)
            setHintTextColor(Color.DKGRAY)
        }

    private fun wrapEditText(et: EditText): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(et)
        }

    private fun toast(msg: String) {
        val tv = android.widget.TextView(this).apply {
            text = msg
            setTextColor(Color.WHITE)
            setPadding(56, 32, 56, 32)
            textSize = 14f
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xE6000000.toInt())
                cornerRadius = 28f
            }
        }
        Toast(this).apply {
            duration = Toast.LENGTH_LONG
            view = tv
            show()
        }
    }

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
        root.put("version", 2)
        root.put("password1_hash", UnlockManager.getStoredHash1(this) ?: "")
        root.put("password2_hash", UnlockManager.getStoredHash2(this) ?: "")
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

        val windows = JSONArray()
        UnlockManager.getScheduleWindows(this).forEach { w ->
            windows.put(JSONObject().apply {
                put("day", w.day.value)
                put("startHour", w.startHour)
                put("endHour", w.endHour)
            })
        }
        root.put("schedule_windows", windows)

        root.put("last_failure_ms", FailureTracker.getLastFailureTime(this))
        root.put("webhook_url", FailureTracker.getWebhookUrl(this))
        root.put("success_webhook_url", FailureTracker.getSuccessWebhookUrl(this))
        return root.toString(2)
    }

    private fun importConfig() {
        if (!UnlockManager.isUnlocked(this)) {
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
            val version = root.optInt("version", 1)
            if (version != 1 && version != 2) {
                Toast.makeText(this, "Unsupported config version", Toast.LENGTH_SHORT).show()
                return
            }

            // Handle legacy single-password config.
            if (version == 1 && root.has("password_hash")) {
                val hash = root.getString("password_hash")
                if (hash.isNotBlank()) UnlockManager.setStoredHash1(this, hash)
                else UnlockManager.clearPassword1(this)
            }
            if (root.has("password1_hash")) {
                val hash = root.getString("password1_hash")
                if (hash.isNotBlank()) UnlockManager.setStoredHash1(this, hash)
                else UnlockManager.clearPassword1(this)
            }
            if (root.has("password2_hash")) {
                val hash = root.getString("password2_hash")
                if (hash.isNotBlank()) UnlockManager.setStoredHash2(this, hash)
                else UnlockManager.clearPassword2(this)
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
            if (root.has("schedule_windows")) {
                val arr = root.getJSONArray("schedule_windows")
                (0 until arr.length()).forEach { i ->
                    val o = arr.getJSONObject(i)
                    UnlockManager.addScheduleWindow(
                        this,
                        DayOfWeek.of(o.getInt("day")),
                        o.getInt("startHour"),
                        o.getInt("endHour")
                    )
                }
            }
            if (root.has("last_failure_ms")) {
                val prefs = getSharedPreferences("arx_failure", MODE_PRIVATE)
                prefs.edit().putLong("last_failure_ms", root.getLong("last_failure_ms")).apply()
            }
            if (root.has("webhook_url")) {
                FailureTracker.setWebhookUrl(this, root.getString("webhook_url"))
                binding.etWebhookUrl.setText(FailureTracker.getWebhookUrl(this))
            }
            if (root.has("success_webhook_url")) {
                FailureTracker.setSuccessWebhookUrl(this, root.getString("success_webhook_url"))
                binding.etSuccessWebhookUrl.setText(FailureTracker.getSuccessWebhookUrl(this))
            }
            Toast.makeText(this, "Configuration imported from clipboard", Toast.LENGTH_LONG).show()
            adapter.updateList(BlockedApps.getAll(this).toMutableList())
            requiredAdapter.updateList(RequiredApps.getAll(this).toMutableList())
            whitelistAdapter.updateList(WhitelistedApps.getAll(this).toMutableList())
            screensAdapter.updateList(BlockedScreens.getAll(this))
            windowsAdapter.updateList(UnlockManager.getScheduleWindows(this).toMutableList())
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
        if (AuthManager.hasPassword(this) && !AuthManager.isUnlocked(this) &&
            dpm.isAdminActive(deviceAdminComponent)
        ) {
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

    // ── spinner helper ────────────────────────────────────────────────────────

    private inner class ArrayAdapterSpinner(context: android.content.Context, items: Array<String>) :
        android.widget.Spinner(context) {
        val spinner = this
        init {
            adapter = android.widget.ArrayAdapter(
                context,
                R.layout.spinner_item,
                items
            ).apply {
                setDropDownViewResource(R.layout.spinner_item)
            }
        }
    }
}
