@echo off
title Device Guardian - Remote App Approval
color 0B

echo =======================================================
echo         DEVICE GUARDIAN - REMOTE APP APPROVER
echo =======================================================
echo.

set /p PKG="Enter Target Package Name to Approve (e.g. com.spotify.music): "
set /p CODE="Enter Master Passcode (default is ADMIN2026, press Enter for default): "

if "%CODE%"=="" set CODE=ADMIN2026

echo.
echo Sending approval broadcast for: %PKG% ...
adb shell am broadcast -a com.app.ACTION_APPROVE_PACKAGE --es pkg "%PKG%" --es code "%CODE%"
echo.
pause
