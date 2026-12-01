package com.guardian.devicecontrol.ui

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.AdminAuthManager
import com.guardian.devicecontrol.receiver.AdminReceiver
import com.guardian.devicecontrol.receiver.DailyWellbeingReceiver
import com.guardian.devicecontrol.service.GuardianWebServer
import com.guardian.devicecontrol.service.OverlayLockService

/**
 * SetupWizardActivity provides a seamless, zero-USB on-boarding experience for users
 * who download the APK from Chrome, WhatsApp, Gmail, or GitHub.
 *
 * Mandatory Activation Checklist:
 * 1. Device Administrator (strictly blocks uninstallation)
 * 2. Accessibility Service (enforces 45m browser lock, 500-cities challenge, 12h app lock, shifting keypad)
 * 3. Usage Access (powers weekly reports)
 * 4. Displays Custom Web Admin IP Address (e.g. http://<IP>:8888) with 4-times-a-day limit
 */
class SetupWizardActivity : AppCompatActivity() {

    private lateinit var authManager: AdminAuthManager
    private lateinit var webServer: GuardianWebServer

    private lateinit var tvWebUrlHint: TextView
    private lateinit var tvAdminStatus: TextView
    private lateinit var btnActivateAdmin: Button
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnActivateAccessibility: Button
    private lateinit var tvUsageStatus: TextView
    private lateinit var btnActivateUsage: Button
    private lateinit var etSetupPin: EditText
    private lateinit var btnArmGuardian: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        authManager = AdminAuthManager.getInstance(this)
        webServer = GuardianWebServer.getInstance(this)

        // If already configured and fully armed, redirect directly to Admin Dashboard
        if (isFullyConfigured()) {
            val dashboardIntent = Intent(this, AdminDashboardActivity::class.java)
            startActivity(dashboardIntent)
            finish()
            return
        }

