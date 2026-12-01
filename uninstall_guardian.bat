@echo off
title Device Guardian - Decommission & Uninstall
color 0C

echo =======================================================
echo        DEVICE GUARDIAN - DECOMMISSION & UNINSTALL
echo =======================================================
echo.
echo WARNING: This will deactivate Device Owner and uninstall Device Guardian.
echo.
pause

echo [1/2] Removing Device Owner and Admin status...
adb shell dpm remove-active-admin com.guardian.devicecontrol/.receiver.AdminReceiver
echo.

echo [2/2] Uninstalling package...
adb shell pm uninstall com.guardian.devicecontrol
echo.
echo =======================================================
echo Device Guardian has been completely removed.
echo =======================================================
pause
