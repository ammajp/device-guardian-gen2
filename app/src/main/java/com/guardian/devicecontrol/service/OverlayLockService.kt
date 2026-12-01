package com.guardian.devicecontrol.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.AdminAuthManager
import com.guardian.devicecontrol.manager.AdultFilterEngine
import com.guardian.devicecontrol.manager.DnsProtectionManager
import com.guardian.devicecontrol.manager.UsageQuotaManager
import com.guardian.devicecontrol.receiver.AdminReceiver
import com.guardian.devicecontrol.receiver.DailyWellbeingReceiver
import com.guardian.devicecontrol.ui.CityChallengeActivity
import com.guardian.devicecontrol.ui.LockOverlayActivity
import com.guardian.devicecontrol.ui.LockdownStaticActivity

/**
 * OverlayLockService monitors active foreground application windows using Android's
 * Accessibility Framework and enforces real-time quarantine lockouts, anti-uninstall lockdown,
 * browser quotas with 500-cities challenge, and 12-hour general app burnout protection.
 *
 * Hosts the GuardianWebServer (custom Web IP address) and provides persistent status notifications.
 */
class OverlayLockService : AccessibilityService() {

    companion object {
        private const val TAG = "OverlayLockService"
        private const val NOTIFICATION_ID = 9001
        private const val NOTIFICATION_CHANNEL_ID = "guardian_admin_service"
        var isServiceRunning: Boolean = false
            private set
        private var lastLockdownLaunchTimestamp = 0L
    }

    private lateinit var authManager: AdminAuthManager
    private lateinit var quotaManager: UsageQuotaManager
    private lateinit var dnsManager: DnsProtectionManager
    private lateinit var webServer: GuardianWebServer
    private var windowManager: WindowManager? = null
    private var activeOverlayView: View? = null
    private var currentLockedPackage: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeForegroundPackage: String? = null
    private var activeForegroundStartTimestamp: Long = 0L
    private var lastAdultBlockTimestamp = 0L

