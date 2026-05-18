package com.arx.appblocker.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.arx.appblocker.admin.BlockerDeviceAdminReceiver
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
    }

    override fun onResume() {
        super.onResume()
        updateStatusBanners()
        adapter.updateList(BlockedApps.getAll(this).toMutableList())
        screensAdapter.updateList(BlockedScreens.getAll(this))
    }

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

    private fun showAppPicker() {
        val pm = packageManager
        val installedApps = pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || allowSystemApp(it.packageName) }
            .sortedBy { pm.getApplicationLabel(it).toString() }

        val labels = installedApps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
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

    /** Allow manually typing a package name (e.g. for system apps not in list) */
    private fun allowSystemApp(pkg: String) = false

    private fun showScreenPicker() {
        // Pre-built common suggestions; user can also type a custom entry
        val suggestions = arrayOf(
            "VPN  (com.android.settings)",
            "Private DNS  (com.android.settings)",
            "Custom…"
        )
        AlertDialog.Builder(this)
            .setTitle("Block a Settings screen")
            .setItems(suggestions) { _, which ->
                when (which) {
                    0 -> addScreenRule("com.android.settings", "VPN")
                    1 -> addScreenRule("com.android.settings", "Private DNS")
                    2 -> showCustomScreenDialog()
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
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val etPkg = android.widget.EditText(this).apply { hint = "Package (e.g. com.android.settings)" }
        val etKeyword = android.widget.EditText(this).apply { hint = "Window title keyword (e.g. VPN)" }
        layout.addView(etPkg)
        layout.addView(etKeyword)

        AlertDialog.Builder(this)
            .setTitle("Custom screen block")
            .setView(layout)
            .setPositiveButton("Block") { _, _ ->
                val pkg = etPkg.text.toString().trim()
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
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }
}
