package com.guardian.devicecontrol

import com.guardian.devicecontrol.manager.AdultFilterEngine
import com.guardian.devicecontrol.manager.AdultFilterEngine.BlockCategory
import com.guardian.devicecontrol.manager.DnsProtectionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Gen2ProtectionUnitTest {

    @Test
    fun adultUrlsAndQueries_areClassifiedAsAdult() {
        assertEquals(BlockCategory.ADULT, AdultFilterEngine.classifyBlockedContent("https://www.pornhub.com/video"))
        assertEquals(BlockCategory.ADULT, AdultFilterEngine.classifyBlockedContent("m.xvideos.com"))
        assertEquals(BlockCategory.ADULT, AdultFilterEngine.classifyBlockedContent("https://google.com/search?q=hentai+watch"))
    }

    @Test
    fun bettingUrlsAndQueries_areClassifiedAsBetting() {
        assertEquals(BlockCategory.BETTING, AdultFilterEngine.classifyBlockedContent("https://www.bet365.com/#/HO/"))
        assertEquals(BlockCategory.BETTING, AdultFilterEngine.classifyBlockedContent("https://1xbet.com/en/live"))
        assertEquals(BlockCategory.BETTING, AdultFilterEngine.classifyBlockedContent("https://baji999.com"))
        assertEquals(BlockCategory.BETTING, AdultFilterEngine.classifyBlockedContent("https://cool.bet/odds"))
        assertEquals(BlockCategory.BETTING, AdultFilterEngine.classifyBlockedContent("https://google.com/search?q=online+casino+roulette"))
    }

    @Test
    fun normalAndBankingUrls_areNotBlocked() {
        assertEquals(BlockCategory.NONE, AdultFilterEngine.classifyBlockedContent("https://github.com/ammajp"))
        assertEquals(BlockCategory.NONE, AdultFilterEngine.classifyBlockedContent("https://www.bkash.com/"))
        assertEquals(BlockCategory.NONE, AdultFilterEngine.classifyBlockedContent("https://alphabet.com/investors"))
        assertEquals(BlockCategory.NONE, AdultFilterEngine.classifyBlockedContent("https://www.betterhelp.com/"))
        assertEquals(BlockCategory.NONE, AdultFilterEngine.classifyBlockedContent("https://stakeholder.company.com/report"))
    }

    @Test
    fun dnsHostValidation_acceptsFilteredAndRejectsBypassHosts() {
        assertEquals("c3a452.dns.nextdns.io", DnsProtectionManager.DEFAULT_DNS_HOST)
        assertTrue(DnsProtectionManager.isValidProtectedDnsHost("c3a452.dns.nextdns.io"))
        assertTrue(DnsProtectionManager.isValidProtectedDnsHost("family.adguard-dns.com"))
        assertTrue(DnsProtectionManager.isValidProtectedDnsHost("family.cloudflare-dns.com"))
        assertTrue(DnsProtectionManager.isValidProtectedDnsHost("family.freedns.controld.com"))
        assertTrue(DnsProtectionManager.isValidProtectedDnsHost("a1b2c3.dns.nextdns.io"))

        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("dns.google"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("8.8.8.8"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("1.1.1.1"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("one.one.one.one"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("dns.adguard-dns.com"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("https://family.adguard-dns.com/dns-query"))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost(""))
        assertFalse(DnsProtectionManager.isValidProtectedDnsHost("localhost"))
    }

    @Test
    fun dnsTamperUiDetection_catchesSettingsAndBrowserDnsScreensWithoutFalsePositives() {
        assertTrue(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.settings",
                "Connections More connection settings Private DNS family.adguard-dns.com"
            )
        )
        assertTrue(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.settings",
                "Wi-Fi IP settings Static Gateway DNS 1 DNS 2"
            )
        )
        assertTrue(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.settings",
                "General management Reset Reset network settings"
            )
        )
        assertTrue(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.chrome",
                "Privacy and security Use secure DNS Choose another provider"
            )
        )

        assertFalse(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.settings",
                "Display Brightness Dark mode Screen timeout"
            )
        )
        assertFalse(
            DnsProtectionManager.isDnsTamperUiScreen(
                "com.android.chrome",
                "https://developer.android.com/work/dpm"
            )
        )
    }
}
