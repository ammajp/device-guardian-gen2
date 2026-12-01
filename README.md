# 🛡️ Device Guardian Gen 2

> **2nd-Generation Anti-Bypass Parental Control, Anti-DNS-Tamper, VPN-Immune Content Shield & Home Network Suite**  
> *Target SDK 34 (Android 14) • Min SDK 24 (Android 7.0+) • Native Kotlin + OpenWrt/Windows Companion Shield*

[![Generation](https://img.shields.io/badge/Generation-Gen%202%20(v2.0.0)-blue.svg)](#)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20%2B%20Network-green.svg)](https://android.com)
[![Security](https://img.shields.io/badge/Security-Device%20Owner%20%2B%20DNS%20Locked-red.svg)](https://developer.android.com/work/dpm)
[![License](https://img.shields.io/badge/License-Apache%202.0-lightgrey.svg)](LICENSE)

---

## 🆕 What's New in Gen 2

1. **🔒 3-Layer Anti-DNS-Change Lock (`DnsProtectionManager`)**
   - **Default Locked DNS:** Locks Android Private DNS & Chromium DoH to `c3a452.dns.nextdns.io` (with support for AdGuard Family, Control D, Cloudflare Family, or custom DoT hostnames in the Web Console).
   - **Device Owner DPM Lock:** Enforces `setGlobalPrivateDnsModeSpecifiedHost` + `UserManager.DISALLOW_CONFIG_PRIVATE_DNS`.
   - **Real-Time `ContentObserver` + 2-Second Watchdog:** Monitors `Settings.Global` (`private_dns_mode` and `private_dns_specifier`) and instantaneously reverts any unauthorized modification while triggering lockdown.
   - **Accessibility UI Tamper Lock:** Intercepts Android **Private DNS** settings, **Wi-Fi Static DNS** edits, **Reset network settings**, and Chrome **Use secure DNS** screens, ejecting to Home and locking the screen with the **2-Minute Shifting Keypad**.
2. **🚫 VPN-Immune Adult + Betting/Gambling Content Shield (`AdultFilterEngine`)**
   - Allows approved VPNs (e.g. Cloudflare WARP, Tailscale, TunnelBear) to stay usable while **blocking both Porn/Adult AND Betting/Gambling/Casino websites** above the VPN tunnel in real time across Chrome, Firefox, Edge, Brave, Opera, Samsung Internet, and DuckDuckGo.
   - Pushes Chromium Enterprise `URLBlocklist` and locked DoH to Chrome, Edge, and Brave.
3. **🧹 System-Wide In-App Ad Blocking**
   - Defaults Private DNS to **AdGuard Family (`family.adguard-dns.com`)** to strip banner ads, trackers, and in-app ad SDKs across games and applications, with 1-click presets for **Control D Family** (`family.freedns.controld.com`), **Cloudflare Family** (`family.cloudflare-dns.com`), or a custom **NextDNS / Control D** DoT host in the Web Console (`http://<ip>:8888`).
4. **🌐 Home Network & YouTube Ad-Free Toolkit ([`network_shield/`](network_shield/NETWORK_AND_YOUTUBE_AD_GUIDE.md))**
   - [`openwrt_dns_vpn_lockdown.sh`](network_shield/openwrt_dns_vpn_lockdown.sh) — Router-level DNS hijack (port 53), DoT/DoQ block (port 853), and third-party VPN port lockdown.
   - [`windows_dns_adblock_lock.ps1`](network_shield/windows_dns_adblock_lock.ps1) — Windows adapter DNS lock + Chrome/Edge Registry DoH & Adult/Betting `URLBlocklist`.
   - [`NETWORK_AND_YOUTUBE_AD_GUIDE.md`](network_shield/NETWORK_AND_YOUTUBE_AD_GUIDE.md) — Guide for router filtering and removing YouTube ads cleanly (Firefox + uBlock Origin, Brave, SmartTube, NewPipe, YouTube Premium).

---

## 🔒 Core Features Carried Forward from Gen 1

- **Device Owner Uninstallation Immunity** (`setup_guardian.bat`)
- **2-Minute Shifting Keypad Anti-Tamper Lockdown** (`LockdownStaticActivity`)
- **Unauthorized VPN & Downloaded Browser Enforcement** (`UsageQuotaManager` + `PackageInstallReceiver`)
- **Local Web Admin Console (`http://<device-ip>:8888`)** limited to **4 sessions/day** (`GuardianWebServer`)
- **Banking & MFS Zero-Interference Immunity** (bKash, Nagad, Rocket, Upay, Cellfin, banks & wallets exempt from quarantine, overlays, and accessibility inspection)
- **Cyclic Country-Capital & 500-English-Analogy Unlock Challenges**

---

## 🚀 Quick Start

### Android Phone (USB / Wireless ADB)
1. Build or download `Device-Guardian-Gen2.apk`.
2. For fresh provisioning (Device Owner): run `setup_guardian.bat`.
3. For updating an existing Gen 1 device with Gen 2 DNS Lock + Betting Shield: run `apply_family_protection.bat`.
4. Open the Web Console at `http://localhost:8888` (or `http://<phone-ip>:8888`) to view blocked Adult/Betting/DNS-tamper counts or lock a custom NextDNS/Control D DoT hostname.

### ADB Remote DNS Lock Command
```bash
adb shell am broadcast -a com.guardian.devicecontrol.ACTION_SET_PROTECTED_DNS --es host "c3a452.dns.nextdns.io" --es code "67773"
```

---

## 📄 License
Open-source under the [Apache 2.0 License](LICENSE).
