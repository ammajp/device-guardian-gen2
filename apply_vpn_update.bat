@echo off
title Device Guardian - Apply VPN & Browser Update
color 0A

echo =======================================================
echo     DEVICE GUARDIAN - VPN & BROWSER UPDATE
echo =======================================================
echo.
echo Waiting for Galaxy A26 to connect via ADB...
adb wait-for-device
echo [OK] Device detected!
echo.

echo [1/4] Re-enabling existing VPNs (Cloudflare WARP, Tailscale, Samsung Max)...
adb shell pm enable com.cloudflare.onedotonedotonedotone
adb shell pm enable com.tailscale.ipn
adb shell pm enable com.opera.max.oem
echo [OK] Existing VPNs re-enabled!
echo.

echo [2/4] Installing updated Device-Guardian.apk...
adb install -r -g "%~dp0Device-Guardian.apk"
echo.

echo [3/4] Granting permissions and ensuring Accessibility Service is active...
adb shell appops set com.guardian.devicecontrol SYSTEM_ALERT_WINDOW allow
adb shell appops set com.guardian.devicecontrol GET_USAGE_STATS allow
adb shell pm grant com.guardian.devicecontrol android.permission.WRITE_SECURE_SETTINGS
adb shell settings put secure enabled_accessibility_services com.guardian.devicecontrol/com.guardian.devicecontrol.service.OverlayLockService
adb shell settings put secure accessibility_enabled 1
echo.

echo =======================================================
echo  SUCCESS!
echo   - Cloudflare WARP and Tailscale are ALLOWED.
echo   - TunnelBear is ALLOWED.
echo   - Any other VPN downloaded from Play Store will be
echo     instantly shut off and blocked.
echo   - Downloaded browsers are fully closed without showing PIN.
echo   - Chrome continues working normally.
echo =======================================================
pause
