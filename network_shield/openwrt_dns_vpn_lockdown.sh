#!/bin/sh
# Device Guardian Gen 2 — Home Router (OpenWrt) DNS & VPN Bypass Lockdown
# Enforces network-wide AdGuard Family / AdGuard Home DNS, blocks hardcoded DNS (port 53)
# & DoT/DoQ (port 853), and blocks third-party VPN bypass ports.
#
# Run on an OpenWrt router via SSH:
#   sh openwrt_dns_vpn_lockdown.sh

set -eu

# Target DNS server on LAN or upstream AdGuard Family IPv4 (94.140.14.15)
# Change TARGET_DNS to your local AdGuard Home / Pi-hole LAN IP (e.g. 192.168.1.1) if hosted locally.
TARGET_DNS="${TARGET_DNS:-94.140.14.15}"
TARGET_DNS_ALT="${TARGET_DNS_ALT:-94.140.15.16}"

echo "[1/4] Configuring LAN DHCP DNS advertisement ($TARGET_DNS, $TARGET_DNS_ALT)..."
uci -q delete dhcp.lan.dhcp_option || true
uci add_list dhcp.lan.dhcp_option="6,$TARGET_DNS,$TARGET_DNS_ALT"

echo "[2/4] Enabling DNS Hijack (Redirect all LAN outbound TCP/UDP port 53 to $TARGET_DNS)..."
uci -q delete firewall.dg_dns_hijack || true
uci set firewall.dg_dns_hijack=redirect
uci set firewall.dg_dns_hijack.name="DG2-Force-DNS-Port53"
uci set firewall.dg_dns_hijack.src="lan"
uci set firewall.dg_dns_hijack.proto="tcp udp"
uci set firewall.dg_dns_hijack.src_dport="53"
uci set firewall.dg_dns_hijack.dest_ip="$TARGET_DNS"
uci set firewall.dg_dns_hijack.dest_port="53"
uci set firewall.dg_dns_hijack.target="DNAT"

echo "[3/4] Blocking DoT / DoQ (TCP & UDP port 853) to stop encrypted DNS bypass..."
uci -q delete firewall.dg_block_dot || true
uci set firewall.dg_block_dot=rule
uci set firewall.dg_block_dot.name="DG2-Block-DoT-853"
uci set firewall.dg_block_dot.src="lan"
uci set firewall.dg_block_dot.dest="wan"
uci set firewall.dg_block_dot.proto="tcp udp"
uci set firewall.dg_block_dot.dest_port="853"
uci set firewall.dg_block_dot.target="REJECT"

echo "[4/4] Blocking standard third-party VPN ports (OpenVPN, WireGuard, IPsec, L2TP, PPTP)..."
for spec in \
    "dg_vpn_ovpn:tcp udp:1194" \
    "dg_vpn_wg:udp:51820" \
    "dg_vpn_ike:udp:500 4500" \
    "dg_vpn_l2tp:tcp udp:1701" \
    "dg_vpn_pptp:tcp:1723"
do
    rule_id=$(echo "$spec" | cut -d: -f1)
    proto=$(echo "$spec" | cut -d: -f2)
    ports=$(echo "$spec" | cut -d: -f3)
    uci -q delete "firewall.$rule_id" || true
    uci set "firewall.$rule_id=rule"
    uci set "firewall.$rule_id.name=DG2-Block-$rule_id"
    uci set "firewall.$rule_id.src=lan"
    uci set "firewall.$rule_id.dest=wan"
    uci set "firewall.$rule_id.proto=$proto"
    uci set "firewall.$rule_id.dest_port=$ports"
    uci set "firewall.$rule_id.target=REJECT"
done

uci commit dhcp
uci commit firewall
/etc/init.d/dnsmasq restart
/etc/init.d/firewall restart

echo "Done! Tip: Install 'banip' + 'adguardhome' on OpenWrt to also block stealth VPN IPs on TCP 443 and DoH endpoints."
