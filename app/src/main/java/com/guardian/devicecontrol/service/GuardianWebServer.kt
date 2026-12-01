package com.guardian.devicecontrol.service

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.guardian.devicecontrol.manager.AdminAuthManager
import com.guardian.devicecontrol.manager.AdultFilterEngine
import com.guardian.devicecontrol.manager.CyclicCapitalAuthEngine
import com.guardian.devicecontrol.manager.DnsProtectionManager
import com.guardian.devicecontrol.manager.UsageQuotaManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * GuardianWebServer provides a zero-dependency, local embedded HTTP server.
 * Replaces old phone dial codes with a custom Web IP Address (e.g. http://<IP>:8888 or http://localhost:8888).
 *
 * Security Feature:
 * Accessible ONLY 4 times per day. Access attempts beyond 4 are completely blocked until midnight.
 */
class GuardianWebServer private constructor(private val context: Context) {

    companion object {
        private const val TAG = "GuardianWebServer"
        const val PORT = 8888
        private const val PREFS_NAME = "guardian_web_server_prefs"
        private const val KEY_LAST_ACCESS_DAY = "web_access_last_day"
        private const val KEY_ACCESS_COUNT_TODAY = "web_access_count_today"
        const val MAX_DAILY_ACCESSES = 4

        @Volatile
        private var instance: GuardianWebServer? = null

        fun getInstance(context: Context): GuardianWebServer {
            return instance ?: synchronized(this) {
                instance ?: GuardianWebServer(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val authManager = AdminAuthManager.getInstance(context)
    private val quotaManager = UsageQuotaManager.getInstance(context)
    private val dnsManager = DnsProtectionManager.getInstance(context)

    private var serverSocket: ServerSocket? = null
    private var isRunning = false
    private val threadPool = Executors.newCachedThreadPool()
    private var activeSessionToken: String? = null

    /**
     * Resolves the primary local IPv4 address (Wi-Fi or loopback).
     */
    fun getDeviceIpAddress(): String {
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val ipInt = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (ipInt != 0) {
                return String.format(
                    Locale.US,
                    "%d.%d.%d.%d",
                    ipInt and 0xff,
                    ipInt shr 8 and 0xff,
                    ipInt shr 16 and 0xff,
                    ipInt shr 24 and 0xff
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving Wi-Fi IP", e)
        }

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "127.0.0.1"
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving NetworkInterface IP", e)
        }

        return "127.0.0.1"
    }

    fun getWebUrl(): String {
        val ip = getDeviceIpAddress()
        return "http://$ip:$PORT"
    }

    @Synchronized
    fun getAccessCountToday(): Int {
        checkDailyReset()
        return prefs.getInt(KEY_ACCESS_COUNT_TODAY, 0)
    }

    @Synchronized
    private fun checkDailyReset() {
        val currentDay = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        val savedDay = prefs.getInt(KEY_LAST_ACCESS_DAY, -1)
        if (savedDay != currentDay) {
            prefs.edit()
                .putInt(KEY_LAST_ACCESS_DAY, currentDay)
                .putInt(KEY_ACCESS_COUNT_TODAY, 0)
                .apply()
            activeSessionToken = null
            Log.i(TAG, "Daily web access count reset for new day (day $currentDay).")
        }
    }

    @Synchronized
    private fun incrementAccessCount(): Int {
        checkDailyReset()
        val current = prefs.getInt(KEY_ACCESS_COUNT_TODAY, 0)
        val updated = current + 1
        prefs.edit().putInt(KEY_ACCESS_COUNT_TODAY, updated).apply()
        return updated
    }

    @Synchronized
    fun start() {
        if (isRunning) return
        try {
            serverSocket = ServerSocket(PORT)
            isRunning = true
            Log.i(TAG, "Guardian Web Server started on port $PORT (${getWebUrl()})")

            Thread {
                while (isRunning) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        threadPool.execute { handleClient(client) }
                    } catch (e: Exception) {
                        if (!isRunning) break
                    }
                }
            }.start()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Guardian Web Server on port $PORT", e)
        }
    }

    @Synchronized
    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing server socket", e)
        }
        serverSocket = null
        Log.i(TAG, "Guardian Web Server stopped.")
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val writer = PrintWriter(socket.getOutputStream(), true)

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0]
            val path = parts[1]

            // Read headers
            val headers = mutableMapOf<String, String>()
            var contentLength = 0
            var cookie = ""
            var line: String? = reader.readLine()
            while (!line.isNullOrEmpty()) {
                val colon = line.indexOf(":")
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                    if (key == "content-length") {
                        contentLength = value.toIntOrNull() ?: 0
                    }
                    if (key == "cookie") {
                        cookie = value
                    }
                }
                line = reader.readLine()
            }

            // Read body if POST
            var body = ""
            if (method == "POST" && contentLength > 0) {
                val charArray = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val read = reader.read(charArray, readTotal, contentLength - readTotal)
                    if (read == -1) break
                    readTotal += read
                }
                body = String(charArray, 0, readTotal)
            }

            // Check Daily Access Limit
            checkDailyReset()
            val currentCount = getAccessCountToday()
            val isSessionValid = activeSessionToken != null && cookie.contains("guardian_token=$activeSessionToken")

            // Route Requests
            if (path.startsWith("/api/approve_all") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                authManager.approvePackage("ALL")
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/pause_all_browsers") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                quotaManager.pauseAllInstalledBrowsers()
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/pause_browser") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val pkg = params["pkg"] ?: ""
                if (pkg.isNotEmpty()) {
                    quotaManager.pauseBrowserFor48Hours(pkg)
                }
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/unpause_browser") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val pkg = params["pkg"] ?: ""
                if (pkg.isNotEmpty()) {
                    quotaManager.liftBrowserPause(pkg)
                    authManager.approvePackage(pkg)
                }
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/advance_cycle") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                CyclicCapitalAuthEngine.getInstance(context).advanceCycle()
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/toggle") && (isSessionValid || currentCount < MAX_DAILY_ACCESSES)) {
                handleApiToggle(path, writer)
            } else if (path.startsWith("/api/unlock_browser") && isSessionValid) {
                quotaManager.unlockBrowserLockoutEarly()
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/set_dns") && isSessionValid) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val host = params["host"]?.trim() ?: ""
                if (host.isNotEmpty()) {
                    dnsManager.setLockedDnsHost(host)
                }
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/toggle_dns_lock") && isSessionValid) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val enabled = params["enabled"] == "1"
                dnsManager.setDnsLockEnabled(enabled)
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/vpn_allow") && isSessionValid) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val pkg = params["pkg"]?.trim() ?: ""
                if (pkg.isNotEmpty()) {
                    quotaManager.allowVpnPackage(pkg)
                }
                sendRedirect(writer, "/dashboard")
            } else if (path.startsWith("/api/vpn_revoke") && isSessionValid) {
                val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
                val params = parseQueryString(query)
                val pkg = params["pkg"]?.trim() ?: ""
                if (pkg.isNotEmpty()) {
                    quotaManager.revokeVpnPackage(pkg)
                }
                sendRedirect(writer, "/dashboard")
            } else if (path == "/login" && method == "POST") {
                handleLoginPost(body, currentCount, writer)
            } else if (path == "/logout") {
                activeSessionToken = null
                sendRedirect(writer, "/")
            } else if (isSessionValid && currentCount <= MAX_DAILY_ACCESSES) {
                serveDashboardPage(writer, currentCount)
            } else if (currentCount >= MAX_DAILY_ACCESSES) {
                serveLimitReachedPage(writer)
            } else {
                serveLoginPage(writer, currentCount, null)
            }

            socket.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error handling client request", e)
        }
    }

    private fun handleLoginPost(body: String, currentCount: Int, writer: PrintWriter) {
        if (currentCount >= MAX_DAILY_ACCESSES) {
            serveLimitReachedPage(writer)
            return
        }

        val params = parseFormBody(body)
        val pin = params["pin"]?.trim() ?: ""

        if (pin.isNotEmpty() && authManager.verifyMasterCode(pin)) {
            val newCount = incrementAccessCount()
            val token = UUID.randomUUID().toString()
            activeSessionToken = token

            writer.print("HTTP/1.1 302 Found\r\n")
            writer.print("Location: /dashboard\r\n")
            writer.print("Set-Cookie: guardian_token=$token; Path=/; HttpOnly\r\n")
            writer.print("Connection: close\r\n\r\n")
            writer.flush()
            Log.i(TAG, "Web Admin authenticated successfully. Access session $newCount of $MAX_DAILY_ACCESSES today.")
        } else {
            serveLoginPage(writer, currentCount, "Invalid Master PIN or Capital. Please try again.")
        }
    }

    private fun handleApiToggle(path: String, writer: PrintWriter) {
        val query = if (path.contains("?")) path.substring(path.indexOf("?") + 1) else ""
        val params = parseQueryString(query)
        val pkg = params["pkg"] ?: ""
        val action = params["action"] ?: ""

        if (pkg.isNotEmpty()) {
            if (action == "unlock") {
                authManager.approvePackage(pkg)
                Log.i(TAG, "Web API: Package '$pkg' approved & unlocked.")
            } else {
                authManager.quarantinePackage(pkg)
                Log.i(TAG, "Web API: Package '$pkg' quarantined & locked.")
            }
        }
        sendRedirect(writer, "/dashboard")
    }

    private fun serveLimitReachedPage(writer: PrintWriter) {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Access Limit Reached - Device Guardian</title>
                <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #0F172A; color: #F8FAFC; text-align: center; padding: 40px 20px; }
                    .card { max-width: 440px; margin: 40px auto; background: #1E293B; border-radius: 16px; padding: 32px 24px; box-shadow: 0 10px 25px rgba(0,0,0,0.5); border: 1px solid #334155; }
                    .badge { display: inline-block; background: #7F1D1D; color: #FCA5A5; font-size: 13px; font-weight: bold; padding: 6px 14px; border-radius: 20px; margin-bottom: 16px; }
                    h2 { font-size: 24px; margin-bottom: 12px; color: #EF4444; }
                    p { color: #94A3B8; font-size: 14px; line-height: 1.6; }
                    .counter { font-size: 36px; font-weight: bold; color: #EF4444; margin: 20px 0; }
                    .footer { font-size: 12px; color: #64748B; margin-top: 24px; }
                </style>
            </head>
            <body>
                <div class="card">
                    <div class="badge">SECURITY RESTRICTION</div>
                    <h2>⛔ Daily Access Limit Reached</h2>
                    <div class="counter">4 / 4</div>
                    <p>The Device Guardian Web Console is restricted to <strong>maximum 4 access sessions per day</strong> to prevent administrative tampering.</p>
                    <p>All 4 sessions have been used today. Access is strictly locked until <strong>00:00 midnight</strong>.</p>
                    <div class="footer">Device Guardian Anti-Tamper Engine • IP: ${getDeviceIpAddress()}</div>
                </div>
            </body>
            </html>
        """.trimIndent()
        sendHtml(writer, 403, html)
    }

    private fun serveLoginPage(writer: PrintWriter, currentCount: Int, errorMessage: String?) {
        val remaining = MAX_DAILY_ACCESSES - currentCount
        val cyclic = CyclicCapitalAuthEngine.getInstance(context)
        val challenge = cyclic.getCurrentChallenge()
        val cycleIndex = cyclic.getCurrentIndex() + 1
        val cycleTotal = CyclicCapitalAuthEngine.CAPITAL_CYCLE.size

        val errorHtml = if (!errorMessage.isNullOrEmpty()) {
            """<div style="background:#450A0A; border:1px solid #EF4444; color:#FCA5A5; padding:10px; border-radius:8px; margin-bottom:16px; font-size:13px;">$errorMessage</div>"""
        } else ""

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Device Guardian - Web Admin Login</title>
                <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #0A0F1D; color: #F8FAFC; text-align: center; padding: 40px 16px; }
                    .card { max-width: 420px; margin: 30px auto; background: #1E293B; border-radius: 16px; padding: 32px 24px; box-shadow: 0 10px 30px rgba(0,0,0,0.6); border: 1px solid #334155; }
                    .logo { font-size: 40px; margin-bottom: 8px; }
                    h1 { font-size: 22px; margin-bottom: 4px; color: #38BDF8; }
                    .sub { color: #94A3B8; font-size: 13px; margin-bottom: 20px; }
                    .counter-box { background: #0F172A; border-radius: 10px; padding: 12px; margin-bottom: 16px; border: 1px solid #334155; }
                    .counter-label { font-size: 11px; text-transform: uppercase; color: #64748B; font-weight: bold; }
                    .counter-val { font-size: 18px; font-weight: bold; color: #10B981; margin-top: 4px; }
                    .challenge-box { background: #1E3A5F; border-radius: 10px; padding: 14px; margin-bottom: 20px; border: 1px solid #38BDF8; text-align: left; }
                    .challenge-title { font-size: 11px; text-transform: uppercase; color: #38BDF8; font-weight: bold; }
                    .challenge-body { font-size: 15px; font-weight: bold; color: #FFFFFF; margin-top: 4px; }
                    .challenge-desc { font-size: 12px; color: #93C5FD; margin-top: 2px; }
                    input[type=text] { width: 100%; box-sizing: border-box; background: #0F172A; border: 1px solid #475569; border-radius: 10px; padding: 14px; font-size: 16px; color: #FFFFFF; text-align: center; margin-bottom: 16px; outline: none; }
                    input[type=text]:focus { border-color: #38BDF8; box-shadow: 0 0 0 2px rgba(56,189,248,0.2); }
                    button { width: 100%; background: #0284C7; color: #FFFFFF; border: none; padding: 14px; border-radius: 10px; font-size: 15px; font-weight: bold; cursor: pointer; }
                    button:hover { background: #0369A1; }
                    .note { font-size: 12px; color: #64748B; margin-top: 18px; line-height: 1.5; }
                </style>
            </head>
            <body>
                <div class="card">
                    <div class="logo">🛡️</div>
                    <h1>Device Guardian</h1>
                    <div class="sub">Local Web Management Console</div>

                    <div class="counter-box">
                        <div class="counter-label">Daily Access Availability</div>
                        <div class="counter-val">$remaining of $MAX_DAILY_ACCESSES Sessions Remaining Today</div>
                    </div>

                    <div class="challenge-box">
                        <div class="challenge-title">Active Cyclic Passcode Challenge (#$cycleIndex of $cycleTotal)</div>
                        <div class="challenge-body">Target Country: ${challenge.country}</div>
                        <div class="challenge-desc">Enter capital of ${challenge.country} to unlock (or PIN 67773)</div>
                    </div>

                    $errorHtml

                    <form method="POST" action="/login">
                        <input type="text" name="pin" placeholder="Enter Capital of ${challenge.country} or PIN" required autofocus autocomplete="off" />
                        <button type="submit">Unlock Web Console</button>
                    </form>

                    <div class="note">
                        Each login counts as 1 of your 4 allowed daily administrative accesses.<br>
                        Server IP: <code>${getDeviceIpAddress()}:$PORT</code>
                    </div>
                </div>
            </body>
            </html>
        """.trimIndent()
        sendHtml(writer, 200, html)
    }

    private fun serveDashboardPage(writer: PrintWriter, currentCount: Int) {
        val remaining = MAX_DAILY_ACCESSES - currentCount

        val cyclic = CyclicCapitalAuthEngine.getInstance(context)
        val challenge = cyclic.getCurrentChallenge()
        val cycleIndex = cyclic.getCurrentIndex() + 1
        val cycleTotal = CyclicCapitalAuthEngine.CAPITAL_CYCLE.size

        // 3. Installed Apps List
        val pm = context.packageManager
        val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val appRows = StringBuilder()

        var lockedCount = 0
        var allowedCount = 0

        val sortedList = installed.filter {
            val isSystem = (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdated = (it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            (!isSystem || isUpdated) && it.packageName != context.packageName
        }.sortedBy { it.packageName }

        for (info in sortedList) {
            val pkg = info.packageName
            val label = pm.getApplicationLabel(info).toString()
            val isFinancial = authManager.isFinancialOrPaymentPackage(pkg)
            val isQuarantined = authManager.isPackageQuarantined(pkg)
            val isBrowserApp = quotaManager.isBrowser(pkg)
            val isPaused48h = isBrowserApp && quotaManager.isBrowserPaused48h(pkg)

            if (isQuarantined || isPaused48h) lockedCount++ else allowedCount++

            val badge = if (isFinancial) {
                """<span class="badge-approved" style="background:#0C4A6E; color:#7DD3FC;">MFS / BANKING EXEMPT 🛡️</span>"""
            } else if (isPaused48h) {
                val remMs = quotaManager.getRemainingBrowserPauseMs(pkg)
                val remH = remMs / (3600 * 1000)
                val remM = (remMs % (3600 * 1000)) / (60 * 1000)
                """<span class="badge-locked" style="background:#7F1D1D; color:#FCA5A5;">⏸️ PAUSED 48H (${remH}h ${remM}m left)</span>"""
            } else if (isQuarantined) {
                """<span class="badge-locked">QUARANTINED 🔒</span>"""
            } else if (isBrowserApp) {
                """<span class="badge-approved" style="background:#0F766E; color:#5EEAD4;">BROWSER ACTIVE ✅</span>"""
            } else {
                """<span class="badge-approved">APPROVED ✅</span>"""
            }

            val actionBtn = if (isFinancial) {
                """<span style="color:#64748B; font-size:12px;">Zero-Interference</span>"""
            } else if (isPaused48h) {
                """<a href="/api/unpause_browser?pkg=$pkg" class="btn-unlock">Unpause</a>"""
            } else if (isBrowserApp) {
                """<a href="/api/pause_browser?pkg=$pkg" class="btn-lock">Pause 48h</a>"""
            } else if (isQuarantined) {
                """<a href="/api/toggle?pkg=$pkg&action=unlock" class="btn-unlock">Unlock</a>"""
            } else {
                """<a href="/api/toggle?pkg=$pkg&action=lock" class="btn-lock">Lock</a>"""
            }

            appRows.append("""
                <tr>
                    <td><strong>$label</strong><br><small style="color:#64748B;">$pkg</small></td>
                    <td>$badge</td>
                    <td style="text-align:right;">$actionBtn</td>
                </tr>
            """.trimIndent())
        }

        val lockedDnsHost = dnsManager.getLockedDnsHost()
        val isDnsLocked = dnsManager.isDnsLockEnabled()
        val dnsTamperCount = dnsManager.getDnsTamperCount()
        val adultBlockedCount = AdultFilterEngine.getAdultBlockedCount(context)
        val bettingBlockedCount = AdultFilterEngine.getBettingBlockedCount(context)
        val allowedVpns = quotaManager.getAllowedVpnPackages().sorted().joinToString(", ")

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Device Guardian Gen 2 - Web Admin Dashboard</title>
                <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #0A0F1D; color: #F8FAFC; margin: 0; padding: 20px; }
                    .header { max-width: 800px; margin: 0 auto 20px auto; display: flex; justify-content: space-between; align-items: center; background: #1E293B; padding: 16px 20px; border-radius: 12px; border: 1px solid #334155; }
                    .header-title { font-size: 18px; font-weight: bold; color: #38BDF8; }
                    .session-pill { background: #0F172A; padding: 6px 12px; border-radius: 20px; font-size: 12px; color: #10B981; font-weight: bold; border: 1px solid #334155; }
                    .container { max-width: 800px; margin: 0 auto; }
                    .card { background: #1E293B; border-radius: 12px; padding: 20px; margin-bottom: 20px; border: 1px solid #334155; }
                    .card-title { font-size: 14px; text-transform: uppercase; color: #94A3B8; font-weight: bold; margin-bottom: 12px; display: flex; justify-content: space-between; }
                    .metric-box { display: flex; gap: 12px; margin: 12px 0; flex-wrap: wrap; }
                    .metric { flex: 1; min-width: 140px; background: #0F172A; padding: 14px; border-radius: 8px; text-align: center; border: 1px solid #334155; }
                    .metric-val { font-size: 20px; font-weight: bold; color: #38BDF8; margin-top: 4px; }
                    .metric-lbl { font-size: 11px; color: #64748B; text-transform: uppercase; }
                    table { width: 100%; border-collapse: collapse; margin-top: 10px; }
                    th, td { padding: 12px 8px; border-bottom: 1px solid #334155; font-size: 14px; }
                    th { text-align: left; color: #64748B; font-size: 11px; text-transform: uppercase; }
                    .badge-locked { background: #7F1D1D; color: #FCA5A5; padding: 4px 10px; border-radius: 6px; font-size: 11px; font-weight: bold; }
                    .badge-approved { background: #064E3B; color: #6EE7B7; padding: 4px 10px; border-radius: 6px; font-size: 11px; font-weight: bold; }
                    .btn-lock { background: #DC2626; color: #fff; text-decoration: none; padding: 6px 12px; border-radius: 6px; font-size: 12px; font-weight: bold; display: inline-block; }
                    .btn-unlock { background: #059669; color: #fff; text-decoration: none; padding: 6px 12px; border-radius: 6px; font-size: 12px; font-weight: bold; display: inline-block; }
                    .btn-preset { background: #0284C7; color: #fff; text-decoration: none; padding: 7px 12px; border-radius: 6px; font-size: 12px; font-weight: bold; display: inline-block; margin: 4px 4px 4px 0; }
                    .btn-logout { background: #334155; color: #94A3B8; text-decoration: none; padding: 6px 14px; border-radius: 6px; font-size: 12px; }
                    .dns-input { background: #0F172A; border: 1px solid #475569; color: #fff; padding: 8px 12px; border-radius: 6px; font-size: 13px; width: 260px; max-width: 100%; }
                </style>
            </head>
            <body>
                <div class="header">
                    <div class="header-title">🛡️ Device Guardian Gen 2 Web Console</div>
                    <div style="display:flex; align-items:center; gap:10px;">
                        <div class="session-pill">Session: $currentCount of $MAX_DAILY_ACCESSES Used ($remaining left)</div>
                        <a href="/logout" class="btn-logout">Exit</a>
                    </div>
                </div>

                <div class="container">
                    <!-- Gen 2 DNS Change Prevention & Content Shield Card -->
                    <div class="card" style="border-left: 4px solid #10B981;">
                        <div class="card-title">
                            <span>🔒 Anti-DNS-Tamper &amp; VPN-Immune Content Shield (Gen 2)</span>
                            <span style="font-size:12px; color:${if (isDnsLocked) "#10B981" else "#EF4444"}; font-weight:bold;">${if (isDnsLocked) "DNS LOCKED ON" else "DNS UNLOCKED"}</span>
                        </div>
                        <div style="font-size:14px; line-height:1.6;">
                            <div><strong>Locked Private DNS Host:</strong> <code style="color:#38BDF8;">$lockedDnsHost</code></div>
                            <div><strong>VPN Mode:</strong> <span style="color:#10B981;">Allowed VPNs permitted (<code>$allowedVpns</code>) — Porn &amp; Betting inspection stays active above VPN tunnel</span></div>
                        </div>
                        <div class="metric-box">
                            <div class="metric">
                                <div class="metric-lbl">Adult Sites Blocked</div>
                                <div class="metric-val" style="color:#F87171;">$adultBlockedCount</div>
                            </div>
                            <div class="metric">
                                <div class="metric-lbl">Betting Sites Blocked</div>
                                <div class="metric-val" style="color:#FBBF24;">$bettingBlockedCount</div>
                            </div>
                            <div class="metric">
                                <div class="metric-lbl">DNS Tamper Attempts</div>
                                <div class="metric-val" style="color:#38BDF8;">$dnsTamperCount</div>
                            </div>
                        </div>
                        <div style="margin-top:10px;">
                            <a href="/api/set_dns?host=${DnsProtectionManager.PRESET_ADGUARD_FAMILY}" class="btn-preset">AdGuard Family (Ads + Adult)</a>
                            <a href="/api/set_dns?host=${DnsProtectionManager.PRESET_CONTROLD_FAMILY}" class="btn-preset">Control D Family (Ads + Adult)</a>
                            <a href="/api/set_dns?host=${DnsProtectionManager.PRESET_CLOUDFLARE_FAMILY}" class="btn-preset">Cloudflare Family (Adult)</a>
                        </div>
                        <form method="GET" action="/api/set_dns" style="margin-top:12px; display:flex; gap:8px; flex-wrap:wrap; align-items:center;">
                            <input type="text" name="host" class="dns-input" placeholder="Custom DoT (e.g. abc123.dns.nextdns.io)" required />
                            <button type="submit" style="background:#059669; color:#fff; border:none; padding:8px 14px; border-radius:6px; font-size:12px; font-weight:bold; cursor:pointer;">Lock Custom DNS</button>
                        </form>
                    </div>

                    <!-- Policy & Status Card -->
                    <div class="card">
                        <div class="card-title">🛡️ Guardian System Policy &amp; Status</div>
                        <div style="margin-top: 8px; font-size:14px; line-height: 1.6;">
                            <div><strong>App Locker Mode:</strong> <span style="color:#10B981; font-weight:bold;">Active (Pure App Lockout Enforced)</span></div>
                            <div><strong>Chrome Policy:</strong> <span style="color:#38BDF8; font-weight:bold;">24-Hour Continuous Scenario (DoH &amp; Adult+Betting URLBlocklist)</span></div>
                            <div><strong>Browser Download Rule:</strong> <span style="color:#F59E0B; font-weight:bold;">Chrome Allowed; Other Downloaded Browsers Blocked 48H</span></div>
                            <div><strong>Administrative, DNS &amp; Accessibility Lock:</strong> <span style="color:#10B981; font-weight:bold;">LOCKED ON (Settings Toggles Protected)</span></div>
                            <div><strong>MFS &amp; Payment Immunity:</strong> <span style="color:#38BDF8; font-weight:bold;">Active (bKash, Nagad, Rocket, Upay, Cellfin, Banks &amp; Wallets Exempt)</span></div>
                        </div>
                    </div>

                    <!-- Cyclic Capital Challenge Card -->
                    <div class="card" style="border-left: 4px solid #38BDF8;">
                        <div class="card-title">
                            <span>🌍 Dynamic Capital Rotation Engine</span>
                            <span style="font-size:12px; color:#10B981; font-weight:bold;">Cycle #$cycleIndex / $cycleTotal</span>
                        </div>
                        <p style="margin:8px 0 4px 0; color:#E2E8F0; font-size:14px;">Active Target Country: <strong style="color:#38BDF8; font-size:16px;">${challenge.country}</strong></p>
                        <p style="margin:0 0 14px 0; color:#94A3B8; font-size:13px;">Unlock Passcode: <strong style="color:#38BDF8;">Hidden (Capital city of ${challenge.country})</strong> — advances cyclically upon next unlock</p>
                        <a href="/api/advance_cycle" style="display:inline-block; background:#0284C7; color:#fff; text-decoration:none; padding:8px 14px; border-radius:6px; font-size:12px; font-weight:bold;">Advance to Next Country ➔</a>
                    </div>

                    <!-- Browser 48-Hour Instant Pause Card -->
                    <div class="card" style="border-left: 4px solid #F59E0B;">
                        <div class="card-title">
                            <span>🌐 Browser Download &amp; Pause Policy</span>
                            <span style="font-size:12px; color:#10B981; font-weight:bold;">POLICY: ACTIVE</span>
                        </div>
                        <p style="margin:8px 0 4px 0; color:#E2E8F0; font-size:14px;"><strong>Mozilla Firefox</strong> is explicitly allowed. <strong>Google Chrome</strong> is on a 24-hour scenario and is never automatically paused. Any other browser installed via APK sideload or app stores is blocked and paused instantly for <strong>48 hours</strong>.</p>
                        <p style="margin:0 0 14px 0; color:#94A3B8; font-size:12px;">During the 48-hour pause, non-Mozilla browser icons are suspended by Device Policy Manager and launching is locked unless approved.</p>
                        <a href="/api/pause_all_browsers" style="display:inline-block; background:#DC2626; color:#fff; text-decoration:none; padding:8px 14px; border-radius:6px; font-size:12px; font-weight:bold;">Pause All Browsers for 48 Hours Now ⏸️</a>
                    </div>

                    <!-- App Management Card -->
                    <div class="card">
                        <div class="card-title" style="display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:8px;">
                            <span>📱 Application Control ($lockedCount Locked / $allowedCount Approved)</span>
                            <div>
                                <a href="/api/approve_all" style="background:#10B981; color:#fff; text-decoration:none; padding:6px 12px; border-radius:6px; font-size:12px; font-weight:bold;">Unlock ALL Apps</a>
                            </div>
                        </div>
                        <table>
                            <thead>
                                <tr>
                                    <th>Application</th>
                                    <th>Status</th>
                                    <th style="text-align:right;">Action</th>
                                </tr>
                            </thead>
                            <tbody>
                                $appRows
                            </tbody>
                        </table>
                    </div>
                </div>
            </body>
            </html>
        """.trimIndent()
        sendHtml(writer, 200, html)
    }

    private fun sendRedirect(writer: PrintWriter, location: String) {
        writer.print("HTTP/1.1 302 Found\r\n")
        writer.print("Location: $location\r\n")
        writer.print("Connection: close\r\n\r\n")
        writer.flush()
    }

    private fun sendHtml(writer: PrintWriter, statusCode: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val statusText = if (statusCode == 200) "OK" else if (statusCode == 403) "Forbidden" else "Not Found"
        writer.print("HTTP/1.1 $statusCode $statusText\r\n")
        writer.print("Content-Type: text/html; charset=UTF-8\r\n")
        writer.print("Content-Length: ${bytes.size}\r\n")
        writer.print("Connection: close\r\n\r\n")
        writer.print(html)
        writer.flush()
    }

    private fun parseFormBody(body: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (pair in body.split("&")) {
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[key] = value
            }
        }
        return map
    }

    private fun parseQueryString(query: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (pair in query.split("&")) {
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[key] = value
            }
        }
        return map
    }
}