    private val dnsSettingsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            verifyDnsAndLockOnTamper()
        }
    }

    private val dnsWatchdogRunnable = object : Runnable {
        override fun run() {
            verifyDnsAndLockOnTamper()
            if (isServiceRunning) {
                mainHandler.postDelayed(this, 2000L)
            }
        }
    }

    private fun verifyDnsAndLockOnTamper() {
        if (dnsManager.enforceDnsLock()) {
            val now = System.currentTimeMillis()
            if (now - lastLockdownLaunchTimestamp > 1500L) {
                lastLockdownLaunchTimestamp = now
                Log.w(TAG, "UNAUTHORIZED DNS CHANGE INTERCEPTED! Reverted to ${dnsManager.getLockedDnsHost()} and locking screen.")
                performGlobalAction(GLOBAL_ACTION_HOME)
                launchStaticLockdown()
            }
        }
    }

    private val packageApprovedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val approvedPackage = intent?.getStringExtra(AdminAuthManager.EXTRA_APPROVED_PACKAGE)
            Log.i(TAG, "Notification received: package $approvedPackage approved.")
            if (approvedPackage == currentLockedPackage) {
                removeOverlay()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        authManager = AdminAuthManager.getInstance(this)
        quotaManager = UsageQuotaManager.getInstance(this)
        dnsManager = DnsProtectionManager.getInstance(this)
        webServer = GuardianWebServer.getInstance(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val filter = IntentFilter(AdminAuthManager.ACTION_PACKAGE_APPROVED_LOCAL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageApprovedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(packageApprovedReceiver, filter)
        }

        // Watch Global Private DNS keys in real time to instantly revert tampering
        try {
            contentResolver.registerContentObserver(
                Settings.Global.getUriFor("private_dns_mode"),
                false,
                dnsSettingsObserver
            )
            contentResolver.registerContentObserver(
                Settings.Global.getUriFor("private_dns_specifier"),
                false,
                dnsSettingsObserver
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error registering DNS ContentObserver", e)
        }

        isServiceRunning = true
        lastAdultBlockTimestamp = 0L

        // Ensure all MFS, banking, payment, and exempt apps are never quarantined or paused
        authManager.ensureFinancialAndExemptAppsUnblocked()
        quotaManager.clearExemptBrowserPauses()
        scrubAccessibilityShortcut()

        // Enforce locked Private DNS & Chromium Enterprise DNS/Content filters
        dnsManager.enforceDnsLock(isAuthorizedChange = true)

        // Start 2-second continuous DNS tamper watchdog
        mainHandler.removeCallbacks(dnsWatchdogRunnable)
        mainHandler.postDelayed(dnsWatchdogRunnable, 2000L)

        // Start embedded Web Admin Server (accessible via custom IP)
        webServer.start()

        showPersistentAdminNotification()

        Log.i(TAG, "OverlayLockService initialized. Web Server running at: ${webServer.getWebUrl()}")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        authManager.ensureFinancialAndExemptAppsUnblocked()
        quotaManager.clearExemptBrowserPauses()
        scrubAccessibilityShortcut()
        dnsManager.enforceDnsLock(isAuthorizedChange = true)
        webServer.start()
        showPersistentAdminNotification()
        Log.i(TAG, "Accessibility Service connected and ready for window events.")
    }

    fun showPersistentAdminNotification() {
        try {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Device Guardian Service",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Monitors app limits, anti-tamper, and hosts local Web Admin"
                }
                notificationManager.createNotificationChannel(channel)
            }

            val webUrl = webServer.getWebUrl()
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getActivity(this, 101, browserIntent, flags)

            val count = webServer.getAccessCountToday()
            val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_shield_alert)
                .setContentTitle("Device Guardian Active")
                .setContentText("Web Admin: $webUrl (Access: $count/4)")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Web Console: $webUrl\nDaily Accesses: $count of 4 used.\nTap to open in Chrome."))
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pendingIntent)
                .build()

            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Error displaying admin notification", e)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val pkgName = event.packageName?.toString() ?: ""
        if (pkgName.isEmpty()) return

        // Financial & Payment App Protection:
        // Banking, MFS wallets (bKash, Nagad, Rocket, Upay, Cellfin, etc.), and payment apps must NEVER
        // be inspected or obstructed. Immediately clear any overlay to prevent tapjacking blocks.
        if (authManager.isFinancialOrPaymentPackage(pkgName)) {
            if (activeOverlayView != null || currentLockedPackage != null) {
                removeOverlay()
            }
            return
        }

        // Never inspect IME keyboards (keeps typing PIN/OTP fast and interference-free)
        if (authManager.isKeyboardPackage(pkgName)) {
            return
        }

        // Never inspect payment helper frameworks (Biometrics, Play Services, Play Store, WebView, SMS/OTP, Camera QR)
        if (authManager.isPaymentOrSystemHelperPackage(pkgName)) {
            if (activeOverlayView != null || currentLockedPackage != null) {
                removeOverlay()
            }
            return
        }

        // 1. Anti-Uninstall, Admin/Accessibility Toggle Lock & DNS Tamper Lock:
        // Only inspect Settings / Installer / SecurityCenter windows; never touch other apps' UI nodes.
        if (isSettingsOrInstallerPackage(pkgName)) {
            val combinedText = buildSettingsWindowText(event)
            val isDnsTamper = dnsManager.isDnsLockEnabled() &&
                DnsProtectionManager.isDnsTamperUiScreen(pkgName, combinedText)
            if (isAntiUninstallTrigger(pkgName, combinedText) || isDnsTamper) {
                if (isDnsTamper) {
                    dnsManager.recordTamperAttempt()
                    dnsManager.enforceDnsLock()
                }
                val now = System.currentTimeMillis()
                if (now - lastLockdownLaunchTimestamp > 1500L) {
                    lastLockdownLaunchTimestamp = now
                    Log.w(TAG, "ANTI-TAMPER DETECTED ($pkgName, dnsTamper=$isDnsTamper)! Ejecting to Home and locking screen.")
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    launchStaticLockdown()
                    mainHandler.postDelayed({ launchStaticLockdown() }, 180L)
                }
                return
            }
        }

        // 2. Real-time Adult, Betting & Secure-DNS Tamper Protection across Chrome and browsers:
        // Enforces website protection so porn and betting sites cannot be accessed even when VPNs are ON!
        if (quotaManager.isBrowser(pkgName) || quotaManager.isChrome(pkgName)) {
            val eventTexts = event.text.joinToString(" ")
            val sourceText = event.source?.text?.toString() ?: ""
            val contentDesc = event.contentDescription?.toString() ?: ""
            val browserText = "$eventTexts $sourceText $contentDesc"

            if (dnsManager.isDnsLockEnabled() && DnsProtectionManager.isDnsTamperUiScreen(pkgName, browserText)) {
                dnsManager.recordTamperAttempt()
                val now = System.currentTimeMillis()
                if (now - lastLockdownLaunchTimestamp > 1500L) {
                    lastLockdownLaunchTimestamp = now
                    Log.w(TAG, "BROWSER SECURE DNS TAMPER DETECTED ($pkgName)! Ejecting and locking screen.")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    launchStaticLockdown()
                }
                return
            }

            checkAndBlockAdultWebsites(event, pkgName, browserText)
        }

        // 3. Intercept when window changes state or focuses a package
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            activeForegroundPackage = pkgName
            activeForegroundStartTimestamp = System.currentTimeMillis()

            // Ignore system navigation, self, or exempt packages
            if (pkgName == applicationContext.packageName) return
            if (authManager.isExemptSystemPackage(pkgName)) return

            // 1. EXTREME RESTRICTION: ALL VPN apps except TunnelBear are immediately switched off and killed!
            if (quotaManager.isRestrictedVpn(pkgName)) {
                Log.e(TAG, "EXTREME RESTRICTION: Unauthorized VPN '$pkgName' detected. Switching app OFF instantly.")
                fullyCloseApp(pkgName)
                enforceLock(pkgName, isVpnRestriction = true)
                return
            }

            // 2. Check Browser: Chrome is untouched. All other downloaded browsers are blocked and fully closed!
            if (quotaManager.isBrowser(pkgName)) {
                if (quotaManager.isChrome(pkgName)) {
                    // Chrome is untouched: 24h usage, never blocked or closed
                    return
                }

                if (quotaManager.shouldBlockDownloadedBrowser(pkgName)) {
                    if (!quotaManager.hasBrowserServedInitial48h(pkgName)) {
                        quotaManager.pauseBrowserFor48Hours(pkgName)
                    }
                }

                if (quotaManager.isBrowserPaused48h(pkgName)) {
                    Log.w(TAG, "DOWNLOADED BROWSER BLOCKED: $pkgName. Force closing and showing lock overlay.")
                    fullyCloseApp(pkgName)
                    enforceLock(pkgName, isBrowserPause48h = true)
                    return
                }
            }

            // Pure App Locker Mode: Check if application is quarantined by administrator
            if (authManager.isPackageQuarantined(pkgName)) {
                Log.w(TAG, "QUARANTINE ENFORCEMENT: Blocked app entered foreground: $pkgName")
                fullyCloseApp(pkgName)
                enforceLock(pkgName)
            } else {
                // If moving away from the locked package, clear active overlay
                if (currentLockedPackage != null && currentLockedPackage != pkgName) {
                    removeOverlay()
                }
            }
        }
    }

    private fun isSettingsOrInstallerPackage(pkgName: String): Boolean {
        return pkgName.contains("packageinstaller", ignoreCase = true) ||
               pkgName.contains("settings", ignoreCase = true) ||
               pkgName.contains("accessibility", ignoreCase = true) ||
               pkgName.contains("securitycenter", ignoreCase = true) ||
               pkgName.contains("systemmanager", ignoreCase = true) ||
               pkgName.contains("permissioncontroller", ignoreCase = true) ||
               pkgName.contains("lool", ignoreCase = true)
    }

    private fun buildSettingsWindowText(event: AccessibilityEvent): String {
        val sb = StringBuilder()
        for (t in event.text) {
            if (!t.isNullOrBlank()) sb.append(t).append(' ')
        }
        event.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        try {
            event.source?.let { src ->
                src.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
                src.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            }
        } catch (_: Exception) {}

        val root = try { rootInActiveWindow } catch (_: Exception) { null }
        if (root != null) {
            val counter = IntArray(1)
            collectWindowText(root, sb, 0, counter)
        }
        return sb.toString()
    }

    private fun collectWindowText(
        node: android.view.accessibility.AccessibilityNodeInfo,
        sb: StringBuilder,
        depth: Int,
        visitedCount: IntArray
    ) {
        if (depth > 12 || visitedCount[0] >= 150) return
        visitedCount[0]++
        try {
            node.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            val count = node.childCount
            for (i in 0 until count) {
                if (visitedCount[0] >= 150) break
                val child = node.getChild(i) ?: continue
                collectWindowText(child, sb, depth + 1, visitedCount)
            }
        } catch (_: Exception) {}
    }

    /**
     * Checks if current foreground Settings/Installer window represents an uninstallation,
     * Device Admin deactivation, or Accessibility Service toggle-off attempt.
     */
    private fun isAntiUninstallTrigger(pkgName: String, combinedText: String): Boolean {
        val isPackageInstaller = pkgName.contains("packageinstaller", ignoreCase = true)

        if (isPackageInstaller) {
            if (combinedText.contains("Guardian", ignoreCase = true) ||
                combinedText.contains("devicecontrol", ignoreCase = true) ||
                combinedText.contains("uninstall", ignoreCase = true) ||
                combinedText.contains("delete", ignoreCase = true)
            ) {
                return true
            }
        }

        val hasGuardianRef = combinedText.contains("Device Guardian", ignoreCase = true) ||
                             combinedText.contains("com.guardian.devicecontrol", ignoreCase = true)

        // Accessibility Service deactivation dialog, list row toggle, or detail toggle page
        if (combinedText.contains("Turn off Device Guardian", ignoreCase = true) ||
            combinedText.contains("Stop Device Guardian", ignoreCase = true) ||
            combinedText.contains("Stop using Device Guardian", ignoreCase = true)
        ) {
            return true
        }

        if (hasGuardianRef && (
                pkgName.contains("accessibility", ignoreCase = true) ||
                combinedText.contains("Accessibility", ignoreCase = true) ||
                combinedText.contains("Installed apps", ignoreCase = true) ||
                combinedText.contains("Installed services", ignoreCase = true) ||
                combinedText.contains("Downloaded apps", ignoreCase = true)
            )
        ) {
            return true
        }

        if (hasGuardianRef) {
            if (combinedText.contains("uninstall", ignoreCase = true) ||
                combinedText.contains("clear data", ignoreCase = true) ||
                combinedText.contains("clear storage", ignoreCase = true) ||
                combinedText.contains("storage", ignoreCase = true) ||
                combinedText.contains("force stop", ignoreCase = true) ||
                combinedText.contains("deactivate", ignoreCase = true) ||
                combinedText.contains("disable", ignoreCase = true) ||
                combinedText.contains("turn off", ignoreCase = true) ||
                combinedText.contains("stop", ignoreCase = true) ||
                combinedText.contains("remove", ignoreCase = true) ||
                combinedText.contains("revoke", ignoreCase = true) ||
                combinedText.contains("restricted settings", ignoreCase = true) ||
                combinedText.contains("appear on top", ignoreCase = true) ||
                combinedText.contains("display over other apps", ignoreCase = true) ||
                combinedText.contains("usage data access", ignoreCase = true) ||
                combinedText.contains("usage access", ignoreCase = true) ||
                combinedText.contains("use device guardian", ignoreCase = true) ||
                combinedText.contains("device guardian shortcut", ignoreCase = true) ||
                combinedText.contains("monitors foreground applications", ignoreCase = true)
            ) {
                return true
            }
        }

        // Device Admin list or deactivation screen (only once Device Admin is active so setup isn't blocked)
        if (AdminReceiver.isAdminActive(this)) {
            if (combinedText.contains("Device administrators", ignoreCase = true) ||
                combinedText.contains("Device admin apps", ignoreCase = true) ||
                combinedText.contains("Device admin app", ignoreCase = true) ||
                combinedText.contains("Device admin", ignoreCase = true)
            ) {
                if (combinedText.contains("Guardian", ignoreCase = true) ||
                    combinedText.contains("devicecontrol", ignoreCase = true) ||
                    combinedText.contains("Deactivate", ignoreCase = true)
                ) {
                    return true
                }
            }
        }

        return false
    }

    private fun launchStaticLockdown() {
        try {
            val intent = Intent(this, LockdownStaticActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error launching LockdownStaticActivity", e)
        }
    }

    private fun launchCityChallenge() {
        try {
            val intent = Intent(this, CityChallengeActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error launching CityChallengeActivity", e)
        }
    }

    /**
     * Aggressively closes and terminates a restricted application.
     * Dispatches BACK key events to destroy top activities inside the app,
     * Home event to eject to launcher, and kills background processes via ActivityManager.
     */
    private fun fullyCloseApp(packageName: String) {
        try {
            // 1. Dispatch BACK key event to immediately pop/close the foreground activity
            performGlobalAction(GLOBAL_ACTION_BACK)

            // 2. Dispatch HOME key event to return to launcher
            mainHandler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
            }, 80L)

            // 3. Immediately kill any background processes for this app
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.killBackgroundProcesses(packageName)
        } catch (e: Exception) {
            Log.e(TAG, "Error fully closing app $packageName", e)
        }
    }

    /**
     * Inspects browser address bars and page contents to intercept adult/pornographic AND
     * betting/gambling websites in real-time, even when allowed VPNs are turned ON.
     */
    private fun checkAndBlockAdultWebsites(event: AccessibilityEvent, pkgName: String, combinedText: String) {
        val now = System.currentTimeMillis()
        if (now - lastAdultBlockTimestamp < 1200L) return

        val rootNode = try { rootInActiveWindow } catch (_: Exception) { null } ?: event.source
        val detectedUrl = extractUrlFromNode(rootNode)
        val candidate = if (!detectedUrl.isNullOrBlank()) detectedUrl else combinedText

        val category = AdultFilterEngine.classifyBlockedContent(candidate)
        if (category != AdultFilterEngine.BlockCategory.NONE) {
            lastAdultBlockTimestamp = now
            AdultFilterEngine.recordBlockedEvent(this, category)
            Log.w(TAG, "BLOCKED CONTENT ($category) DETECTED IN $pkgName: '$candidate'. Intercepting immediately!")

            // 1. Instantly pop back to destroy/abort webpage loading in browser
            performGlobalAction(GLOBAL_ACTION_BACK)

            // 2. Launch Content Shield Lock screen
            enforceLock(
                packageName = pkgName,
                isAdultContentBlocked = true,
                blockedUrl = candidate.take(60),
                blockedCategory = category.name
            )
        }
    }

    private fun extractUrlFromNode(root: android.view.accessibility.AccessibilityNodeInfo?): String? {
        if (root == null) return null
        val urlBarIds = listOf(
            "com.android.chrome:id/url_bar",
            "com.google.android.apps.chrome:id/url_bar",
            "com.chrome.beta:id/url_bar",
            "com.android.chrome:id/search_box_text",
            "org.mozilla.firefox:id/url_bar_title",
            "org.mozilla.firefox:id/toolbar",
            "com.microsoft.emmx:id/url_bar",
            "com.brave.browser:id/url_bar",
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.opera.browser:id/url_field",
            "com.duckduckgo.mobile.android:id/omnibarTextInput"
        )
        for (id in urlBarIds) {
            try {
                val nodes = root.findAccessibilityNodeInfosByViewId(id)
                if (!nodes.isNullOrEmpty()) {
                    for (n in nodes) {
                        val text = n.text?.toString() ?: n.contentDescription?.toString()
                        if (!text.isNullOrBlank()) {
                            return text
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    /**
     * Enforces the lock screen:
     * 1. Instantly terminates and closes the restricted app.
     * 2. Displays accessibility overlay and LockOverlayActivity.
     */
    private fun enforceLock(
        packageName: String,
        isBrowserPause48h: Boolean = false,
        isVpnRestriction: Boolean = false,
        isAdultContentBlocked: Boolean = false,
        blockedUrl: String? = null,
        blockedCategory: String = AdultFilterEngine.BlockCategory.ADULT.name
    ) {
        currentLockedPackage = packageName

        // 1. Instantly close and minimize the restricted app!
        fullyCloseApp(packageName)

        // 2. Attach Accessibility Overlay
        mainHandler.post {
            showWindowOverlay(packageName, isBrowserPause48h, isVpnRestriction, isAdultContentBlocked, blockedUrl, blockedCategory)
        }

        // 3. Launch dedicated non-dismissible LockOverlayActivity
        try {
            val intent = Intent(this, LockOverlayActivity::class.java).apply {
                putExtra(LockOverlayActivity.EXTRA_TARGET_PACKAGE, packageName)
                putExtra(LockOverlayActivity.EXTRA_IS_BROWSER_PAUSE_48H, isBrowserPause48h)
                putExtra(LockOverlayActivity.EXTRA_IS_VPN_EXTREME_RESTRICTION, isVpnRestriction)
                putExtra(LockOverlayActivity.EXTRA_IS_ADULT_CONTENT_BLOCKED, isAdultContentBlocked)
                putExtra(LockOverlayActivity.EXTRA_BLOCKED_URL, blockedUrl)
                putExtra(LockOverlayActivity.EXTRA_BLOCKED_CATEGORY, blockedCategory)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Could not launch LockOverlayActivity", e)
        }
    }

    @SuppressLint("InflateParams")
    private fun showWindowOverlay(
        packageName: String,
        isBrowserPause48h: Boolean = false,
        isVpnRestriction: Boolean = false,
        isAdultContentBlocked: Boolean = false,
        blockedUrl: String? = null,
        blockedCategory: String = AdultFilterEngine.BlockCategory.ADULT.name
    ) {
        val isBetting = blockedCategory == AdultFilterEngine.BlockCategory.BETTING.name
        if (activeOverlayView != null) {
            val title = when {
                isAdultContentBlocked && isBetting -> "BETTING / GAMBLING BLOCKED: $packageName"
                isAdultContentBlocked -> "ADULT CONTENT BLOCKED: $packageName"
                isVpnRestriction -> "EXTREME RESTRICTION: $packageName"
                isBrowserPause48h -> "Paused Browser: $packageName"
                else -> "Quarantined: $packageName"
            }
            activeOverlayView?.findViewById<TextView>(R.id.overlayTargetPackage)?.text = title
            return
        }

        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.view_overlay_lock, null)

        // Use TYPE_ACCESSIBILITY_OVERLAY which AccessibilityServices have native permission to draw!
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val tvPackage = view.findViewById<TextView>(R.id.overlayTargetPackage)
        val etMasterCode = view.findViewById<EditText>(R.id.overlayEtMasterCode)
        val tvError = view.findViewById<TextView>(R.id.overlayTvError)
        val btnAuthorize = view.findViewById<Button>(R.id.overlayBtnAuthorize)
        val btnHome = view.findViewById<Button>(R.id.overlayBtnHome)
        val tvChallenge = view.findViewById<TextView>(R.id.overlayTvChallengeHint)

        val cyclic = com.guardian.devicecontrol.manager.CyclicCapitalAuthEngine.getInstance(this)
        val challenge = cyclic.getCurrentChallenge()
        val cIndex = cyclic.getCurrentIndex() + 1
        val cTotal = com.guardian.devicecontrol.manager.CyclicCapitalAuthEngine.CAPITAL_CYCLE.size

        if (isAdultContentBlocked) {
            val label = if (isBetting) "BETTING / GAMBLING" else "ADULT CONTENT"
            val desc = if (isBetting) "Betting/gambling website" else "Explicit/adult website"
            tvPackage.text = "$label BLOCKED"
            val display = if (!blockedUrl.isNullOrBlank()) " ($blockedUrl)" else ""
            tvChallenge?.text = "🛡️ $desc restricted$display.\nDevice Guardian Gen 2 protection remains active even with VPNs ON."
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        } else if (isVpnRestriction) {
            tvPackage.text = "EXTREME RESTRICTION: $packageName"
            tvChallenge?.text = "🚫 Unauthorized VPN applications from Play Store are strictly prohibited and switched off."
            btnAuthorize.visibility = View.GONE
            etMasterCode.visibility = View.GONE
        } else if (isBrowserPause48h) {
            tvPackage.text = "Paused Browser: $packageName"
            val remMs = quotaManager.getRemainingBrowserPauseMs(packageName)
            val remH = remMs / (3600 * 1000)
            val remM = (remMs % (3600 * 1000)) / (60 * 1000)
            tvChallenge?.text = "⏸️ Browser Paused for 48 Hours (${remH}h ${remM}m left)\nEnter capital of ${challenge.country} to lift pause"
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        } else {
            tvPackage.text = "Restricted App: $packageName"
            tvChallenge?.text = "Challenge: Capital of ${challenge.country} (#$cIndex/$cTotal)"
            btnAuthorize.visibility = View.VISIBLE
            etMasterCode.visibility = View.VISIBLE
        }

        btnAuthorize.setOnClickListener {
            val enteredCode = etMasterCode.text.toString().trim()
            if (enteredCode.isEmpty()) {
                tvError.visibility = View.VISIBLE
                tvError.text = "Please enter the master passcode."
                return@setOnClickListener
            }

            if (authManager.isLockedOut()) {
                tvError.visibility = View.VISIBLE
                tvError.text = "Too many attempts. Locked out for ${authManager.getRemainingLockoutSeconds()}s."
                return@setOnClickListener
            }

            if (authManager.verifyMasterCode(enteredCode)) {
                if (isBrowserPause48h) {
                    quotaManager.liftBrowserPause(packageName)
                }
                authManager.approvePackage(packageName)
                Toast.makeText(this, "Package $packageName authorized.", Toast.LENGTH_LONG).show()
                removeOverlay()
            } else {
                tvError.visibility = View.VISIBLE
                val lockout = authManager.getRemainingLockoutSeconds()
                if (lockout > 0) {
                    tvError.text = "Security lockout: Try again in $lockout seconds."
                } else {
                    tvError.text = "Access Denied: Invalid Master Code."
                }
            }
        }

        btnHome.setOnClickListener {
            performGlobalAction(GLOBAL_ACTION_HOME)
            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                am?.killBackgroundProcesses(packageName)
            } catch (_: Exception) {}
            removeOverlay()
        }

        try {
            windowManager?.addView(view, params)
            activeOverlayView = view
            Log.i(TAG, "Quarantine overlay attached for $packageName")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach WindowManager overlay view", e)
        }
    }

    private fun removeOverlay() {
        activeOverlayView?.let {
            try {
                windowManager?.removeView(it)
                Log.i(TAG, "Quarantine overlay dismissed.")
            } catch (e: Exception) {
                Log.e(TAG, "Error removing overlay view", e)
            } finally {
                activeOverlayView = null
                currentLockedPackage = null
            }
        }
    }

    private fun hasWriteSecureSettings(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Removes Device Guardian from all Android/Samsung Accessibility shortcut target lists so
     * no floating button, nav-bar button, or volume/gesture shortcut can toggle it off.
     */
    private fun scrubAccessibilityShortcut() {
        if (!hasWriteSecureSettings()) return
        try {
            val cr = contentResolver
            val shortcutKeys = listOf(
                "accessibility_button_targets",
                "accessibility_gesture_targets",
                "accessibility_qs_targets",
                "accessibility_shortcut_target_service"
            )
            for (key in shortcutKeys) {
                val raw = android.provider.Settings.Secure.getString(cr, key)
                if (!raw.isNullOrBlank() && raw.contains(packageName)) {
                    val filtered = raw.split(":")
                        .filter { it.isNotBlank() && !it.contains(packageName) }
                        .joinToString(":")
                    android.provider.Settings.Secure.putString(cr, key, filtered.ifEmpty { null })
                    Log.i(TAG, "Scrubbed $packageName from $key")
                }
            }
            val btnTarget = android.provider.Settings.Secure.getString(cr, "accessibility_button_target_component")
            if (!btnTarget.isNullOrBlank() && btnTarget.contains(packageName)) {
                android.provider.Settings.Secure.putString(cr, "accessibility_button_target_component", null)
                Log.i(TAG, "Cleared accessibility_button_target_component")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scrubbing accessibility shortcut settings", e)
        }
    }

    /**
     * Self-healing safeguard: if WRITE_SECURE_SETTINGS is granted and the OS attempts to unbind
     * this AccessibilityService, immediately re-register it so it stays permanently ON.
     */
    private fun ensureAccessibilityServiceEnabled() {
        if (!hasWriteSecureSettings()) return
        try {
            val cr = contentResolver
            val selfComponent = "$packageName/${OverlayLockService::class.java.canonicalName}"
            val current = android.provider.Settings.Secure.getString(
                cr,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""
            val entries = current.split(":").filter { it.isNotBlank() }.toMutableList()
            if (!entries.contains(selfComponent)) {
                entries.add(selfComponent)
                android.provider.Settings.Secure.putString(
                    cr,
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    entries.joinToString(":")
                )
            }
            android.provider.Settings.Secure.putInt(
                cr,
                android.provider.Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            scrubAccessibilityShortcut()
        } catch (e: Exception) {
            Log.e(TAG, "Error self-healing Accessibility Service state", e)
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility service interrupted.")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        ensureAccessibilityServiceEnabled()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        mainHandler.removeCallbacks(dnsWatchdogRunnable)
        webServer.stop()
        removeOverlay()
        try {
            contentResolver.unregisterContentObserver(dnsSettingsObserver)
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering DNS observer", e)
        }
        try {
            unregisterReceiver(packageApprovedReceiver)
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering receiver", e)
        }
        Log.i(TAG, "OverlayLockService destroyed.")
    }
}