        setContentView(R.layout.activity_setup_wizard)
        initViews()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStates()
    }

    private fun initViews() {
        tvWebUrlHint = findViewById(R.id.tvWebUrlHint)
        tvAdminStatus = findViewById(R.id.tvAdminStatus)
        btnActivateAdmin = findViewById(R.id.btnActivateAdmin)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnActivateAccessibility = findViewById(R.id.btnActivateAccessibility)
        tvUsageStatus = findViewById(R.id.tvUsageStatus)
        btnActivateUsage = findViewById(R.id.btnActivateUsage)
        etSetupPin = findViewById(R.id.etSetupPin)
        btnArmGuardian = findViewById(R.id.btnArmGuardian)

        tvWebUrlHint.text = "Custom Web Admin Address:\n${webServer.getWebUrl()} (or http://localhost:8888)"

        btnActivateAdmin.setOnClickListener {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.getComponentName(this@SetupWizardActivity))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Activate Device Administrator to lock down uninstallation and secure your digital wellbeing rules."
                )
            }
            startActivity(intent)
        }

        btnActivateAccessibility.setOnClickListener {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
            Toast.makeText(this, "Find 'Device Guardian' in the list and turn it ON", Toast.LENGTH_LONG).show()
        }

        btnActivateUsage.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                val overlayIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(overlayIntent)
                Toast.makeText(this, "Enable 'Allow display over other apps'", Toast.LENGTH_SHORT).show()
            } else if (!hasUsageStatsPermission()) {
                val usageIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                startActivity(usageIntent)
                Toast.makeText(this, "Allow 'Device Guardian' usage access", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Usage Access already granted!", Toast.LENGTH_SHORT).show()
            }
        }

        btnArmGuardian.setOnClickListener {
            armGuardian()
        }
    }

    private fun updatePermissionStates() {
        // 1. Device Admin
        val isAdmin = AdminReceiver.isAdminActive(this)
        if (isAdmin) {
            tvAdminStatus.text = "ACTIVE ✅"
            tvAdminStatus.setTextColor(Color.parseColor("#10B981"))
            btnActivateAdmin.isEnabled = false
            btnActivateAdmin.text = "Device Admin Enabled"
            btnActivateAdmin.setBackgroundColor(Color.parseColor("#1E293B"))
        } else {
            tvAdminStatus.text = "REQUIRED ⚠️"
            tvAdminStatus.setTextColor(Color.parseColor("#EF4444"))
            btnActivateAdmin.isEnabled = true
            btnActivateAdmin.text = "Activate Device Admin"
        }

        // 2. Accessibility
        val isA11y = isAccessibilityServiceEnabled()
        if (isA11y) {
            tvAccessibilityStatus.text = "ACTIVE ✅"
            tvAccessibilityStatus.setTextColor(Color.parseColor("#10B981"))
            btnActivateAccessibility.isEnabled = false
            btnActivateAccessibility.text = "Guardian Service Enabled"
            btnActivateAccessibility.setBackgroundColor(Color.parseColor("#1E293B"))
        } else {
            tvAccessibilityStatus.text = "REQUIRED ⚠️"
            tvAccessibilityStatus.setTextColor(Color.parseColor("#EF4444"))
            btnActivateAccessibility.isEnabled = true
            btnActivateAccessibility.text = "Enable Accessibility Service"
        }

        // 3. Usage & Overlay
        val hasUsage = hasUsageStatsPermission()
        if (hasUsage) {
            tvUsageStatus.text = "GRANTED ✅"
            tvUsageStatus.setTextColor(Color.parseColor("#10B981"))
            btnActivateUsage.isEnabled = false
            btnActivateUsage.text = "Permissions Granted"
            btnActivateUsage.setBackgroundColor(Color.parseColor("#1E293B"))
        } else {
            tvUsageStatus.text = "REQUIRED ⚠️"
            tvUsageStatus.setTextColor(Color.parseColor("#EF4444"))
            btnActivateUsage.isEnabled = true
            btnActivateUsage.text = "Grant Usage Access"
        }

        tvWebUrlHint.text = "Custom Web Admin Address:\n${webServer.getWebUrl()} (or http://localhost:8888)"
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "${packageName}/${OverlayLockService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        return enabledServices.contains(expected) || enabledServices.contains(packageName)
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isFullyConfigured(): Boolean {
        val prefs = getSharedPreferences("guardian_setup_prefs", Context.MODE_PRIVATE)
        return prefs.getBoolean("is_setup_completed", false)
    }

    private fun armGuardian() {
        val isAdmin = AdminReceiver.isAdminActive(this)
        val isA11y = isAccessibilityServiceEnabled()

        if (!isAdmin) {
            Toast.makeText(this, "⚠️ You MUST activate Device Administrator first to block uninstallation!", Toast.LENGTH_LONG).show()
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.getComponentName(this@SetupWizardActivity))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Activate Device Administrator to lock down uninstallation and secure your digital wellbeing rules."
                )
            }
            startActivity(intent)
            return
        }

        if (!isA11y) {
            Toast.makeText(this, "⚠️ You MUST enable Device Guardian in Accessibility Settings!", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }

        val pin = etSetupPin.text.toString().trim()
        if (pin.isNotEmpty() && pin.length >= 4) {
            authManager.changeMasterCode(AdminAuthManager.DEFAULT_MASTER_CODE, pin)
        }

        // Start Web Server
        webServer.start()

        // Enforce locked Private DNS & Chromium protection
        com.guardian.devicecontrol.manager.DnsProtectionManager.getInstance(this).enforceDnsLock(isAuthorizedChange = true)

        // Schedule nightly 11:00 PM wellbeing protocol
        DailyWellbeingReceiver.scheduleDailyNotification(this)

        // Mark setup complete
        getSharedPreferences("guardian_setup_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("is_setup_completed", true)
            .apply()

        val webUrl = webServer.getWebUrl()
        Toast.makeText(
            this,
            "🛡️ GUARDIAN ARMED!\nWeb Admin Console: $webUrl\n(Accessible 4 times per day)",
            Toast.LENGTH_LONG
        ).show()

        // Direct to Admin Dashboard
        val dashboardIntent = Intent(this, AdminDashboardActivity::class.java)
        startActivity(dashboardIntent)
        finish()
    }
}
