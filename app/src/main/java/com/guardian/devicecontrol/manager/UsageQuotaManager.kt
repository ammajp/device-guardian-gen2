package com.guardian.devicecontrol.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log

/**
 * UsageQuotaManager enforces:
 * 1. Pure App Locker mode (Wellbeing time-spent tracking completely removed).
 * 2. Chrome Policy: 24-hour daily usage scenario. NEVER automatically paused on this device.
 * 3. Browser Policy: Mozilla Firefox is explicitly allowed. ALL other downloaded browsers
 *    (APK or Play Store / Galaxy Store) are paused instantly for 48 hours upon detection.
 * 4. DPM package suspension when Device Owner is active.
 */
class UsageQuotaManager private constructor(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "UsageQuotaManager"
        private const val PREFS_NAME = "guardian_usage_quota_prefs"

        // 48-Hour Instant Browser Pause Rule (applied to non-Mozilla browser downloads)
        const val BROWSER_PAUSE_48H_MS = 48 * 60 * 60 * 1000L // 48 hours
        private const val PREFIX_BROWSER_PAUSE_48H = "browser_pause_48h_expiry_"
        private const val PREFIX_BROWSER_INITIAL_48H_DONE = "browser_initial_48h_done_"
        private const val KEY_CHROME_MANUALLY_PAUSED = "chrome_manually_paused"
        private const val KEY_MOZILLA_MANUALLY_PAUSED = "mozilla_manually_paused"
        private const val KEY_ALLOWED_VPN_PACKAGES = "allowed_vpn_packages"

        private val DEFAULT_ALLOWED_VPNS = setOf(
            "com.tunnelbear.android",
            "com.cloudflare.onedotonedotonedotone",
            "com.tailscale.ipn",
            "com.opera.max.oem"
        )

        // Known Browser Package Signatures
        private val KNOWN_BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "org.mozilla.focus",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.duckduckgo.mobile.android",
            "com.UCMobile.intl",
            "com.uc.browser.en",
            "mark.via.gp",
            "org.torproject.torbrowser",
            "com.coloros.browser",
            "com.heytap.browser",
            "com.vivo.browser",
            "com.huawei.browser",
            "com.google.android.apps.chrome"
        )

        private val BROWSER_SEGMENT_REGEX = Regex(
            "(^|[._-])(tor|via|edge|opera|kiwi|dolphin|vivaldi)([._-]|$)",
            RegexOption.IGNORE_CASE
        )

        @Volatile
        private var instance: UsageQuotaManager? = null

        fun getInstance(context: Context): UsageQuotaManager {
            return instance ?: synchronized(this) {
                instance ?: UsageQuotaManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val dpm: DevicePolicyManager by lazy {
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }

    private val adminComponent: ComponentName by lazy {
        ComponentName(context.packageName, "com.guardian.devicecontrol.receiver.AdminReceiver")
    }

    private fun suspendViaDpm(packageName: String, suspend: Boolean) {
        try {
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), suspend)
                if (failed.isEmpty()) {
                    Log.i(TAG, "DPM setPackagesSuspended($packageName, $suspend) succeeded.")
                } else {
                    Log.w(TAG, "DPM setPackagesSuspended failed for: ${failed.joinToString()}")
                }
            } else {
                Log.w(TAG, "Device Owner not active; DPM pause unavailable.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error setting DPM suspension for $packageName", e)
        }
    }

    /**
     * Dynamically identifies if a package is a web browser.
     * Checks known signatures, segment-safe package keywords, and queries the system for generic HTTPS intent handlers.
     */
    fun isBrowser(packageName: String): Boolean {
        if (packageName == context.packageName) return false
        // Financial, MFS, and exempt system/payment helper apps are NEVER browsers
        if (AdminAuthManager.getInstance(context).isExemptSystemPackage(packageName)) return false
        if (KNOWN_BROWSER_PACKAGES.contains(packageName)) return true
        if (packageName.contains("browser", ignoreCase = true) ||
            packageName.contains("chrome", ignoreCase = true) ||
            packageName.contains("firefox", ignoreCase = true) ||
            packageName.contains("brave", ignoreCase = true) ||
            packageName.contains("duckduckgo", ignoreCase = true) ||
            packageName.contains("ucmobile", ignoreCase = true) ||
            packageName.contains("torbrowser", ignoreCase = true) ||
            packageName.contains("operamini", ignoreCase = true) ||
            BROWSER_SEGMENT_REGEX.containsMatchIn(packageName)
        ) {
            return true
        }

        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                `package` = packageName
            }
            val matches = context.packageManager.queryIntentActivities(intent, 0)
            if (matches.isNotEmpty()) return true
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving browser intent for $packageName", e)
        }

        return false
    }

    /**
     * Checks if package is Google Chrome.
     * POLICY: Chrome is given a 24-hour daily usage scenario and is NEVER automatically paused.
     */
    fun isChrome(packageName: String): Boolean {
        return packageName == "com.android.chrome" ||
               packageName == "com.google.android.apps.chrome" ||
               packageName == "com.chrome.beta" ||
               packageName == "com.chrome.dev" ||
               packageName == "com.chrome.canary"
    }

    /**
     * Checks if package is Mozilla Firefox.
     * POLICY: Mozilla Firefox is explicitly allowed for download and usage.
     */
    fun isMozilla(packageName: String): Boolean {
        return packageName == "org.mozilla.firefox" ||
               packageName == "org.mozilla.fenix" ||
               packageName == "org.mozilla.firefox_beta" ||
               packageName == "org.mozilla.focus" ||
               packageName.contains("mozilla", ignoreCase = true)
    }

    /**
     * Determines whether a newly downloaded or detected browser should be automatically blocked.
     * POLICY:
     * - Chrome: ALLOWED with 24-hour scenario (never auto-paused or blocked).
     * - ALL other downloaded browsers (Play Store, Galaxy Store, or APK sideloaded): BLOCKED & PAUSED!
     */
    fun shouldBlockDownloadedBrowser(packageName: String): Boolean {
        if (!isBrowser(packageName)) return false
        if (isChrome(packageName)) return false
        return true
    }

    /**
     * Returns the current set of allowed VPN package names.
     */
    @Synchronized
    fun getAllowedVpnPackages(): Set<String> {
        return prefs.getStringSet(KEY_ALLOWED_VPN_PACKAGES, DEFAULT_ALLOWED_VPNS)
            ?: DEFAULT_ALLOWED_VPNS
    }

    @Synchronized
    fun allowVpnPackage(packageName: String) {
        val current = getAllowedVpnPackages().toMutableSet()
        current.add(packageName.lowercase())
        prefs.edit().putStringSet(KEY_ALLOWED_VPN_PACKAGES, current).apply()
        AdminAuthManager.getInstance(context).approvePackage(packageName)
    }

    @Synchronized
    fun revokeVpnPackage(packageName: String) {
        val current = getAllowedVpnPackages().toMutableSet()
        current.remove(packageName.lowercase())
        prefs.edit().putStringSet(KEY_ALLOWED_VPN_PACKAGES, current).apply()
    }

    /**
     * Checks if a package is an allowed/existing VPN on this device.
     * Allowed VPNs can operate while Device Guardian continues blocking
     * porn, betting, and DNS tampering above the VPN tunnel.
     */
    fun isAllowedVpn(packageName: String): Boolean {
        val lower = packageName.lowercase()
        val allowed = getAllowedVpnPackages()
        return allowed.contains(lower) || lower.startsWith("com.tunnelbear.") && allowed.contains("com.tunnelbear.android")
    }

    /**
     * Identifies if a package is an unauthorized VPN application downloaded from Play Store.
     * All VPN apps EXCEPT TunnelBear, WARP, Tailscale, and Samsung Max are subjected
     * to extreme restriction and switched off immediately.
     */
    fun isRestrictedVpn(packageName: String): Boolean {
        if (packageName == context.packageName) return false
        if (AdminAuthManager.getInstance(context).isExemptSystemPackage(packageName)) return false
        if (isAllowedVpn(packageName)) return false

        val lower = packageName.lowercase()

        // Known Play Store VPN signatures to block
        val blockedVpns = setOf(
            "com.nordvpn.android",
            "com.expressvpn.vpn",
            "ch.protonvpn.android",
            "com.surfshark.vpnclient.android",
            "de.mobileconcepts.cyberghost",
            "com.privateinternetaccess.android",
            "com.windscribe.vpn",
            "hotspotshield.android.vpn",
            "free.vpn.unblock.proxy.turbovpn",
            "com.vpn.powervpn",
            "com.freevpn.android",
            "com.jrzheng.supervpnfree",
            "com.fast.free.unblock.thunder.vpn",
            "com.vpn.free.hotspot.secure.vpn",
            "net.openvpn.openvpn",
            "de.blinkt.openvpn",
            "com.wireguard.android",
            "com.psiphon3",
            "com.psiphon3.subscription",
            "com.adguard.vpn",
            "net.mullvad.mullvadvpn",
            "com.freevpnintouch",
            "org.hola",
            "com.speedify.speedifyandroid",
            "com.privadovpn.android",
            "com.fastvpn.free",
            "com.github.kr328.clash",
            "com.v2ray.ang"
        )
        if (blockedVpns.contains(lower)) return true

        if (lower.contains("vpn") ||
            lower.contains("wireguard") ||
            lower.contains("openvpn") ||
            lower.contains("shadowsocks") ||
            lower.contains("v2ray") ||
            lower.contains("clash")
        ) {
            if (!lower.startsWith("com.android.") &&
                !lower.startsWith("android.") &&
                !lower.startsWith("com.google.android.") &&
                !lower.startsWith("com.samsung.") &&
                !lower.startsWith("com.sec.") &&
                !lower.startsWith("com.knox.")
            ) {
                return true
            }
        }

        // Service check: Inspect whether any declared service requires BIND_VPN_SERVICE
        try {
            val pm = context.packageManager
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SERVICES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SERVICES)
            }
            packageInfo.services?.forEach { serviceInfo ->
                if (serviceInfo.permission == "android.permission.BIND_VPN_SERVICE") {
                    return true
                }
            }
        } catch (_: Exception) {}

        return false
    }

    // ==========================================
    // 48-Hour Instant Browser Pause Management
    // ==========================================

    /**
     * Pauses a browser for 48 hours (or custom duration).
     * Note: Chrome is NEVER automatically paused on this device unless manually ordered (isManual=true).
     */
    @Synchronized
    fun pauseBrowserFor48Hours(packageName: String, durationMs: Long = BROWSER_PAUSE_48H_MS, isManual: Boolean = false) {
        // Never automatically pause Chrome on this phone!
        if (isChrome(packageName) && !isManual) {
            Log.i(TAG, "Skipping auto-pause for Chrome: Chrome has 24h scenario and is never auto-paused.")
            return
        }

        if (isChrome(packageName) && isManual) {
            prefs.edit().putBoolean(KEY_CHROME_MANUALLY_PAUSED, true).apply()
        }

        val expiry = System.currentTimeMillis() + durationMs
        prefs.edit()
            .putLong(PREFIX_BROWSER_PAUSE_48H + packageName, expiry)
            .putBoolean(PREFIX_BROWSER_INITIAL_48H_DONE + packageName, true)
            .apply()

        suspendViaDpm(packageName, true)
        Log.w(TAG, "BROWSER PAUSED: '$packageName' paused for 48 hours (until $expiry).")
    }

    /**
     * Checks if a browser is currently in an active 48-hour pause.
     * Chrome is NEVER automatically paused.
     */
    @Synchronized
    fun isBrowserPaused48h(packageName: String): Boolean {
        if (isChrome(packageName)) {
            val manuallyPaused = prefs.getBoolean(KEY_CHROME_MANUALLY_PAUSED, false)
            if (!manuallyPaused) return false
        }

        // Mozilla is never paused unless manually requested
        if (isMozilla(packageName)) {
            val manuallyPaused = prefs.getBoolean(KEY_MOZILLA_MANUALLY_PAUSED, false)
            if (!manuallyPaused) return false
        }

        val expiry = prefs.getLong(PREFIX_BROWSER_PAUSE_48H + packageName, 0L)
        val now = System.currentTimeMillis()
        if (now < expiry) {
            return true
        }
        // If expired, ensure it's unsuspended
        if (expiry > 0L && now >= expiry) {
            prefs.edit().remove(PREFIX_BROWSER_PAUSE_48H + packageName).apply()
            suspendViaDpm(packageName, false)
        }
        return false
    }

    /**
     * Returns remaining pause milliseconds for this browser.
     */
    @Synchronized
    fun getRemainingBrowserPauseMs(packageName: String): Long {
        val expiry = prefs.getLong(PREFIX_BROWSER_PAUSE_48H + packageName, 0L)
        val diff = expiry - System.currentTimeMillis()
        return if (diff > 0L) diff else 0L
    }

    /**
     * Lifts the 48-hour pause early (via administrative override).
     */
    @Synchronized
    fun liftBrowserPause(packageName: String) {
        if (isChrome(packageName)) {
            prefs.edit().putBoolean(KEY_CHROME_MANUALLY_PAUSED, false).apply()
        }
        if (isMozilla(packageName)) {
            prefs.edit().putBoolean(KEY_MOZILLA_MANUALLY_PAUSED, false).apply()
        }
        prefs.edit().remove(PREFIX_BROWSER_PAUSE_48H + packageName).apply()
        suspendViaDpm(packageName, false)
        Log.i(TAG, "Browser '$packageName' pause lifted by administrator.")
    }

    /**
     * Checks whether this browser was already subjected to its initial 48-hour pause upon discovery.
     */
    fun hasBrowserServedInitial48h(packageName: String): Boolean {
        if (isChrome(packageName) || isMozilla(packageName)) return true
        return prefs.getBoolean(PREFIX_BROWSER_INITIAL_48H_DONE + packageName, false)
    }

    /**
     * Finds and pauses non-exempt browsers on the device for 48 hours.
     * Automatically preserves Chrome and Mozilla Firefox.
     */
    @Synchronized
    fun pauseAllInstalledBrowsers(includeChrome: Boolean = false) {
        val pm = context.packageManager
        val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        for (app in installed) {
            if (app.packageName != context.packageName && isBrowser(app.packageName)) {
                if (isChrome(app.packageName) && !includeChrome) continue
                if (isMozilla(app.packageName)) continue
                pauseBrowserFor48Hours(app.packageName)
            }
        }
    }

    /**
     * Lifts any accidentally stored 48-hour pause on exempt/financial/system packages.
     */
    @Synchronized
    fun clearExemptBrowserPauses() {
        val authManager = AdminAuthManager.getInstance(context)
        val keys = prefs.all.keys.toList()
        val editor = prefs.edit()
        var changed = false
        for (key in keys) {
            if (key.startsWith(PREFIX_BROWSER_PAUSE_48H)) {
                val pkg = key.removePrefix(PREFIX_BROWSER_PAUSE_48H)
                if (authManager.isExemptSystemPackage(pkg)) {
                    editor.remove(key)
                    editor.remove(PREFIX_BROWSER_INITIAL_48H_DONE + pkg)
                    suspendViaDpm(pkg, false)
                    changed = true
                    Log.i(TAG, "Cleared accidental browser pause on exempt package: $pkg")
                }
            }
        }
        if (changed) editor.apply()
    }

    // Wellbeing time-spent tracking completely removed. Pure App Locker mode active.
    fun getDailyBrowserUsageMs(): Long = 0L
    fun isBrowserLockedOut(): Boolean = false
    fun getRemainingBrowserLockoutMs(): Long = 0L
    fun recordBrowserUsage(durationMs: Long) {}
    fun unlockBrowserLockoutEarly() {}
    fun isAppLockedOut(packageName: String): Boolean = false
    fun recordAppUsage(packageName: String, durationMs: Long) {}
}
