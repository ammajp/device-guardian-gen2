# 🌐 Home Network Shield & Ad-Free YouTube Guide (Gen 2)

## 1. Why VPNs Bypass Normal Router Blocks (And How Gen 2 Solves It)
When someone opens a third-party VPN app on a phone or PC, all traffic is encrypted inside the VPN tunnel **before** it leaves the device. Your home Wi-Fi router cannot inspect inside an encrypted VPN tunnel.

**Device Guardian Gen 2** solves this with a two-part architecture:
1. **On Android Devices (Even With an Allowed VPN ON):**
   - **Above-the-Tunnel Inspection:** Inspects browser URLs and search queries in real time across Chrome, Firefox, Edge, Brave, Samsung Internet, Opera, and DuckDuckGo—blocking **Adult/Porn** and **Betting/Gambling** sites even while WARP, Tailscale, or TunnelBear is active.
   - **3-Layer DNS Lock (Tamper-Proof):**
     - **Layer 1:** Device Owner `setGlobalPrivateDnsModeSpecifiedHost` + `DISALLOW_CONFIG_PRIVATE_DNS`.
     - **Layer 2:** Real-time `ContentObserver` watchdog on `Settings.Global` (`private_dns_mode` & `private_dns_specifier`) that immediately reverts unauthorized DNS edits.
     - **Layer 3:** Accessibility UI lock that freezes the screen with the 2-minute shifting keypad if someone opens Android `Private DNS`, Wi-Fi `Static DNS`, or Chrome `Use secure DNS` settings.
   - **System-Wide Ad Blocking:** Defaults to **AdGuard Family DNS** (`family.adguard-dns.com`), which strips banner ads, popups, in-app ad SDKs, and trackers across apps and games.
   - **Custom NextDNS / Control D Support:** In the Web Console (`http://<ip>:8888`) or via ADB, you can lock Private DNS to your personal **NextDNS** (`<id>.dns.nextdns.io`) or **Control D** profile to block **Ads + Porn + Betting + Bypass Methods** directly at the DNS layer too.

2. **On Your Home Network / Router:**
   - Use `openwrt_dns_vpn_lockdown.sh` on an OpenWrt router (or equivalent rules on OPNsense/Firewalla/UniFi) to:
     - Redirect all `port 53` DNS traffic to your filtering DNS.
     - Block `port 853` (DoT/DoQ) and DoH bypasses.
     - Block unauthorized VPN ports (`1194`, `51820`, `500`, `4500`, `1701`, `1723`).
   - On Windows PCs, run `windows_dns_adblock_lock.ps1` as Administrator and keep non-admin users on a **Standard Windows account**.

---

## 2. Getting Rid of YouTube & App Ads Completely

| Platform / App | How Ads Are Blocked | Recommended Setup |
| :--- | :--- | :--- |
| **Other Android Apps & Games** | DNS-level AdGuard Family / NextDNS | **Already built into Device Guardian Gen 2** via locked `family.adguard-dns.com` |
| **Windows / Mac / Linux Browsers** | Browser extension / native shield | **Firefox + uBlock Origin** or **Brave Browser** |
| **Android YouTube** | Browser or open-source client | Watch YouTube in **Brave / Firefox + uBlock Origin**, or use **NewPipe** |
| **Android TV / Google TV** | Open-source ad-free TV client | **SmartTube** (supports SponsorBlock + 4K + zero ads) |
| **iPhone / iPad / Smart TV (LG/Samsung)** | Official app streams ads from video CDN | **YouTube Premium** (or watch in **Brave** on iOS) |

> **Why DNS alone cannot block ads inside the official YouTube app:** YouTube serves video ads from the same `googlevideo.com` domains as the videos themselves. Blocking those domains via DNS breaks video playback. Browser/client-level filtering is required for YouTube.
