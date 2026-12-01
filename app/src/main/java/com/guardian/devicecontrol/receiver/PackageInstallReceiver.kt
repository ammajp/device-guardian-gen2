package com.guardian.devicecontrol.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.guardian.devicecontrol.manager.AdminAuthManager

/**
 * PackageInstallReceiver listens for new app installations (Play Store, sideloading, ADB).
 * Automatically intercepts and places newly installed packages into strict quarantine/suspension.
 */
class PackageInstallReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PackageInstallReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "Received package action: $action")

        if (action == Intent.ACTION_PACKAGE_ADDED ||
            action == Intent.ACTION_PACKAGE_INSTALL ||
            action == Intent.ACTION_PACKAGE_REPLACED
        ) {
            val uri = intent.data ?: return
            val packageName = uri.schemeSpecificPart ?: return

            // Never quarantine the guardian app itself
            if (packageName == context.packageName) {
                Log.d(TAG, "Self-update or install detected; skipping quarantine.")
                return
            }

            val authManager = AdminAuthManager.getInstance(context)
            val quotaManager = com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(context)

            // Refresh MFS/Banking label cache so newly installed financial apps are exempted immediately
            authManager.refreshFinancialPackagesCache()

            // Skip exempt system packages (including all MFS, banking, payment, biometrics, Play Services) or approved packages
            if (authManager.isExemptSystemPackage(packageName) || authManager.isPackageApproved(packageName)) {
                Log.i(TAG, "Package $packageName is exempt or pre-approved. Bypassing quarantine.")
                return
            }

            // 1. Extreme VPN Restriction:
            // All VPN apps except TunnelBear are strictly blocked & quarantined instantly upon installation!
            if (quotaManager.isRestrictedVpn(packageName)) {
                Log.e(TAG, "UNAUTHORIZED VPN DETECTED ON INSTALL: $packageName. Enforcing extreme restriction.")
                authManager.quarantinePackage(packageName)
                return
            }

            // 2. Browser Download Rule:
            // - Chrome: Allowed with 24h scenario (never auto-paused or blocked).
            // - ALL Other Downloaded Browsers (Brave, Edge, Opera, Firefox, etc.): Blocked & paused instantly!
            if (quotaManager.isBrowser(packageName)) {
                if (quotaManager.isChrome(packageName)) {
                    Log.i(TAG, "Chrome detected ($packageName). Bypassing quarantine.")
                    authManager.approvePackage(packageName)
                    return
                } else {
                    Log.w(TAG, "DOWNLOADED BROWSER INSTALLED: $packageName. Pausing instantly for 48 hours and quarantining!")
                    quotaManager.pauseBrowserFor48Hours(packageName)
                    authManager.quarantinePackage(packageName)
                    return
                }
            }

            // Immediately quarantine and suspend package
            val isReplacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            Log.i(TAG, "New app installation detected: $packageName (replacing=$isReplacing). Quarantining by default.")

            val success = authManager.quarantinePackage(packageName)
            if (success) {
                Log.i(TAG, "Package $packageName is quarantined and suspended by policy.")
            } else {
                Log.w(TAG, "Failed to quarantine package $packageName.")
            }
        }
    }
}
