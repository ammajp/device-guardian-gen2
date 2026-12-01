package com.guardian.devicecontrol.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.guardian.devicecontrol.manager.AdminAuthManager

/**
 * AppApprovalReceiver implements the Remote Allowance Protocol.
 * Receives remote administrative payloads sent via ADB or remote device broadcasts:
 *
 * adb shell am broadcast -a com.app.ACTION_APPROVE_PACKAGE --es pkg "<target_package>" --es code "<admin_passcode>"
 */
class AppApprovalReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AppApprovalReceiver"

        // Administrative broadcast actions
        const val ACTION_APPROVE_PACKAGE = "com.app.ACTION_APPROVE_PACKAGE"
        const val ACTION_APPROVE_PACKAGE_INTERNAL = "com.guardian.devicecontrol.ACTION_APPROVE_PACKAGE"
        const val ACTION_QUARANTINE_PACKAGE = "com.app.ACTION_QUARANTINE_PACKAGE"
        const val ACTION_QUARANTINE_PACKAGE_INTERNAL = "com.guardian.devicecontrol.ACTION_QUARANTINE_PACKAGE"
        const val ACTION_PAUSE_BROWSER = "com.app.ACTION_PAUSE_BROWSER"
        const val ACTION_PAUSE_BROWSER_INTERNAL = "com.guardian.devicecontrol.ACTION_PAUSE_BROWSER"
        const val ACTION_UNPAUSE_BROWSER = "com.app.ACTION_UNPAUSE_BROWSER"
        const val ACTION_UNPAUSE_BROWSER_INTERNAL = "com.guardian.devicecontrol.ACTION_UNPAUSE_BROWSER"
        const val ACTION_ENFORCE_PROTECTION = "com.guardian.devicecontrol.ACTION_ENFORCE_PROTECTION"
        const val ACTION_SET_PROTECTED_DNS = "com.guardian.devicecontrol.ACTION_SET_PROTECTED_DNS"

        // Broadcast extras
        const val EXTRA_PKG = "pkg"
        const val EXTRA_CODE = "code"
        const val EXTRA_HOST = "host"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "Received admin command action: $action")

        val targetPackage = intent.getStringExtra(EXTRA_PKG)
        val adminCode = intent.getStringExtra(EXTRA_CODE)

        val requiresPkg = action != ACTION_SET_PROTECTED_DNS && action != ACTION_ENFORCE_PROTECTION
        if (requiresPkg && targetPackage.isNullOrBlank()) {
            val err = "REJECTED: Missing extra parameter '--es pkg <package_name>'"
            Log.e(TAG, err)
            resultCode = Activity.RESULT_CANCELED
            resultData = err
            return
        }

        if (adminCode.isNullOrBlank()) {
            val err = "REJECTED: Missing extra parameter '--es code <admin_passcode>'"
            Log.e(TAG, err)
            resultCode = Activity.RESULT_CANCELED
            resultData = err
            return
        }

        val authManager = AdminAuthManager.getInstance(context)

        // Strict authentication check
        if (!authManager.verifyMasterCode(adminCode)) {
            val remainingLockout = authManager.getRemainingLockoutSeconds()
            val err = if (remainingLockout > 0) {
                "REJECTED: Authentication throttled. Brute-force lockout active for $remainingLockout seconds."
            } else {
                "REJECTED: Invalid master admin code."
            }
            Log.w(TAG, "Security alert: $err for target $targetPackage")
            resultCode = 401
            resultData = err
            return
        }

        when (action) {
            ACTION_APPROVE_PACKAGE, ACTION_APPROVE_PACKAGE_INTERNAL -> {
                val pkg = targetPackage ?: return
                Log.i(TAG, "Authenticated remote unlock approved for package: $pkg")
                val success = authManager.approvePackage(pkg)
                if (success) {
                    val msg = "SUCCESS: Package '$pkg' has been approved and unsuspended."
                    Log.i(TAG, msg)
                    resultCode = Activity.RESULT_OK
                    resultData = msg
                } else {
                    val err = "FAILED: Could not approve package '$pkg'."
                    Log.e(TAG, err)
                    resultCode = 500
                    resultData = err
                }
            }

            ACTION_QUARANTINE_PACKAGE, ACTION_QUARANTINE_PACKAGE_INTERNAL -> {
                val pkg = targetPackage ?: return
                Log.i(TAG, "Authenticated remote quarantine command for package: $pkg")
                val success = authManager.quarantinePackage(pkg)
                if (success) {
                    val msg = "SUCCESS: Package '$pkg' has been quarantined and suspended."
                    Log.i(TAG, msg)
                    resultCode = Activity.RESULT_OK
                    resultData = msg
                } else {
                    val err = "FAILED: Could not quarantine package '$pkg'."
                    Log.e(TAG, err)
                    resultCode = 500
                    resultData = err
                }
            }

            ACTION_PAUSE_BROWSER, ACTION_PAUSE_BROWSER_INTERNAL -> {
                val pkg = targetPackage ?: return
                Log.i(TAG, "Authenticated remote pause browser command: $pkg")
                val quotaManager = com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(context)
                if (pkg.equals("ALL", ignoreCase = true)) {
                    quotaManager.pauseAllInstalledBrowsers()
                    val msg = "SUCCESS: All installed browsers paused for 48 hours."
                    Log.i(TAG, msg)
                    resultCode = Activity.RESULT_OK
                    resultData = msg
                } else {
                    quotaManager.pauseBrowserFor48Hours(pkg)
                    val msg = "SUCCESS: Browser '$pkg' paused for 48 hours."
                    Log.i(TAG, msg)
                    resultCode = Activity.RESULT_OK
                    resultData = msg
                }
            }

            ACTION_UNPAUSE_BROWSER, ACTION_UNPAUSE_BROWSER_INTERNAL -> {
                val pkg = targetPackage ?: return
                Log.i(TAG, "Authenticated remote unpause browser command: $pkg")
                val quotaManager = com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(context)
                quotaManager.liftBrowserPause(pkg)
                authManager.approvePackage(pkg)
                val msg = "SUCCESS: Browser '$pkg' pause lifted."
                Log.i(TAG, msg)
                resultCode = Activity.RESULT_OK
                resultData = msg
            }

            ACTION_ENFORCE_PROTECTION -> {
                Log.i(TAG, "Authenticated remote enforce protection command")
                AdminReceiver.enforceAntiTamperPolicies(context)
                com.guardian.devicecontrol.manager.DnsProtectionManager.getInstance(context).enforceDnsLock(isAuthorizedChange = true)
                val msg = "SUCCESS: Website protection, Locked Private DNS, and Enterprise rules applied."
                Log.i(TAG, msg)
                resultCode = Activity.RESULT_OK
                resultData = msg
            }

            ACTION_SET_PROTECTED_DNS -> {
                val host = intent.getStringExtra(EXTRA_HOST)?.trim()
                if (host.isNullOrBlank()) {
                    val err = "REJECTED: Missing extra parameter '--es host <dns_hostname>'"
                    Log.e(TAG, err)
                    resultCode = Activity.RESULT_CANCELED
                    resultData = err
                } else if (com.guardian.devicecontrol.manager.DnsProtectionManager.getInstance(context).setLockedDnsHost(host)) {
                    val msg = "SUCCESS: Protected Private DNS locked to '$host'."
                    Log.i(TAG, msg)
                    resultCode = Activity.RESULT_OK
                    resultData = msg
                } else {
                    val err = "REJECTED: Invalid or unfiltered DNS hostname '$host'."
                    Log.w(TAG, err)
                    resultCode = 400
                    resultData = err
                }
            }

            else -> {
                Log.w(TAG, "Unknown action: $action")
                resultCode = Activity.RESULT_CANCELED
                resultData = "Unknown administrative action: $action"
            }
        }
    }
}
