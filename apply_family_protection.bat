@echo off
title Device Guardian Gen 2 - Family, Betting & Anti-DNS-Tamper Protection
color 0B

echo =======================================================
echo   DEVICE GUARDIAN GEN 2 - PROTECTION & DNS LOCK UPDATE
echo =======================================================
echo.

REM Check if a device is connected
adb devices | findstr /R /C:"device$" >nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo [!] No device currently connected over ADB.
    echo.
    echo If connecting via Wireless Debugging:
    echo 1. On your phone: Settings -^> Developer Options -^> Wireless debugging
    echo 2. Note your IP address and Port (e.g. 192.168.0.x:xxxxx)
    echo.
    set /p PHONE_IP_PORT="Enter your phone's Wireless Debugging IP:PORT (or press Enter to wait): "
    if not "%PHONE_IP_PORT%"=="" (
        echo Connecting to %PHONE_IP_PORT%...
        adb connect %PHONE_IP_PORT%
    )
)

echo.
echo Waiting for device...
adb wait-for-device
echo [OK] Device detected!
echo.

echo [1/5] Locking Android Private DNS to c3a452.dns.nextdns.io...
adb shell settings put global private_dns_mode hostname
adb shell settings put global private_dns_specifier c3a452.dns.nextdns.io
echo [OK] Private DNS set to c3a452.dns.nextdns.io!
echo.

echo [2/5] Ensuring allowed VPNs (WARP, Tailscale, TunnelBear) are enabled...
adb shell pm enable com.cloudflare.onedotonedotonedotone
adb shell pm enable com.tailscale.ipn
adb shell pm enable com.opera.max.oem
echo [OK] Allowed VPN packages ready.
echo.

echo [3/5] Installing updated Device-Guardian-Gen2.apk...
if exist "%~dp0Device-Guardian-Gen2.apk" (
    adb install -r -g "%~dp0Device-Guardian-Gen2.apk"
) else (
    adb install -r -g "%~dp0Device-Guardian.apk"
)
echo [OK] Device Guardian Gen 2 APK updated!
echo.

echo [4/5] Activating Accessibility Service and App Permissions...
adb shell appops set com.guardian.devicecontrol SYSTEM_ALERT_WINDOW allow
adb shell appops set com.guardian.devicecontrol GET_USAGE_STATS allow
adb shell pm grant com.guardian.devicecontrol android.permission.WRITE_SECURE_SETTINGS
adb shell settings put secure enabled_accessibility_services com.guardian.devicecontrol/com.guardian.devicecontrol.service.OverlayLockService
adb shell settings put secure accessibility_enabled 1
echo [OK] Permissions confirmed.
echo.

echo [5/5] Enforcing DNS Lock (c3a452.dns.nextdns.io), Betting Shield, Adult Shield, and Browser Policies...
adb shell am broadcast -a com.guardian.devicecontrol.ACTION_SET_PROTECTED_DNS --es host "c3a452.dns.nextdns.io" --es code "67773"
adb shell am broadcast -a com.guardian.devicecontrol.ACTION_ENFORCE_PROTECTION --es code "67773"
echo.

echo =======================================================
echo   GEN 2 PROTECTION ACTIVE ^& DNS PERMANENTLY LOCKED!
echo =======================================================
echo   [+] Locked DNS: c3a452.dns.nextdns.io (auto-reverts any tamper)
echo   [+] Anti-DNS-Tamper: Private DNS, Wi-Fi Static DNS, Reset Network,
echo       and Chrome Secure DNS screens trigger Lockdown.
echo   [+] Content Shield: Porn ^& Betting blocked even with VPN ON.
echo =======================================================
echo.
pause
