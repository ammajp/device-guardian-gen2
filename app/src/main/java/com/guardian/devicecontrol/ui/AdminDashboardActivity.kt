package com.guardian.devicecontrol.ui

import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.AdminAuthManager
import com.guardian.devicecontrol.manager.UsageQuotaManager
import com.guardian.devicecontrol.receiver.DailyWellbeingReceiver
import java.util.Calendar
import java.util.Locale

data class AppItem(
    val name: String,
    val packageName: String,
    val icon: Drawable?,
    var isQuarantined: Boolean
)

/**
 * AdminDashboardActivity is the central administrative console accessible via dial code: 67773
 * Features:
 * 1. 1-tap Allow/Quarantine app management
 * 2. Weekly Digital Wellbeing & Usage Reports
 * 3. Browser 45m / 7h Challenge status
 * 4. Daily 11:00 PM Wellbeing Protocol triggers
 */
class AdminDashboardActivity : AppCompatActivity() {

    private lateinit var authManager: AdminAuthManager
    private lateinit var quotaManager: UsageQuotaManager

    private lateinit var layoutAuthGate: View
    private lateinit var layoutMainPanel: View
    private lateinit var etAuthPin: EditText
    private lateinit var tvAuthError: TextView
    private lateinit var btnSubmitAuth: Button
    private lateinit var btnClosePanel: Button

    // Tab buttons & containers
    private lateinit var tabApps: Button
    private lateinit var tabReports: Button
    private lateinit var viewAppsContainer: View
    private lateinit var viewReportsContainer: View

    // Apps view widgets
    private lateinit var tvHeaderSubtitle: TextView
    private lateinit var tvStatsSummary: TextView
    private lateinit var btnRefresh: Button
    private lateinit var etQuickPackage: EditText
    private lateinit var btnQuickUnlock: Button
    private lateinit var lvManagedApps: ListView

    // Web Admin Console widgets
    private lateinit var tvDashboardWebUrl: TextView
    private lateinit var tvDashboardWebAccessCount: TextView
    private lateinit var btnOpenWebConsole: Button
    private lateinit var webServer: com.guardian.devicecontrol.service.GuardianWebServer

    // Policy & Anti-Uninstall widgets
    private lateinit var btnOpenAnalogyChallenge: Button

