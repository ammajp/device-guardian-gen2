package com.guardian.devicecontrol.receiver

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log
import android.widget.Toast

/**
 * AdminReceiver handles Device Administration and Device Owner callbacks.
 * Enforces anti-tamper security, uninstallation blocking, and system policies.
 */
class AdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "AdminReceiver"

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, AdminReceiver::class.java)
        }

        fun getDpm(context: Context): DevicePolicyManager {
            return context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        }

        fun isDeviceOwner(context: Context): Boolean {
            val dpm = getDpm(context)
            return dpm.isDeviceOwnerApp(context.packageName)
        }

        fun isAdminActive(context: Context): Boolean {
            val dpm = getDpm(context)
            return dpm.isAdminActive(getComponentName(context))
        }

        /**
         * Enforces strict anti-tamper policies:
         * 1. Blocks uninstallation of the guardian package from Settings / Google Play.
         * 2. Sets user restrictions against unauthorized modification.
         */
        fun enforceAntiTamperPolicies(context: Context) {
            val dpm = getDpm(context)
            val admin = getComponentName(context)

            if (!dpm.isDeviceOwnerApp(context.packageName)) {
                Log.w(TAG, "Device Owner privileges not active. Anti-tamper policies deferred.")
                return
            }

            try {
                // Strict uninstallation block for guardian package
                dpm.setUninstallBlocked(admin, context.packageName, true)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
                Log.i(TAG, "Uninstallation blocked for ${context.packageName}")

                // Prevent guest users or secondary users from bypassing controls
                dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_REMOVE_USER)
                
                // Disallow factory reset from UI without ADB or admin
                dpm.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                
                // Disallow safe boot bypass if supported
                dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)

                // Enforce Tamper-Proof System Private DNS + Chromium Enterprise Website & DoH Protection
                com.guardian.devicecontrol.manager.DnsProtectionManager.getInstance(context).enforceDnsLock(isAuthorizedChange = true)

                // Guarantee all MFS, banking, payment, and exempt apps remain completely unblocked
                com.guardian.devicecontrol.manager.AdminAuthManager.getInstance(context).ensureFinancialAndExemptAppsUnblocked()
                com.guardian.devicecontrol.manager.UsageQuotaManager.getInstance(context).clearExemptBrowserPauses()

                Log.i(TAG, "Anti-tamper and Website Protection policies successfully applied.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to apply anti-tamper policies", e)
            }
        }

        /**
         * Lifts uninstallation restrictions for Device Guardian when authorized
         * (e.g. after completing the 500 English Analogy Challenge).
         */
        fun allowTemporaryUninstall(context: Context) {
            val dpm = getDpm(context)
            val admin = getComponentName(context)
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                try {
                    dpm.setUninstallBlocked(admin, context.packageName, false)
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
                    Log.i(TAG, "Temporary uninstall permission granted.")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear uninstall restrictions", e)
                }
            }
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device Administrator successfully enabled.")
        enforceAntiTamperPolicies(context)
        Toast.makeText(context, "Guardian Device Administrator Activated", Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.w(TAG, "WARNING: Device Administrator has been deactivated.")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        try {
            val lockdownIntent = Intent(context, com.guardian.devicecontrol.ui.LockdownStaticActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            context.startActivity(lockdownIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Error launching LockdownStaticActivity on disable request", e)
        }
        return "SECURITY ALERT: Device Guardian administrative access is locked ON. Enter Master PIN to proceed."
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Profile provisioning completed. Enforcing Device Owner protections.")
        enforceAntiTamperPolicies(context)
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Log.i(TAG, "Lock task mode entered by $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        super.onLockTaskModeExiting(context, intent)
        Log.i(TAG, "Lock task mode exited.")
    }
}
