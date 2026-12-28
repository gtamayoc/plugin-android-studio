package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

        val match = Regex("""inet\s+([0-9.]+)/\d+""").find(wlan0Output)
        assertNotNull(match)
        val extractedIp = match!!.groupValues[1]
        assertEquals("192.168.10.45", extractedIp)
        assertTrue(manager.isValidIp(extractedIp))
    }

    @Test
    fun testIpExtractionFromRouteOutput() {
        val routeOutput = "default via 192.168.1.1 dev wlan0 proto dhcp src 192.168.1.88 metric 100"
        val match = Regex("""src\s+([0-9.]+)""").find(routeOutput)
        assertNotNull(match)
        val extractedIp = match!!.groupValues[1]
        assertEquals("192.168.1.88", extractedIp)
        assertTrue(manager.isValidIp(extractedIp))
    }
}
