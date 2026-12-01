package com.guardian.devicecontrol.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * AdultFilterEngine (Gen 2 Content Shield) provides real-time website and search filtering
 * against BOTH adult/pornographic sites AND betting/gambling/casino platforms.
 *
 * Capabilities:
 * 1. High-precision adult & betting domain and word-boundary keyword detection.
 * 2. Real-time URL and search query inspection across Chrome, Firefox, Edge, Brave, Opera, and Samsung Internet.
 * 3. Managed Enterprise Configurations (DoH synced to DnsProtectionManager, URLBlocklist, SafeBrowsing).
 * 4. Remains 100% active even when allowed VPNs (WARP, Tailscale, TunnelBear, etc.) are switched ON.
 */
object AdultFilterEngine {

    private const val TAG = "AdultFilterEngine"
    private const val PREFS_NAME = "guardian_content_shield_prefs"
    private const val KEY_ADULT_BLOCKED_COUNT = "adult_blocked_count"
    private const val KEY_BETTING_BLOCKED_COUNT = "betting_blocked_count"

    // Legacy constant kept for backward compatibility
    const val CLOUDFLARE_FAMILY_DNS_HOST = DnsProtectionManager.PRESET_CLOUDFLARE_FAMILY
    const val CLOUDFLARE_FAMILY_DOH_URL = "https://family.cloudflare-dns.com/dns-query"

    enum class BlockCategory {
        NONE,
        ADULT,
        BETTING
    }

