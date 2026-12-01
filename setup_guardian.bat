@echo off
title Device Guardian - Automated Install & Provisioner
color 0A

echo =======================================================
echo     DEVICE GUARDIAN - ONE-CLICK INSTALL & PROVISION
echo =======================================================
echo.

echo [1/5] Checking connected phone via ADB...
adb devices
echo.

REM Check if a device is connected
adb get-state 1>nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo [!] Phone not detected by ADB!
    echo Please make sure on your Huawei phone:
    echo   1. Settings - About phone - Tap "Build number" 7 times
    echo   2. Settings - System - Developer options - Turn ON "USB debugging"
    echo   3. Turn ON "Allow ADB debugging in charge only mode"
    echo   4. On the phone screen prompt, check "Always allow" and tap "OK"
    echo.
    pause
    exit /b 1
)

echo [2/5] Installing Device Guardian Gen 2 APK onto phone...
if exist "%~dp0Device-Guardian-Gen2.apk" (
    adb install -r -g "%~dp0Device-Guardian-Gen2.apk"
) else (
    adb install -r -g "%~dp0Device-Guardian.apk"
)
if %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Failed to install APK!
    pause
    exit /b %ERRORLEVEL%
)
echo [OK] APK successfully installed!
echo.

echo [3/5] Setting Device Owner privileges...
adb shell dpm set-device-owner com.guardian.devicecontrol/.receiver.AdminReceiver
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [ERROR] Failed to set Device Owner!
    echo Ensure all accounts (Google, WhatsApp, etc.) are temporarily removed from:
    echo Phone Settings - Accounts - Remove account.
    echo.
    pause
    exit /b %ERRORLEVEL%
)
echo [OK] Device Owner granted! Anti-tamper and uninstallation lockdown active!
echo.

echo [4/5] Granting Overlay, Usage Stats, and Secure Settings permissions...
adb shell appops set com.guardian.devicecontrol SYSTEM_ALERT_WINDOW allow
adb shell appops set com.guardian.devicecontrol GET_USAGE_STATS allow
adb shell pm grant com.guardian.devicecontrol android.permission.WRITE_SECURE_SETTINGS
echo.

echo [5/5] Activating Accessibility Service and locking DNS to c3a452.dns.nextdns.io...
adb shell settings put secure enabled_accessibility_services com.guardian.devicecontrol/com.guardian.devicecontrol.service.OverlayLockService
adb shell settings put secure accessibility_enabled 1
adb shell settings put global private_dns_mode hostname
adb shell settings put global private_dns_specifier c3a452.dns.nextdns.io
adb shell am broadcast -a com.guardian.devicecontrol.ACTION_SET_PROTECTED_DNS --es host "c3a452.dns.nextdns.io" --es code "67773"
echo.

echo =======================================================
echo   SUCCESS! Device Guardian is 100% active on your phone!
echo =======================================================
echo  - Uninstallation is LOCKED in Android Settings.
echo  - App icon is HIDDEN from the launcher drawer.
echo  - Any newly installed app will be QUARANTINED by default.
echo  - You can now re-add your Google account in Settings - Accounts.
echo =======================================================
pause
