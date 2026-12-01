package com.guardian.devicecontrol.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.util.Log

/**
 * DnsProtectionManager (Gen 2) enforces tamper-proof DNS configuration across three layers:
 * 1. Device Owner DPM Private DNS host lock + DISALLOW_CONFIG_PRIVATE_DNS user restriction.
 * 2. Settings.Global watchdog via WRITE_SECURE_SETTINGS to immediately revert unauthorized changes.
 * 3. Accessibility UI inspection helper to block opening Private DNS / Chrome Secure DNS settings.
 *
 * Defaults to AdGuard Family DNS (family.adguard-dns.com) which blocks ads, trackers,
 * malware, and adult content across apps and browsers. Admins can switch to a custom
 * NextDNS or Control D DoT hostname to add category-level betting/gambling DNS blocking.
 */
class DnsProtectionManager private constructor(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var isApplyingInternalUpdate = false

    companion object {
        private const val TAG = "DnsProtectionManager"
        private const val PREFS_NAME = "guardian_dns_protection_prefs"

        private const val KEY_DNS_LOCK_ENABLED = "dns_lock_enabled"
        private const val KEY_LOCKED_DNS_HOST = "locked_dns_host"
        private const val KEY_DNS_TAMPER_COUNT = "dns_tamper_count"
        private const val KEY_LAST_TAMPER_TS = "last_dns_tamper_ts"

        const val PRESET_ADGUARD_FAMILY = "family.adguard-dns.com"
        const val PRESET_CLOUDFLARE_FAMILY = "family.cloudflare-dns.com"
        const val PRESET_CONTROLD_FAMILY = "family.freedns.controld.com"

        const val DEFAULT_DNS_HOST = PRESET_ADGUARD_FAMILY

        private val HOST_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

        // Unfiltered public DNS hosts that would bypass family/ad protection if set
        private val UNFILTERED_BYPASS_HOSTS = setOf(
            "dns.google",
            "8.8.8.8",
            "8.8.4.4",
            "1dot1dot1dot1.cloudflare-dns.com",
            "cloudflare-dns.com",
            "one.one.one.one",
            "1.1.1.1",
            "dns.quad9.net",
            "dns.adguard-dns.com" // unfiltered ad-only (allows adult)
        )

        @Volatile
        private var instance: DnsProtectionManager? = null

        fun getInstance(context: Context): DnsProtectionManager {
            return instance ?: synchronized(this) {
                instance ?: DnsProtectionManager(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Validates a DNS-over-TLS hostname (pure helper for unit tests and input validation).
         */
        fun isValidProtectedDnsHost(rawHost: String?): Boolean {
            if (rawHost.isNullOrBlank()) return false
            val host = rawHost.trim().lowercase()
            if (host.contains("://") || host.contains("/") || host.contains(" ")) return false
            if (UNFILTERED_BYPASS_HOSTS.contains(host)) return false
            if (host == "localhost" || host.endsWith(".local")) return false
            return HOST_REGEX.matches(host)
        }

        /**
         * Detects if a Settings or Browser screen is attempting to modify DNS settings.
         */
        fun isDnsTamperUiScreen(pkgName: String, combinedText: String): Boolean {
            if (combinedText.isBlank()) return false
            val lower = combinedText.lowercase()
            val pkgLower = pkgName.lowercase()

            val isSettingsContext = pkgLower.contains("settings") ||
                pkgLower.contains("connectivity") ||
                pkgLower.contains("network") ||
                pkgLower.contains("securitycenter")

            if (isSettingsContext) {
                if (lower.contains("private dns") ||
                    lower.contains("private_dns") ||
                    lower.contains("configure private dns") ||
                    lower.contains("private dns provider") ||
                    lower.contains("select private dns mode")
                ) {
                    return true
                }

                // Wi-Fi static IP / manual DNS modification screen
                if ((lower.contains("dns 1") || lower.contains("dns 2")) &&
                    (lower.contains("ip settings") || lower.contains("static") || lower.contains("gateway"))
                ) {
                    return true
                }
            }

            val isBrowserContext = pkgLower.contains("chrome") ||
                pkgLower.contains("firefox") ||
                pkgLower.contains("mozilla") ||
                pkgLower.contains("brave") ||
                pkgLower.contains("emmx") ||
                pkgLower.contains("opera") ||
                pkgLower.contains("sbrowser")

            if (isBrowserContext) {
                if (lower.contains("use secure dns") ||
                    lower.contains("secure dns") ||
                    lower.contains("choose another provider") && lower.contains("dns") ||
                    lower.contains("dns-over-https") ||
                    lower.contains("dns over https")
                ) {
                    return true
                }
            }

            return false
        }
    }

    fun isDnsLockEnabled(): Boolean {
        return prefs.getBoolean(KEY_DNS_LOCK_ENABLED, true)
    }

    fun getLockedDnsHost(): String {
        val saved = prefs.getString(KEY_LOCKED_DNS_HOST, DEFAULT_DNS_HOST)
        return if (isValidProtectedDnsHost(saved)) saved!!.trim().lowercase() else DEFAULT_DNS_HOST
    }

    fun getDohTemplateUrl(): String {
        return "https://${getLockedDnsHost()}/dns-query"
    }

    fun getDnsTamperCount(): Int {
        return prefs.getInt(KEY_DNS_TAMPER_COUNT, 0)
    }

    /**
     * Updates the locked Private DNS hostname (admin-authorized) and re-applies system locks.
     */
    @Synchronized
    fun setLockedDnsHost(rawHost: String): Boolean {
        val cleaned = rawHost.trim().lowercase()
        if (!isValidProtectedDnsHost(cleaned)) {
            Log.w(TAG, "Rejected invalid or unfiltered DNS host: '$rawHost'")
            return false
        }
        prefs.edit()
            .putString(KEY_LOCKED_DNS_HOST, cleaned)
            .putBoolean(KEY_DNS_LOCK_ENABLED, true)
            .apply()
        enforceDnsLock(isAuthorizedChange = true)
        return true
    }

    /**
     * Enables or disables DNS change lock (admin-authorized).
     */
    @Synchronized
    fun setDnsLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DNS_LOCK_ENABLED, enabled).apply()
        if (enabled) {
            enforceDnsLock(isAuthorizedChange = true)
        } else {
            clearDpmDnsRestriction()
        }
    }

    /**
     * Enforces locked Private DNS across Device Owner DPM and Settings.Global.
     * Returns true if unauthorized drift/tampering was detected and reverted.
     */
    @Synchronized
    fun enforceDnsLock(isAuthorizedChange: Boolean = false): Boolean {
        if (!isDnsLockEnabled()) return false
        if (isApplyingInternalUpdate && !isAuthorizedChange) return false

        val targetHost = getLockedDnsHost()
        var tamperDetected = false

        isApplyingInternalUpdate = true
        try {
            // Layer 1: Device Owner DPM lock (Android 10+)
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = ComponentName(context, "com.guardian.devicecontrol.receiver.AdminReceiver")
            if (dpm != null && dpm.isDeviceOwnerApp(context.packageName)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        val mode = dpm.getGlobalPrivateDnsMode(admin)
                        val host = dpm.getGlobalPrivateDnsHost(admin)
                        if (mode != DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME ||
                            !targetHost.equals(host, ignoreCase = true)
                        ) {
                            dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, targetHost)
                        }
                        dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error enforcing DPM Private DNS lock", e)
                    }
                }
            }

            // Layer 2: Settings.Global self-healing via WRITE_SECURE_SETTINGS
            if (hasWriteSecureSettings()) {
                val cr = context.contentResolver
                val currentMode = Settings.Global.getString(cr, "private_dns_mode")
                val currentHost = Settings.Global.getString(cr, "private_dns_specifier")

                if (currentMode != "hostname" || !targetHost.equals(currentHost, ignoreCase = true)) {
                    if (!isAuthorizedChange && currentMode != null) {
                        tamperDetected = true
                        recordTamperAttempt()
                        Log.w(TAG, "DNS TAMPER DETECTED: mode=$currentMode host=$currentHost -> Reverting to $targetHost")
                    }
                    Settings.Global.putString(cr, "private_dns_mode", "hostname")
                    Settings.Global.putString(cr, "private_dns_specifier", targetHost)
                }
            }

            // Layer 3: Sync Chromium Enterprise DoH policies
            AdultFilterEngine.applyChromeEnterpriseProtection(context)
        } catch (e: Exception) {
            Log.e(TAG, "Failed enforcing DNS lock", e)
        } finally {
            isApplyingInternalUpdate = false
        }

        return tamperDetected
    }

    private fun clearDpmDnsRestriction() {
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
            val admin = ComponentName(context, "com.guardian.devicecontrol.receiver.AdminReceiver")
            if (dpm.isDeviceOwnerApp(context.packageName) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing DPM DNS restriction", e)
        }
    }

    fun recordTamperAttempt() {
        val next = getDnsTamperCount() + 1
        prefs.edit()
            .putInt(KEY_DNS_TAMPER_COUNT, next)
            .putLong(KEY_LAST_TAMPER_TS, System.currentTimeMillis())
            .apply()
    }

    fun hasWriteSecureSettings(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