    // High-traffic adult / explicit domain signatures
    private val KNOWN_ADULT_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "chaturbate.com", "stripchat.com", "onlyfans.com", "cam4.com",
        "spankbang.com", "eporner.com", "beeg.com", "tube8.com", "tnaflix.com",
        "brazzers.com", "bangbros.com", "naughtyamerica.com", "rule34.xxx", "hentaihaven.xxx",
        "xhamsterlive.com", "livejasmin.com", "bongacams.com", "camsoda.com", "flirt4free.com",
        "myfreecams.com", "adultwork.com", "fapdu.com", "hqporner.com", "motherless.com",
        "heavy-r.com", "xxxbunker.com", "daftsex.com", "erome.com", "bdsmlr.com",
        "fetlife.com", "leakgirls.com", "thothub.to", "coomer.party", "coomer.su",
        "kemono.party", "kemono.su", "nhentai.net", "hitomi.la", "e-hentai.org",
        "luscious.net", "fakku.net", "tsumino.com", "pururin.io", "javhd.com",
        "javmost.com", "missav.com", "jable.tv", "tktube.com", "empflix.com",
        "sunporno.com", "thumbzilla.com", "nuvid.com", "pornhat.com", "pornktube.com",
        "czechav.com", "realitykings.com", "twistys.com", "wicked.com", "evilangel.com",
        "digitalplayground.com", "playboy.com", "penthouse.com", "hustler.com", "sex.com",
        "porn.com", "xxx.com", "vporn.com", "porn300.com", "txxx.com",
        "tubepornclassic.com", "youjizz.com", "pornmd.com", "zbporn.com", "porntrex.com",
        "fuq.com", "iceporn.com", "yespornplease.com", "alohatube.com", "fapster.xxx",
        "pornone.com", "palimas.com", "porn00.org", "porn555.com", "porndoe.com",
        "pornhat.one", "cliphunter.com", "drfaptastic.com", "slutload.com", "gotporn.com"
    )

    // Major international & regional betting, sportsbook, crash-game, and online casino domains
    private val KNOWN_BETTING_DOMAINS = setOf(
        "bet365.com", "1xbet.com", "1xbit.com", "melbet.com", "mostbet.com",
        "betway.com", "22bet.com", "parimatch.com", "betfair.com", "bwin.com",
        "unibet.com", "williamhill.com", "ladbrokes.com", "paddypower.com", "coral.co.uk",
        "skybet.com", "betfred.com", "betvictor.com", "boylesports.com", "888sport.com",
        "888casino.com", "888poker.com", "pokerstars.com", "partypoker.com", "ggpoker.com",
        "draftkings.com", "fanduel.com", "betmgm.com", "caesars.com", "espnbet.com",
        "betrivers.com", "hardrock.bet", "pointsbet.com", "stake.com", "stake.us",
        "roobet.com", "bc.game", "rollbit.com", "duelbits.com", "gamdom.com",
        "dafabet.com", "1win.com", "1win.pro", "pin-up.bet", "pin-up.casino",
        "linebet.com", "megapari.com", "betwinner.com", "10cric.com", "paripesa.com",
        "betano.com", "bovada.lv", "betonline.ag", "mybookie.ag", "betus.com.pa",
        "baji.live", "baji999.com", "bj88.com", "jeetbuzz.com", "crickex.com",
        "mcwcasino.com", "babu88.com", "nagad88.com", "jaya9.com", "krikya.com",
        "tk999.com", "marvelbet.com", "betvisa.com", "mostplay.com", "casinodays.com",
        "leovegas.com", "betsson.com", "betsafe.com", "rizk.com", "mrgreen.com",
        "bitcasino.io", "sportsbet.io", "cloudbet.com", "fortunejack.com", "thunderpick.io",
        "polymarket.com"
    )

    // Specific adult query/path tokens with strict word-boundary matching to prevent false positives
    private val EXPLICIT_KEYWORDS = setOf(
        "porn", "porno", "pornography", "xxx", "xvideos", "pornhub", "xnxx",
        "xhamster", "hentai", "nsfw", "erome", "blowjob", "handjob", "creampie",
        "dildo", "masturbat", "masturbation", "cumshot", "deepthroat", "threesome",
        "gangbang", "milf", "nude", "nudes", "nudity", "hardcore", "fetish",
        "chaturbate", "stripchat", "camsoda", "cam4", "livejasmin", "bongacams",
        "erotic", "erotica", "bukkake", "fapping", "fapdu", "jizz"
    )

    // Unambiguous betting / gambling tokens (avoiding normal English words like 'bet', 'stake', 'slot')
    private val BETTING_KEYWORDS = setOf(
        "bet365", "1xbet", "melbet", "mostbet", "betway", "22bet", "parimatch",
        "betfair", "unibet", "williamhill", "ladbrokes", "paddypower", "skybet",
        "888casino", "888sport", "pokerstars", "ggpoker", "draftkings", "fanduel",
        "betmgm", "roobet", "bcgame", "rollbit", "duelbits", "dafabet", "1win",
        "linebet", "megapari", "betwinner", "10cric", "paripesa", "betano", "bovada",
        "baji999", "jeetbuzz", "crickex", "babu88", "nagad88", "jaya9", "krikya",
        "tk999", "marvelbet", "betvisa", "mostplay", "leovegas", "bitcasino",
        "sportsbet", "cloudbet", "sportsbook", "gambling", "gamble", "casino",
        "roulette", "blackjack", "baccarat", "onlinebetting", "sportbet", "aviatorbet"
    )

    // Wildcard URL patterns for Chromium Enterprise Policy (URLBlocklist)
    val CHROME_ENTERPRISE_URL_BLOCKLIST = arrayOf(
        // Adult / Porn
        "*://*porn*/*",
        "*://*xxx*/*",
        "*://*xvideos*/*",
        "*://*xnxx*/*",
        "*://*xhamster*/*",
        "*://*redtube*/*",
        "*://*youporn*/*",
        "*://*chaturbate*/*",
        "*://*stripchat*/*",
        "*://*onlyfans*/*",
        "*://*cam4*/*",
        "*://*spankbang*/*",
        "*://*eporner*/*",
        "*://*beeg*/*",
        "*://*tube8*/*",
        "*://*tnaflix*/*",
        "*://*brazzers*/*",
        "*://*bangbros*/*",
        "*://*naughtyamerica*/*",
        "*://*hentai*/*",
        "*://*erome*/*",
        "*://*livejasmin*/*",
        "*://*bongacams*/*",
        "*://*camsoda*/*",
        "*://*myfreecams*/*",
        "*://*thothub*/*",
        "*://*coomer*/*",
        "*://*nhentai*/*",
        "*://*jable*/*",
        "*://*missav*/*",
        "*://*youjizz*/*",
        "*://*pornmd*/*",
        "*://*fuq*/*",
        // Betting / Gambling / Casino
        "*://*.bet/*",
        "*://*.casino/*",
        "*://*bet365*/*",
        "*://*1xbet*/*",
        "*://*melbet*/*",
        "*://*mostbet*/*",
        "*://*betway*/*",
        "*://*22bet*/*",
        "*://*parimatch*/*",
        "*://*betfair*/*",
        "*://*draftkings*/*",
        "*://*fanduel*/*",
        "*://*stake.com/*",
        "*://*stake.us/*",
        "*://*roobet*/*",
        "*://*bc.game/*",
        "*://*rollbit*/*",
        "*://*dafabet*/*",
        "*://*linebet*/*",
        "*://*megapari*/*",
        "*://*betwinner*/*",
        "*://*baji.live/*",
        "*://*baji999*/*",
        "*://*jeetbuzz*/*",
        "*://*crickex*/*",
        "*://*babu88*/*",
        "*://*nagad88*/*",
        "*://*krikya*/*",
        "*://*marvelbet*/*",
        "*://*casino*/*",
        "*://*gambl*/*",
        "*://*sportsbook*/*",
        "*://*pokerstars*/*"
    )

    /**
     * Classifies whether a candidate string (URL, domain, or search text) targets
     * an adult/pornographic site or a betting/gambling site.
     */
    fun classifyBlockedContent(rawInput: String?): BlockCategory {
        if (rawInput.isNullOrBlank()) return BlockCategory.NONE

        val decoded = try {
            URLDecoder.decode(rawInput, "UTF-8").lowercase(Locale.ROOT)
        } catch (_: Exception) {
            rawInput.lowercase(Locale.ROOT)
        }

        val host = extractHost(decoded)

        // 1. Check host / domain matches first
        if (matchesDomainSet(decoded, host, KNOWN_ADULT_DOMAINS)) {
            Log.w(TAG, "Adult domain matched in '$rawInput'")
            return BlockCategory.ADULT
        }

        if (matchesDomainSet(decoded, host, KNOWN_BETTING_DOMAINS) || host.endsWith(".bet") || host.endsWith(".casino")) {
            Log.w(TAG, "Betting/Gambling domain matched in '$rawInput'")
            return BlockCategory.BETTING
        }

        // 2. Tokenized word-boundary inspection on URL path and search query
        val tokens = decoded.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        for (token in tokens) {
            if (EXPLICIT_KEYWORDS.contains(token)) {
                Log.w(TAG, "Explicit keyword token matched: '$token' in '$rawInput'")
                return BlockCategory.ADULT
            }
            if (BETTING_KEYWORDS.contains(token)) {
                Log.w(TAG, "Betting keyword token matched: '$token' in '$rawInput'")
                return BlockCategory.BETTING
            }
        }

        return BlockCategory.NONE
    }

    private fun extractHost(decodedLower: String): String {
        val candidate = if (decodedLower.startsWith("http://") || decodedLower.startsWith("https://")) {
            decodedLower
        } else {
            "https://$decodedLower"
        }
        return try {
            URI(candidate).host?.lowercase(Locale.ROOT) ?: ""
        } catch (_: Exception) {
            candidate.substringAfter("://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringBefore(":")
                .lowercase(Locale.ROOT)
        }
    }

    private fun matchesDomainSet(decoded: String, host: String, domains: Set<String>): Boolean {
        for (domain in domains) {
            if (host == domain || host.endsWith(".$domain")) {
                return true
            }
            // Only match substring when surrounded by non-alphanumeric boundaries or start/end
            if (Regex("(^|[^a-z0-9])${Regex.escape(domain)}([^a-z0-9]|$)").containsMatchIn(decoded)) {
                return true
            }
        }
        return false
    }

    /**
     * Backward-compatible boolean helper covering both adult and betting blocks.
     */
    fun isAdultUrlOrSearch(rawInput: String?): Boolean {
        return classifyBlockedContent(rawInput) != BlockCategory.NONE
    }

    fun recordBlockedEvent(context: Context, category: BlockCategory) {
        if (category == BlockCategory.NONE) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (category == BlockCategory.BETTING) KEY_BETTING_BLOCKED_COUNT else KEY_ADULT_BLOCKED_COUNT
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
    }

    fun getAdultBlockedCount(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ADULT_BLOCKED_COUNT, 0)
    }

    fun getBettingBlockedCount(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BETTING_BLOCKED_COUNT, 0)
    }

    /**
     * Pushes enterprise managed configurations to Chromium browsers using DevicePolicyManager.
     * Syncs DNS-over-HTTPS (DoH) with DnsProtectionManager, enforces Enhanced SafeBrowsing,
     * disables Incognito Mode, and applies the Adult + Betting URLBlocklist.
     */
    fun applyChromeEnterpriseProtection(context: Context) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
        val admin = ComponentName(context, "com.guardian.devicecontrol.receiver.AdminReceiver")

        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            Log.w(TAG, "Device Owner not active; Chromium Enterprise managed restrictions deferred.")
            return
        }

        val dohUrl = DnsProtectionManager.getInstance(context).getDohTemplateUrl()

        val chromiumPackages = listOf(
            "com.android.chrome",
            "com.google.android.apps.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "com.microsoft.emmx",
            "com.brave.browser"
        )

        val bundle = Bundle().apply {
            // 1. Force Secure DNS-over-HTTPS (DoH) using locked DNS provider
            putString("DnsOverHttpsMode", "secure")
            putString("DnsOverHttpsTemplates", dohUrl)

            // 2. Maximum Safe Browsing Protection (2 = Enhanced Safe Browsing)
            putInt("SafeBrowsingProtectionLevel", 2)

            // 3. Disable Incognito Mode (1 = Disabled) to prevent bypassing history & policies
            putInt("IncognitoModeAvailability", 1)

            // 4. Enterprise Native URL Blocklist (Adult + Betting)
            putStringArray("URLBlocklist", CHROME_ENTERPRISE_URL_BLOCKLIST)
        }

        for (pkg in chromiumPackages) {
            try {
                dpm.setApplicationRestrictions(admin, pkg, bundle)
                Log.i(TAG, "Enterprise Managed Configuration (DoH=$dohUrl) pushed to $pkg")
            } catch (e: Exception) {
                Log.e(TAG, "Failed pushing managed configurations to $pkg", e)
            }
        }
    }
}
