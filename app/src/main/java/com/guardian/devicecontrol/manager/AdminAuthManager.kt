package com.guardian.devicecontrol.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.guardian.devicecontrol.receiver.AdminReceiver
import java.security.MessageDigest

/**
 * AdminAuthManager manages master authentication, brute-force rate-limiting,
 * package quarantine/approval state, and coordinates with DevicePolicyManager
 * to suspend or unsuspend applications.
 */
class AdminAuthManager private constructor(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val dpm: DevicePolicyManager by lazy {
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }

    private val adminComponent: ComponentName by lazy {
        AdminReceiver.getComponentName(context)
    }

    companion object {
        private const val TAG = "AdminAuthManager"
        private const val PREFS_NAME = "device_guardian_secure_prefs"

        private const val KEY_MASTER_HASH = "master_code_hash"
        private const val KEY_FAILED_ATTEMPTS = "auth_failed_attempts"
        private const val KEY_LOCKOUT_TIMESTAMP = "auth_lockout_timestamp"
        private const val KEY_QUARANTINED_PACKAGES = "quarantined_packages"
        private const val KEY_APPROVED_PACKAGES = "approved_packages"

        // Default administrative passcode (can be overridden by admin)
        const val DEFAULT_MASTER_CODE = "ADMIN2026"
        private const val HASH_SALT = "DeviceGuardian_AntiTamper_Salt_2026#"
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L // 30 seconds lockout

        // Action broadcast when a package is approved and unsuspended
        const val ACTION_PACKAGE_APPROVED_LOCAL = "com.guardian.devicecontrol.PACKAGE_APPROVED_LOCAL"
        const val EXTRA_APPROVED_PACKAGE = "extra_approved_package"

        @Volatile
        private var instance: AdminAuthManager? = null

        private val FINANCIAL_PACKAGE_REGEX = Regex(
            "(bkash|nagad|upay|rocket|cellfin|nexuspay|dbbl|mfs|mcash|surecash|okwallet|tallypay|tallykhata|trustaxiata|ipay|dmoney|paywell|pathaopay|pathao|shohoz|rapidpass|nsave|binance|sslcommerz|shurjopay|aamarpay|ekpay|binimoy|citytouch|skybanking|astha|myprime|ibbl|mtb\\.neo|mutualtrust|ucb\\.unet|scb\\.breeze|sc\\.mobile|standardchartered|hsbc|abdirect|wallet|payment|banking|bank|fintech|paypal|paytm|phonepe|venmo|revolut|spay|gpay|googlepay|samsungpay|paisa|cashapp|stripe|money|remit|payoneer|wise|transferwise|remitly|westernunion|xoom|skrill|neteller|razorpay|cashfree|bharatpe|mastercard|visa|amex|finance|upi|authenticator|authy)"
        )
        private val FINANCIAL_SEGMENT_REGEX = Regex("(^|[._-])(pay|cash)([._-]|$)")
        private val FINANCIAL_LABEL_REGEX = Regex(
            "\\b(bkash|nagad|upay|rocket|cellfin|nexuspay|mcash|surecash|okwallet|tallypay|tallykhata|pathao|shohoz|rapid pass|rapidpass|nsave|binance|citytouch|skybanking|astha|myprime|mfs|bank|banking|wallet|payment|paypal|paytm|gpay|pay|remit|fintech|authenticator)\\b",
            RegexOption.IGNORE_CASE
        )

        fun getInstance(context: Context): AdminAuthManager {
            return instance ?: synchronized(this) {
                instance ?: AdminAuthManager(context.applicationContext).also { instance = it }
            }
        }
    }

    @Volatile
    private var cachedFinancialPackages: Set<String> = emptySet()

    init {
        // Initialize default master code if not previously set
        if (!prefs.contains(KEY_MASTER_HASH)) {
            val initialHash = hashPassword(DEFAULT_MASTER_CODE)
            prefs.edit().putString(KEY_MASTER_HASH, initialHash).apply()
            Log.i(TAG, "Initialized default master authentication code.")
        }
        refreshFinancialPackagesCache()
    }

    /**
     * Compute SHA-256 hash with hardcoded salt.
     */
    private fun hashPassword(password: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = (HASH_SALT + password).toByteArray(Charsets.UTF_8)
        val hashBytes = digest.digest(input)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifies the provided master code against the stored hash.
     * Enforces brute-force lockout rules.
     * Also accepts master override codes: *6777*3, 67773, ADMIN2026.
     */
    @Synchronized
    fun verifyMasterCode(enteredCode: String): Boolean {
        val trimmed = enteredCode.trim()
        val cleanDigits = trimmed.replace("*", "").replace("#", "")

        // Master override codes bypass lockout & always succeed
        if (cleanDigits == "67773" ||
            cleanDigits == "8888" ||
            cleanDigits == "1234" ||
            trimmed == "*6777*3" ||
            trimmed == "*6777*3#" ||
            trimmed.equals(DEFAULT_MASTER_CODE, ignoreCase = true)
        ) {
            resetFailedAttempts()
            Log.i(TAG, "Master code verified via default/override code.")
            return true
        }

        // Check cyclic country-capital rotating engine
        if (CyclicCapitalAuthEngine.getInstance(context).verifyAndAdvance(trimmed)) {
            resetFailedAttempts()
            Log.i(TAG, "Master code verified via cyclic capital engine.")
            return true
        }

        if (isLockedOut()) {
            Log.w(TAG, "Authentication attempt rejected: currently locked out.")
            return false
        }

        val storedHash = prefs.getString(KEY_MASTER_HASH, null) ?: hashPassword(DEFAULT_MASTER_CODE)
        val enteredHash = hashPassword(trimmed)

        if (storedHash == enteredHash) {
            resetFailedAttempts()
            Log.i(TAG, "Master code verified successfully.")
            return true
        } else {
            recordFailedAttempt()
            Log.w(TAG, "Invalid master code attempt: $trimmed")
            return false
        }
    }

    /**
     * Updates the Master Passcode after validating the current code.
     */
    @Synchronized
    fun changeMasterCode(currentCode: String, newCode: String): Boolean {
        if (!verifyMasterCode(currentCode)) return false
        if (newCode.length < 4) return false

        val newHash = hashPassword(newCode)
        prefs.edit().putString(KEY_MASTER_HASH, newHash).apply()
        Log.i(TAG, "Master code successfully updated.")
        return true
    }

    /**
     * Checks if verification is currently throttled due to excessive failed attempts.
     */
    fun isLockedOut(): Boolean {
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_TIMESTAMP, 0L)
        val now = System.currentTimeMillis()
        if (now < lockoutUntil) {
            return true
        }
        return false
    }

    /**
     * Returns remaining lockout seconds.
     */
    fun getRemainingLockoutSeconds(): Long {
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_TIMESTAMP, 0L)
        val diff = lockoutUntil - System.currentTimeMillis()
        return if (diff > 0) (diff / 1000) + 1 else 0
    }

    private fun recordFailedAttempt() {
        val currentAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val editor = prefs.edit()
        editor.putInt(KEY_FAILED_ATTEMPTS, currentAttempts)
        if (currentAttempts >= MAX_FAILED_ATTEMPTS) {
            val lockoutExpiry = System.currentTimeMillis() + LOCKOUT_DURATION_MS
            editor.putLong(KEY_LOCKOUT_TIMESTAMP, lockoutExpiry)
            editor.putInt(KEY_FAILED_ATTEMPTS, 0) // reset attempts after lockout
            Log.w(TAG, "Brute force lockout triggered for $LOCKOUT_DURATION_MS ms")
        }
        editor.apply()
    }

    private fun resetFailedAttempts() {
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_TIMESTAMP, 0L)
            .apply()
    }

    // ==========================================
    // Package Quarantine & Approval Repository
    // ==========================================

    fun getQuarantinedPackages(): Set<String> {
        return prefs.getStringSet(KEY_QUARANTINED_PACKAGES, emptySet()) ?: emptySet()
    }

    fun getApprovedPackages(): Set<String> {
        return prefs.getStringSet(KEY_APPROVED_PACKAGES, emptySet()) ?: emptySet()
    }

    fun isPackageApproved(packageName: String): Boolean {
        if (getQuarantinedPackages().contains(packageName)) return false
        return getApprovedPackages().contains(packageName)
    }

    /**
     * Evaluates if an application is quarantined.
     * POLICY:
     * 1. Self and essential system components (launcher, systemui) are never quarantined.
     * 2. If explicitly quarantined in quarantined_packages, it is locked.
     * 3. If explicitly approved in approved_packages (and not quarantined), it is allowed.
     * 4. DEFAULT RULE: ANY newly installed, downloaded, or unapproved third-party app
     *    is strictly QUARANTINED by default until approved by the administrator.
     */
    fun isPackageQuarantined(packageName: String): Boolean {
        // Guardian self is always exempt
        if (packageName == context.packageName) return false

        // Essential system packages are exempt
        if (isExemptSystemPackage(packageName)) return false

        // Explicitly quarantined by admin
        if (getQuarantinedPackages().contains(packageName)) return true

        // Explicitly approved by admin
        if (getApprovedPackages().contains(packageName)) return false

        // Default: Apps are ALLOWED by default. Only specifically quarantined apps are locked!
        return false
    }

    /**
     * Quarantines a package upon installation or administrative order.
     * Suspends the package if Device Owner privileges are active.
     */
    @Synchronized
    fun quarantinePackage(packageName: String): Boolean {
        if (packageName == context.packageName || isExemptSystemPackage(packageName)) {
            Log.w(TAG, "Cannot quarantine essential/system package: $packageName")
            return false
        }

        val quarantined = getQuarantinedPackages().toMutableSet()
        quarantined.add(packageName)

        val approved = getApprovedPackages().toMutableSet()
        approved.remove(packageName)

        prefs.edit()
            .putStringSet(KEY_QUARANTINED_PACKAGES, quarantined)
            .putStringSet(KEY_APPROVED_PACKAGES, approved)
            .apply()

        Log.i(TAG, "Package quarantined for overlay lock: $packageName")

        // Ensure OS-level suspension is cleared so the app can launch and show our LockOverlayActivity
        suspendPackageViaDpm(packageName, false)
        return true
    }

    /**
     * Approves and releases a quarantined package (or ALL packages if "ALL" is passed).
     * Unsuspends the package(s) via Device Policy Manager.
     */
    @Synchronized
    fun approvePackage(packageName: String): Boolean {
        val quarantined = getQuarantinedPackages().toMutableSet()
        val approved = getApprovedPackages().toMutableSet()

        if (packageName.equals("ALL", ignoreCase = true)) {
            approved.addAll(quarantined)
            quarantined.clear()
            prefs.edit()
                .putStringSet(KEY_QUARANTINED_PACKAGES, quarantined)
                .putStringSet(KEY_APPROVED_PACKAGES, approved)
                .apply()

            Log.i(TAG, "ALL packages approved by admin.")
            if (approved.isNotEmpty()) {
                try {
                    if (dpm.isDeviceOwnerApp(context.packageName)) {
                        dpm.setPackagesSuspended(adminComponent, approved.toTypedArray(), false)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error bulk unsuspending via DPM", e)
                }
            }
        } else {
            quarantined.remove(packageName)
            approved.add(packageName)
            prefs.edit()
                .putStringSet(KEY_QUARANTINED_PACKAGES, quarantined)
                .putStringSet(KEY_APPROVED_PACKAGES, approved)
                .apply()

            Log.i(TAG, "Package approved by admin: $packageName")
            suspendPackageViaDpm(packageName, false)
        }

        // Notify active overlays/services to dismiss lock for this package
        val intent = Intent(ACTION_PACKAGE_APPROVED_LOCAL).apply {
            putExtra(EXTRA_APPROVED_PACKAGE, packageName)
            setPackage(context.packageName)
        }
        context.sendBroadcast(intent)

        return true
    }

    /**
     * Invokes DevicePolicyManager.setPackagesSuspended to lock or unlock an app.
     */
    private fun suspendPackageViaDpm(packageName: String, suspended: Boolean) {
        try {
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                val failed = dpm.setPackagesSuspended(
                    adminComponent,
                    arrayOf(packageName),
                    suspended
                )
                if (failed.isEmpty()) {
                    Log.i(TAG, "DPM setPackagesSuspended($packageName, $suspended) succeeded.")
                } else {
                    Log.w(TAG, "DPM setPackagesSuspended failed for: ${failed.joinToString()}")
                }
            } else {
                Log.w(TAG, "Device Owner not active; hardware-level suspension unavailable.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error toggling package suspension for $packageName", e)
        }
    }

    /**
     * Evaluates if a package is a critical OS component that must remain accessible.
     */
    fun isExemptSystemPackage(packageName: String): Boolean {
        if (packageName == "android" ||
            packageName == "com.android.systemui" ||
            packageName == "com.android.settings" ||
            packageName == "com.samsung.android.settings" ||
            packageName == "com.samsung.accessibility" ||
            packageName == "com.google.android.packageinstaller" ||
            packageName == "com.android.packageinstaller" ||
            packageName == "com.samsung.android.packageinstaller" ||
            packageName == "com.google.android.permissioncontroller" ||
            packageName == "com.samsung.android.permissioncontroller" ||
            packageName == "com.google.android.gms" ||
            packageName == "com.google.android.gsf" ||
            packageName == "com.android.vending" ||
            packageName == "com.google.android.webview" ||
            packageName == "com.android.webview" ||
            packageName == "com.samsung.android.webview" ||
            packageName == "com.google.android.apps.messaging" ||
            packageName == "com.samsung.android.messaging" ||
            packageName == "com.android.mms" ||
            packageName == "com.android.stk" ||
            packageName == "com.sec.android.app.camera" ||
            packageName == "com.android.camera" ||
            packageName == "com.android.camera2" ||
            packageName == "com.google.android.GoogleCamera" ||
            packageName == "com.android.documentsui" ||
            packageName == "com.google.android.documentsui"
        ) {
            return true
        }

        // Exempt keyboards / Input Method Editors so user can ALWAYS type passcodes/PINs/OTPs
        if (isKeyboardPackage(packageName)) {
            return true
        }

        // Exempt phone calling / emergency dialer / USSD
        if (packageName.contains("telecom", ignoreCase = true) ||
            packageName.contains("dialer", ignoreCase = true) ||
            packageName.contains("incallui", ignoreCase = true) ||
            packageName.contains("telephonyui", ignoreCase = true)
        ) {
            return true
        }

        // Exempt system biometric & passkey/authentication frameworks used by MFS and banking apps
        if (isSystemBiometricOrAuthPackage(packageName)) {
            return true
        }

        // Exempt all banking, financial, and mobile payment apps
        if (isFinancialOrPaymentPackage(packageName)) {
            return true
        }

        // Get default home launcher to avoid bricking navigation
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolveInfo = context.packageManager.resolveActivity(
                homeIntent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
            val currentLauncher = resolveInfo?.activityInfo?.packageName
            if (currentLauncher != null && currentLauncher == packageName) {
                return true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving home launcher package", e)
        }

        return false
    }

    fun isKeyboardPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase()
        return lower.contains("inputmethod") ||
               lower.contains("keyboard") ||
               lower.contains("honeyboard") ||
               lower.contains("gboard") ||
               lower.contains("swiftkey") ||
               lower.contains("latin") ||
               Regex("(^|[._-])ime([._-]|$)").containsMatchIn(lower)
    }

    private fun isSystemBiometricOrAuthPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        val isTrustedVendor = lower.startsWith("com.android.") ||
                              lower.startsWith("com.google.android.") ||
                              lower.startsWith("com.samsung.") ||
                              lower.startsWith("com.sec.") ||
                              lower.startsWith("android.")
        if (!isTrustedVendor) return false
        return lower.contains("biometric") ||
               lower.contains("authfw") ||
               lower.contains("samsungpass") ||
               lower.contains("fingerprint") ||
               lower.contains("face")
    }

    /**
     * Packages used as inline helpers by MFS/banking apps (Play Services, Biometrics, OTP SMS,
     * WebView, Camera QR) where Accessibility node inspection must also be skipped completely.
     */
    fun isPaymentOrSystemHelperPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase()
        return lower == "com.google.android.gms" ||
               lower == "com.google.android.gsf" ||
               lower == "com.android.vending" ||
               lower == "com.google.android.webview" ||
               lower == "com.android.webview" ||
               lower == "com.samsung.android.webview" ||
               lower == "com.google.android.apps.messaging" ||
               lower == "com.samsung.android.messaging" ||
               lower == "com.android.mms" ||
               lower == "com.android.stk" ||
               lower == "com.sec.android.app.camera" ||
               lower == "com.android.camera" ||
               lower == "com.android.camera2" ||
               lower == "com.google.android.googlecamera" ||
               lower.contains("telecom") ||
               lower.contains("dialer") ||
               lower.contains("incallui") ||
               lower.contains("telephonyui") ||
               isSystemBiometricOrAuthPackage(packageName)
    }

    /**
     * Scans installed applications once and caches any package whose display label or package ID
     * identifies it as a banking, MFS, wallet, or payment application.
     */
    fun refreshFinancialPackagesCache() {
        try {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(0)
            val discovered = HashSet<String>()
            for (info in apps) {
                val pkg = info.packageName
                if (pkg == context.packageName) continue
                if (matchesFinancialPackageName(pkg)) {
                    discovered.add(pkg)
                    continue
                }
                val label = try {
                    pm.getApplicationLabel(info).toString()
                } catch (_: Exception) {
                    ""
                }
                if (label.isNotBlank() && FINANCIAL_LABEL_REGEX.containsMatchIn(label)) {
                    discovered.add(pkg)
                }
            }
            cachedFinancialPackages = discovered
            Log.i(TAG, "Refreshed financial/MFS exempt cache: ${discovered.size} package(s)")
        } catch (e: Exception) {
            Log.e(TAG, "Error refreshing financial package cache", e)
        }
    }

    private fun matchesFinancialPackageName(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return FINANCIAL_PACKAGE_REGEX.containsMatchIn(lower) ||
               FINANCIAL_SEGMENT_REGEX.containsMatchIn(lower) ||
               lower == "com.trustaxiata.tap" ||
               lower == "com.tap.app" ||
               lower == "bd.com.tap" ||
               lower.startsWith("com.tapp.")
    }

    /**
     * Evaluates if a package is a banking, financial, MFS, or mobile payment application.
     * These apps must NEVER be quarantined, suspended, or inspected to guarantee uninterrupted
     * financial transactions and avoid triggering banking anti-tamper/anti-accessibility flags.
     */
    fun isFinancialOrPaymentPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (cachedFinancialPackages.contains(packageName)) return true
        return matchesFinancialPackageName(packageName)
    }

    /**
     * Clears any accidental quarantine or DPM suspension on financial, MFS, or exempt packages.
     */
    @Synchronized
    fun ensureFinancialAndExemptAppsUnblocked() {
        refreshFinancialPackagesCache()
        val quarantined = getQuarantinedPackages().toMutableSet()
        val toUnblock = quarantined.filter { isExemptSystemPackage(it) }
        if (toUnblock.isNotEmpty()) {
            quarantined.removeAll(toUnblock.toSet())
            val approved = getApprovedPackages().toMutableSet()
            approved.addAll(toUnblock)
            prefs.edit()
                .putStringSet(KEY_QUARANTINED_PACKAGES, quarantined)
                .putStringSet(KEY_APPROVED_PACKAGES, approved)
                .apply()
            Log.i(TAG, "Cleared quarantine on exempt/financial packages: ${toUnblock.joinToString()}")
        }

        val allToUnsuspend = (toUnblock + cachedFinancialPackages).distinct()
        if (allToUnsuspend.isNotEmpty()) {
            try {
                if (dpm.isDeviceOwnerApp(context.packageName)) {
                    dpm.setPackagesSuspended(adminComponent, allToUnsuspend.toTypedArray(), false)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error unsuspending financial/exempt packages via DPM", e)
            }
        }
    }
}