    private val appList = mutableListOf<AppItem>()
    private lateinit var adapter: AppItemAdapter
    private var isAuthenticated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_admin_dashboard)

        authManager = AdminAuthManager.getInstance(this)
        quotaManager = UsageQuotaManager.getInstance(this)

        webServer = com.guardian.devicecontrol.service.GuardianWebServer.getInstance(this)
        webServer.start()

        initViews()
        setupListeners()

        // Show authentication gate first
        showAuthGate()
    }

    private fun initViews() {
        layoutAuthGate = findViewById(R.id.layoutAuthGate)
        layoutMainPanel = findViewById(R.id.layoutMainPanel)
        etAuthPin = findViewById(R.id.etAuthPin)
        tvAuthError = findViewById(R.id.tvAuthError)
        btnSubmitAuth = findViewById(R.id.btnSubmitAuth)
        btnClosePanel = findViewById(R.id.btnClosePanel)

        tabApps = findViewById(R.id.tabApps)
        tabReports = findViewById(R.id.tabReports)
        viewAppsContainer = findViewById(R.id.viewAppsContainer)
        viewReportsContainer = findViewById(R.id.viewReportsContainer)

        tvDashboardWebUrl = findViewById(R.id.tvDashboardWebUrl)
        tvDashboardWebAccessCount = findViewById(R.id.tvDashboardWebAccessCount)
        btnOpenWebConsole = findViewById(R.id.btnOpenWebConsole)

        tvHeaderSubtitle = findViewById(R.id.tvHeaderSubtitle)
        tvStatsSummary = findViewById(R.id.tvStatsSummary)
        btnRefresh = findViewById(R.id.btnRefresh)
        etQuickPackage = findViewById(R.id.etQuickPackage)
        btnQuickUnlock = findViewById(R.id.btnQuickUnlock)
        lvManagedApps = findViewById(R.id.lvManagedApps)

        btnOpenAnalogyChallenge = findViewById(R.id.btnOpenAnalogyChallenge)

        adapter = AppItemAdapter(this, appList)
        lvManagedApps.adapter = adapter
    }

    private fun setupListeners() {
        btnClosePanel.setOnClickListener {
            finish()
        }

        btnSubmitAuth.setOnClickListener {
            handleLogin()
        }

        btnOpenWebConsole.setOnClickListener {
            val webUrl = webServer.getWebUrl()
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(webUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        }

        tabApps.setOnClickListener {
            switchTab(showApps = true)
        }

        tabReports.setOnClickListener {
            switchTab(showApps = false)
        }

        btnRefresh.setOnClickListener {
            loadInstalledApps()
        }

        btnQuickUnlock.setOnClickListener {
            val pkg = etQuickPackage.text.toString().trim()
            if (pkg.isNotEmpty()) {
                authManager.approvePackage(pkg)
                Toast.makeText(this, "Package '$pkg' approved & unsuspended.", Toast.LENGTH_SHORT).show()
                etQuickPackage.setText("")
                loadInstalledApps()
            }
        }

        btnOpenAnalogyChallenge.setOnClickListener {
            val intent = Intent(this, EnglishAnalogyChallengeActivity::class.java)
            startActivity(intent)
        }
    }

    private fun switchTab(showApps: Boolean) {
        if (showApps) {
            viewAppsContainer.visibility = View.VISIBLE
            viewReportsContainer.visibility = View.GONE
            tabApps.setBackgroundResource(R.drawable.bg_button)
            tabApps.setTextColor(Color.WHITE)
            tabReports.setBackgroundColor(Color.TRANSPARENT)
            tabReports.setTextColor(Color.parseColor("#94A3B8"))
        } else {
            viewAppsContainer.visibility = View.GONE
            viewReportsContainer.visibility = View.VISIBLE
            tabReports.setBackgroundResource(R.drawable.bg_button)
            tabReports.setTextColor(Color.WHITE)
            tabApps.setBackgroundColor(Color.TRANSPARENT)
            tabApps.setTextColor(Color.parseColor("#94A3B8"))
            updateWebConsoleInfo()
        }
    }

    private fun showAuthGate() {
        if (!isAuthenticated) {
            layoutAuthGate.visibility = View.VISIBLE
            layoutMainPanel.visibility = View.GONE
        } else {
            layoutAuthGate.visibility = View.GONE
            layoutMainPanel.visibility = View.VISIBLE
            loadInstalledApps()
            updateWebConsoleInfo()
        }
    }

    private fun handleLogin() {
        val code = etAuthPin.text.toString().trim()
        if (code.isEmpty()) {
            tvAuthError.visibility = View.VISIBLE
            tvAuthError.text = "Please enter the Master Code / PIN."
            return
        }

        if (authManager.verifyMasterCode(code)) {
            isAuthenticated = true
            tvAuthError.visibility = View.GONE
            layoutAuthGate.visibility = View.GONE
            layoutMainPanel.visibility = View.VISIBLE
            loadInstalledApps()
            updateWebConsoleInfo()
        } else {
            tvAuthError.visibility = View.VISIBLE
            tvAuthError.text = "Access Denied: Invalid Master PIN."
        }
    }

    private fun loadInstalledApps() {
        appList.clear()
        val pm = packageManager
        val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)

        var quarantinedCount = 0
        var approvedCount = 0

        for (info in packages) {
            val pkg = info.packageName
            // Skip guardian self
            if (pkg == packageName) continue

            // Include user installed apps or critical third-party apps
            val isSystemApp = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

            if (!isSystemApp || isUpdatedSystem) {
                val isQuarantined = authManager.isPackageQuarantined(pkg)
                if (isQuarantined) quarantinedCount++ else approvedCount++

                val name = pm.getApplicationLabel(info).toString()
                val icon = pm.getApplicationIcon(info)
                appList.add(AppItem(name, pkg, icon, isQuarantined))
            }
        }

        // Sort so quarantined apps appear at the very top!
        appList.sortByDescending { it.isQuarantined }

        tvStatsSummary.text = "Apps: $quarantinedCount Quarantined 🔒 | $approvedCount Approved ✅"
        updateHeaderStatus()
        adapter.notifyDataSetChanged()
    }

    private fun updateHeaderStatus() {
        val isOwner = com.guardian.devicecontrol.receiver.AdminReceiver.isDeviceOwner(this)
        val isAdmin = com.guardian.devicecontrol.receiver.AdminReceiver.isAdminActive(this)
        val isGuardRunning = com.guardian.devicecontrol.service.OverlayLockService.isServiceRunning
        val adminText = when {
            isOwner -> "Device Owner LOCKED ON"
            isAdmin -> "Device Admin LOCKED ON"
            else -> "Admin INACTIVE ⚠️"
        }
        val guardText = if (isGuardRunning) "Guard ON" else "Guard OFF ⚠️"
        tvHeaderSubtitle.text = "$adminText | $guardText | MFS Exempt 🛡️"
    }

    private fun updateWebConsoleInfo() {
        tvDashboardWebUrl.text = webServer.getWebUrl()
        tvDashboardWebAccessCount.text = "Daily Web Access: ${webServer.getAccessCountToday()} / 4 used (${4 - webServer.getAccessCountToday()} left)"
    }

    inner class AppItemAdapter(
        context: Context,
        private val items: List<AppItem>
    ) : ArrayAdapter<AppItem>(context, 0, items) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(context).inflate(
                R.layout.item_managed_app, parent, false
            )

            val item = items[position]

            val ivIcon = view.findViewById<ImageView>(R.id.ivAppIcon)
            val tvName = view.findViewById<TextView>(R.id.tvAppName)
            val tvPackage = view.findViewById<TextView>(R.id.tvAppPackage)
            val tvBadge = view.findViewById<TextView>(R.id.tvStatusBadge)
            val btnToggle = view.findViewById<Button>(R.id.btnToggleStatus)

            item.icon?.let { ivIcon.setImageDrawable(it) }
            tvName.text = item.name
            tvPackage.text = item.packageName

            val isFinancial = authManager.isFinancialOrPaymentPackage(item.packageName)
            if (isFinancial) {
                tvBadge.text = "MFS / BANKING EXEMPT 🛡️"
                tvBadge.setTextColor(Color.parseColor("#38BDF8"))
                tvBadge.setBackgroundColor(Color.parseColor("#2538BDF8"))
                btnToggle.visibility = View.GONE
            } else if (item.isQuarantined) {
                tvBadge.text = "QUARANTINED 🔒"
                tvBadge.setTextColor(Color.parseColor("#EF4444"))
                tvBadge.setBackgroundColor(Color.parseColor("#25EF4444"))
                btnToggle.visibility = View.VISIBLE
                btnToggle.text = "Unlock"
                btnToggle.setBackgroundResource(R.drawable.bg_button)
            } else {
                tvBadge.text = "APPROVED ✅"
                tvBadge.setTextColor(Color.parseColor("#10B981"))
                tvBadge.setBackgroundColor(Color.parseColor("#2510B981"))
                btnToggle.visibility = View.VISIBLE
                btnToggle.text = "Lock"
                btnToggle.setBackgroundResource(R.drawable.bg_button)
            }

            btnToggle.setOnClickListener {
                if (item.isQuarantined) {
                    authManager.approvePackage(item.packageName)
                    item.isQuarantined = false
                    Toast.makeText(context, "${item.name} unlocked & unsuspended.", Toast.LENGTH_SHORT).show()
                } else {
                    authManager.quarantinePackage(item.packageName)
                    item.isQuarantined = true
                    Toast.makeText(context, "${item.name} quarantined & suspended.", Toast.LENGTH_SHORT).show()
                }
                loadInstalledApps()
            }

            return view
        }
    }
}
