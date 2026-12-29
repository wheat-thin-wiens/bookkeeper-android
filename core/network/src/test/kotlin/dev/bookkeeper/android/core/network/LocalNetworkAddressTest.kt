package dev.bookkeeper.android.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAddressTest {

    @Test
    fun rfc1918Ipv4Addresses_areDetectedAsLocal() {
        assertTrue(isLocalNetworkUrl("http://192.168.1.50:8080"))
        assertTrue(isLocalNetworkUrl("http://10.0.0.12"))
        assertTrue(isLocalNetworkUrl("http://172.16.0.5:3000/bookkeeper"))
        assertTrue(isLocalNetworkUrl("http://172.31.255.254"))
        assertTrue(isLocalNetworkUrl("192.168.0.100:8080"))
    }

    @Test
    fun linkLocalAndSharedIpv4Addresses_areDetectedAsLocal() {
        assertTrue(isLocalNetworkUrl("http://169.254.1.10"))
        assertTrue(isLocalNetworkUrl("http://100.64.0.1:8080"))
        assertTrue(isLocalNetworkUrl("http://100.127.255.254"))
    }

    @Test
    fun ipv6LocalAddresses_areDetectedAsLocal() {
        assertTrue(isLocalNetworkUrl("http://[fd00::1]:8080"))
        assertTrue(isLocalNetworkUrl("http://[fc12:3456::1]"))
        assertTrue(isLocalNetworkUrl("http://[fe80::1]:8080"))
    }

    @Test
    fun localHostnamesAndSingleLabelHosts_areDetectedAsLocal() {
        assertTrue(isLocalNetworkUrl("http://bookkeeper.local:8080"))
        assertTrue(isLocalNetworkUrl("http://books.lan"))
        assertTrue(isLocalNetworkUrl("http://bookkeeper.home.arpa"))
        assertTrue(isLocalNetworkUrl("http://bookkeeper.internal"))
        assertTrue(isLocalNetworkUrl("http://bookkeeper:8080"))
    }

    @Test
    fun publicAddressesAndLoopback_areNotDetectedAsLocal() {
        assertFalse(isLocalNetworkUrl("https://books.example.com"))
        assertFalse(isLocalNetworkUrl("http://8.8.8.8:8080"))
        assertFalse(isLocalNetworkUrl("http://172.15.0.1"))
        assertFalse(isLocalNetworkUrl("http://172.32.0.1"))
        assertFalse(isLocalNetworkUrl("http://100.63.255.255"))
        assertFalse(isLocalNetworkUrl("http://100.128.0.1"))
        assertFalse(isLocalNetworkUrl("http://[2001:4860:4860::8888]"))
        assertFalse(isLocalNetworkUrl("http://localhost:8080"))
        assertFalse(isLocalNetworkUrl("http://127.0.0.1:8080"))
        assertFalse(isLocalNetworkUrl("http://[::1]:8080"))
    }

    @Test
    fun blankAndMalformedUrls_returnFalse() {
        assertFalse(isLocalNetworkUrl(""))
        assertFalse(isLocalNetworkUrl("   "))
        assertFalse(isLocalNetworkUrl("http://"))
    }
}
