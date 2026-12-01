<#
.SYNOPSIS
    Device Guardian Gen 2 — Windows DNS, Ad-Shield & Browser Policy Enforcer.
.DESCRIPTION
    1. Locks active network adapters to AdGuard Family DNS (94.140.14.15 / 94.140.15.16)
       or custom NextDNS / Control D IPv4 addresses.
    2. Configures Chrome & Microsoft Edge enterprise Registry policies:
       - Forces Secure DNS-over-HTTPS (DoH) to https://family.adguard-dns.com/dns-query
       - Blocks major Adult & Betting/Gambling URLs via URLBlocklist
       - Disables Incognito/InPrivate mode (optional toggle)
    Run in an elevated PowerShell (Run as Administrator).
#>

param(
    [string]$PrimaryDns = "94.140.14.15",
    [string]$SecondaryDns = "94.140.15.16",
    [string]$DohTemplate = "https://family.adguard-dns.com/dns-query",
    [switch]$DisableIncognito
)

$isAdmin = ([Security.Principal.WindowsPrincipal] [Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Error "Please run this script as Administrator."
    exit 1
}

Write-Host "[1/3] Locking active network adapter DNS to $PrimaryDns / $SecondaryDns..." -ForegroundColor Cyan
$adapters = Get-NetAdapter | Where-Object { $_.Status -eq "Up" }
foreach ($adapter in $adapters) {
    Set-DnsClientServerAddress -InterfaceIndex $adapter.ifIndex -ServerAddresses ($PrimaryDns, $SecondaryDns)
    Write-Host "  -> Applied to $($adapter.Name)"
}

$blocklist = @(
    "*://*porn*/*", "*://*xxx*/*", "*://*xvideos*/*", "*://*xnxx*/*", "*://*xhamster*/*",
    "*://*redtube*/*", "*://*youporn*/*", "*://*chaturbate*/*", "*://*onlyfans*/*",
    "*://*.bet/*", "*://*.casino/*", "*://*bet365*/*", "*://*1xbet*/*", "*://*melbet*/*",
    "*://*mostbet*/*", "*://*betway*/*", "*://*22bet*/*", "*://*parimatch*/*",
    "*://*draftkings*/*", "*://*fanduel*/*", "*://*stake.com/*", "*://*roobet*/*",
    "*://*baji999*/*", "*://*jeetbuzz*/*", "*://*crickex*/*", "*://*casino*/*", "*://*gambl*/*"
)

$browserPaths = @(
    "HKLM:\SOFTWARE\Policies\Google\Chrome",
    "HKLM:\SOFTWARE\Policies\Microsoft\Edge"
)

Write-Host "[2/3] Applying Chrome & Edge Enterprise DoH + Adult/Betting URLBlocklist policies..." -ForegroundColor Cyan
foreach ($basePath in $browserPaths) {
    if (-not (Test-Path $basePath)) {
        New-Item -Path $basePath -Force | Out-Null
    }
    Set-ItemProperty -Path $basePath -Name "DnsOverHttpsMode" -Value "secure" -Type String
    Set-ItemProperty -Path $basePath -Name "DnsOverHttpsTemplates" -Value $DohTemplate -Type String
    Set-ItemProperty -Path $basePath -Name "SafeBrowsingProtectionLevel" -Value 2 -Type DWord
    if ($DisableIncognito) {
        Set-ItemProperty -Path $basePath -Name "IncognitoModeAvailability" -Value 1 -Type DWord
        Set-ItemProperty -Path $basePath -Name "InPrivateModeAvailability" -Value 1 -Type DWord
    }

    $urlBlockPath = Join-Path $basePath "URLBlocklist"
    if (Test-Path $urlBlockPath) {
        Remove-Item -Path $urlBlockPath -Recurse -Force
    }
    New-Item -Path $urlBlockPath -Force | Out-Null
    for ($i = 0; $i -lt $blocklist.Count; $i++) {
        Set-ItemProperty -Path $urlBlockPath -Name ($i + 1).ToString() -Value $blocklist[$i] -Type String
    }
    Write-Host "  -> Policy applied: $basePath"
}

Write-Host "[3/3] Flushing Windows DNS cache..." -ForegroundColor Cyan
Clear-DnsClientCache

Write-Host "`nDone! Keep family members on a Standard (non-Admin) Windows account so they cannot revert these settings." -ForegroundColor Green
Write-Host "For YouTube ads: use Firefox + uBlock Origin or Brave Browser." -ForegroundColor Yellow
