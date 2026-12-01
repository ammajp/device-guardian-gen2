package com.guardian.devicecontrol.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.AdminAuthManager

/**
 * LockOverlayActivity provides a persistent, full-screen lockdown interface
 * when a quarantined app is active.
 *
 * It prevents the user from interacting with the underlying quarantined app,
 * intercepts back navigation, supports direct Master Code authorization,
 * and displays remote ADB unlock instructions.
 */
class LockOverlayActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "LockOverlayActivity"
        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        const val EXTRA_IS_BROWSER_PAUSE_48H = "extra_is_browser_pause_48h"
        const val EXTRA_IS_VPN_EXTREME_RESTRICTION = "extra_is_vpn_extreme_restriction"
        const val EXTRA_IS_ADULT_CONTENT_BLOCKED = "extra_is_adult_content_blocked"
        const val EXTRA_BLOCKED_URL = "extra_blocked_url"
        const val EXTRA_BLOCKED_CATEGORY = "extra_blocked_category"
    }

    private lateinit var authManager: AdminAuthManager
    private var targetPackage: String = ""
    private var isBrowserPause48h: Boolean = false
    private var isVpnExtremeRestriction: Boolean = false
    private var isAdultContentBlocked: Boolean = false
    private var blockedUrl: String? = null
    private var blockedCategory: String = "ADULT"

    private lateinit var tvTargetPackage: TextView
    private lateinit var etMasterCode: EditText
    private lateinit var tvErrorMessage: TextView
    private lateinit var btnAuthorize: Button
    private lateinit var btnHome: Button
    private lateinit var tvAdbCommandHint: TextView

    private val packageApprovedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val approvedPkg = intent?.getStringExtra(AdminAuthManager.EXTRA_APPROVED_PACKAGE)
            if (approvedPkg == targetPackage) {
                Toast.makeText(
                    this@LockOverlayActivity,
                    "Application '$targetPackage' unlocked remotely.",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure window flags to present over keyguard and keep screen awake
        configureWindowSecurity()

        setContentView(R.layout.activity_lock_overlay)

        authManager = AdminAuthManager.getInstance(this)
        targetPackage = intent.getStringExtra(EXTRA_TARGET_PACKAGE) ?: "Unknown Package"
        isBrowserPause48h = intent.getBooleanExtra(EXTRA_IS_BROWSER_PAUSE_48H, false)
        isVpnExtremeRestriction = intent.getBooleanExtra(EXTRA_IS_VPN_EXTREME_RESTRICTION, false)
        isAdultContentBlocked = intent.getBooleanExtra(EXTRA_IS_ADULT_CONTENT_BLOCKED, false)
        blockedUrl = intent.getStringExtra(EXTRA_BLOCKED_URL)
        blockedCategory = intent.getStringExtra(EXTRA_BLOCKED_CATEGORY) ?: "ADULT"

        initializeViews()
        setupListeners()
        setupBackNavigationOverride()

        // Register listener for remote approvals
        val filter = IntentFilter(AdminAuthManager.ACTION_PACKAGE_APPROVED_LOCAL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageApprovedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(packageApprovedReceiver, filter)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newTarget = intent?.getStringExtra(EXTRA_TARGET_PACKAGE)
        isBrowserPause48h = intent?.getBooleanExtra(EXTRA_IS_BROWSER_PAUSE_48H, false) ?: false
        isVpnExtremeRestriction = intent?.getBooleanExtra(EXTRA_IS_VPN_EXTREME_RESTRICTION, false) ?: false
        isAdultContentBlocked = intent?.getBooleanExtra(EXTRA_IS_ADULT_CONTENT_BLOCKED, false) ?: false
        blockedUrl = intent?.getStringExtra(EXTRA_BLOCKED_URL)
        blockedCategory = intent?.getStringExtra(EXTRA_BLOCKED_CATEGORY) ?: "ADULT"
        if (!newTarget.isNullOrEmpty()) {
            targetPackage = newTarget
            tvTargetPackage.text = targetPackage
            updateAdbHint()
        }
    }

    private fun configureWindowSecurity() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun initializeViews() {
        tvTargetPackage = findViewById(R.id.tvTargetPackage)
        etMasterCode = findViewById(R.id.etMasterCode)
        tvErrorMessage = findViewById(R.id.tvErrorMessage)
        btnAuthorize = findViewById(R.id.btnAuthorize)
        btnHome = findViewById(R.id.btnHome)
        tvAdbCommandHint = findViewById(R.id.tvAdbCommandHint)

        tvTargetPackage.text = targetPackage
        updateAdbHint()
    }

    private fun updateAdbHint() {
        val cyclic = com.guardian.devicecontrol.manager.CyclicCapitalAuthEngine.getInstance(this)
        val challenge = cyclic.getCurrentChallenge()
        val index = cyclic.getCurrentIndex() + 1
        val total = com.guardian.devicecontrol.manager.CyclicCapitalAuthEngine.CAPITAL_CYCLE.size

        if (isAdultContentBlocked) {
            val isBetting = blockedCategory == com.guardian.devicecontrol.manager.AdultFilterEngine.BlockCategory.BETTING.name
            findViewById<TextView>(R.id.tvLockTitle)?.text = if (isBetting) "BETTING / GAMBLING BLOCKED" else "ADULT CONTENT BLOCKED"
            findViewById<TextView>(R.id.tvLockSubtitle)?.text = "Device Guardian Gen 2 Content Shield"
            val displayInfo = if (!blockedUrl.isNullOrBlank()) "\nTarget: $blockedUrl" else ""
            val kind = if (isBetting) "betting, casino, or gambling websites" else "explicit or adult websites"
            tvAdbCommandHint.text =
                "🛡️ Website Protection Active$displayInfo\nAccess to $kind is strictly restricted on this device. Protection remains active even when a VPN is ON and DNS changes are locked."
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        } else if (isVpnExtremeRestriction) {
            findViewById<TextView>(R.id.tvLockTitle)?.text = "EXTREME RESTRICTION ACTIVE"
            findViewById<TextView>(R.id.tvLockSubtitle)?.text = "Unauthorized VPN Application Detected"
            tvAdbCommandHint.text =
                "🚫 Policy Enforcement: Unauthorized VPN applications from Play Store are strictly prohibited on this device and have been switched off."
            btnAuthorize.visibility = View.GONE
            etMasterCode.visibility = View.GONE
        } else if (isBrowserPause48h) {
            findViewById<TextView>(R.id.tvLockTitle)?.text = "Browser Access Blocked"
            findViewById<TextView>(R.id.tvLockSubtitle)?.text =
                "Downloaded browser blocked by policy (Chrome is permitted)."
            val quotaManager = com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(this)
            val remMs = quotaManager.getRemainingBrowserPauseMs(targetPackage)
            val remH = remMs / (3600 * 1000)
            val remM = (remMs % (3600 * 1000)) / (60 * 1000)
            tvAdbCommandHint.text =
                "⏸️ Browser Pause Remaining: ${remH}h ${remM}m\nEnter the capital of ${challenge.country} to lift pause."
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        } else {
            findViewById<TextView>(R.id.tvLockTitle)?.text = getString(R.string.lock_title)
            findViewById<TextView>(R.id.tvLockSubtitle)?.text = getString(R.string.lock_subtitle)
            tvAdbCommandHint.text =
                "Current Country Challenge: ${challenge.country} (#$index/$total)\nEnter the capital of ${challenge.country} to unlock."
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        }
    }

    private fun setupListeners() {
        btnAuthorize.setOnClickListener {
            handleAuthorization()
        }

        btnHome.setOnClickListener {
            navigateToHome()
        }
    }

    /**
     * Intercepts Android system back button to prevent dropping back into the quarantined app.
     */
    private fun setupBackNavigationOverride() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Safely eject user to launcher home
                navigateToHome()
            }
        })
    }

    private fun handleAuthorization() {
        val code = etMasterCode.text.toString().trim()
        if (code.isEmpty()) {
            showError("Please enter the Master Code.")
            return
        }

        if (authManager.isLockedOut()) {
            val remaining = authManager.getRemainingLockoutSeconds()
            showError("Throttled: Too many attempts. Try again in $remaining seconds.")
            return
        }

        val isValid = authManager.verifyMasterCode(code)
        if (isValid) {
            tvErrorMessage.visibility = View.GONE
            if (isBrowserPause48h) {
                com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(this).liftBrowserPause(targetPackage)
            }
            val approved = authManager.approvePackage(targetPackage)
            if (approved) {
                Toast.makeText(
                    this,
                    "Application '$targetPackage' authorized and unsuspended.",
                    Toast.LENGTH_LONG
                ).show()
                finish()
            } else {
                showError("Error unsuspending package. Verify Device Owner permissions.")
            }
        } else {
            val lockout = authManager.getRemainingLockoutSeconds()
            if (lockout > 0) {
                showError("Lockout triggered. Please wait $lockout seconds.")
            } else {
                showError("Access Denied: Incorrect Master Code.")
            }
        }
    }

    private fun showError(message: String) {
        tvErrorMessage.text = message
        tvErrorMessage.visibility = View.VISIBLE
    }

    private fun navigateToHome() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            am?.killBackgroundProcesses(targetPackage)
        } catch (_: Exception) {}

        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(homeIntent)
        finishAffinity()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(packageApprovedReceiver)
        } catch (e: Exception) {
            // Ignored if already unregistered
        }
    }
}
