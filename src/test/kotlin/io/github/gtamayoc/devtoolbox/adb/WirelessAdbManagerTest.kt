package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessAdbManagerTest {

    private val manager = WirelessAdbManager()

    @Test
    fun testValidIps() {
        assertTrue(manager.isValidIp("192.168.1.1"))
        assertTrue(manager.isValidIp("10.0.0.1"))
        assertTrue(manager.isValidIp("172.16.254.1"))
        assertTrue(manager.isValidIp("127.0.0.1"))
        assertTrue(manager.isValidIp(" 192.168.1.100 "))
    }

    @Test
    fun testInvalidIps() {
        assertFalse(manager.isValidIp("256.100.0.1"))
        assertFalse(manager.isValidIp("192.168.1"))
        assertFalse(manager.isValidIp("192.168.1.1.1"))
        assertFalse(manager.isValidIp("abc.def.ghi.jkl"))
        assertFalse(manager.isValidIp(""))
        assertFalse(manager.isValidIp("192.168.1.50:5555"))
    }

    @Test
    fun testValidPorts() {
        assertTrue(manager.isValidPort("5555"))
        assertTrue(manager.isValidPort("1"))
        assertTrue(manager.isValidPort("65535"))
        assertTrue(manager.isValidPort(" 39421 "))
    }

    @Test
    fun testInvalidPorts() {
        assertFalse(manager.isValidPort("0"))
        assertFalse(manager.isValidPort("65536"))
        assertFalse(manager.isValidPort("-1"))
        assertFalse(manager.isValidPort("abcd"))
        assertFalse(manager.isValidPort(""))
    }

    @Test
    fun testIpExtractionFromWlan0Output() {
        val wlan0Output = """
            28: wlan0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc mq state UP group default qlen 3000
                inet 192.168.10.45/24 brd 192.168.10.255 scope global wlan0
                   valid_lft forever preferred_lft forever
                inet6 fe80::d208:f5ff:fe63:1a2b/64 scope link 
                   valid_lft forever preferred_lft forever
        """.trimIndent()

        assertEquals("192.168.10.45", WirelessAdbManager.ipFromAddress(wlan0Output))
        assertNull(WirelessAdbManager.ipFromAddress("28: wlan0: <BROADCAST,MULTICAST> mtu 1500 state DOWN"))
    }

    @Test
    fun testIpExtractionFromRouteOutput() {
        val mobile = "10.20.30.0/24 dev rmnet_data0 proto kernel scope link src 10.20.30.4"
        val vpn = "10.8.0.0/24 dev tun0 proto kernel scope link src 10.8.0.2"
        val ethernet = "192.168.7.0/24 dev eth0 proto kernel scope link src 192.168.7.9"
        val wifi = "192.168.1.0/24 dev wlan1 proto kernel scope link src 192.168.1.88 metric 100"

        assertEquals("192.168.1.88", WirelessAdbManager.ipFromRoutes(listOf(mobile, vpn, ethernet, wifi).joinToString("\n")))
        assertEquals("192.168.7.9", WirelessAdbManager.ipFromRoutes(listOf(mobile, ethernet).joinToString("\n")))
        assertNull(WirelessAdbManager.ipFromRoutes("$mobile\n$vpn"))
        assertNull(WirelessAdbManager.ipFromRoutes("default via 192.168.1.1 dev wlan0"))
    }
}
