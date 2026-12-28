package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.settings.SavedWirelessDevice
import com.intellij.util.xmlb.XmlSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbSettingsStateTest {

    @Test
    fun testAddAndRetrieveSavedDevice() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.50", 5555, "Test Device")

        assertEquals(1, state.recentWirelessDevices.size)
        assertEquals("192.168.1.50:5555", state.recentWirelessDevices[0])

        assertEquals(1, state.savedDevices.size)
        val dev = state.savedDevices[0]
        assertEquals("192.168.1.50", dev.ip)
        assertEquals(5555, dev.port)
        assertEquals("Test Device", dev.name)
        assertFalse(dev.autoReconnect)
    }

    @Test
    fun testAutoReconnectFlag() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.75", 5555, "Auto Device", autoReconnect = true)

        assertEquals(1, state.savedDevices.size)
        val dev = state.savedDevices[0]
        assertTrue(dev.autoReconnect)
        assertEquals("Auto Device (192.168.1.75:5555)", dev.displayName)
    }

    @Test
    fun testAutoReconnectCanBeDisabled() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.75", 5555, "Auto Device", autoReconnect = true)

        state.saveDevice("192.168.1.75", 5555, "Auto Device", autoReconnect = false)

        assertFalse(state.savedDevices.single().autoReconnect)
    }

    @Test
    fun testAutoReconnectIsKeptWhenNotSpecified() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.75", 5555, "Auto Device", autoReconnect = true)

        state.saveDevice("192.168.1.75", 5555)

        assertTrue(state.savedDevices.single().autoReconnect)
        assertEquals("Auto Device", state.savedDevices.single().name)
    }

    @Test
    fun testCustomPortParsingAndRemoval() {
        val state = AdbSettingsState()
        state.saveDevice("10.0.0.99", 39812, "Wireless Phone")

        assertEquals(1, state.savedDevices.size)
        val dev = state.savedDevices[0]
        assertEquals("10.0.0.99", dev.ip)
        assertEquals(39812, dev.port)

        state.removeSavedDevice("10.0.0.99", 39812)
        assertTrue(state.savedDevices.isEmpty())
        assertTrue(state.recentWirelessDevices.isEmpty())
    }

    @Test
    fun testIgnoredDevicesManagement() {
        val state = AdbSettingsState()
        assertFalse(state.isDeviceIgnored("emulator-5554"))

        state.ignoreDevice("emulator-5554")
        assertTrue(state.isDeviceIgnored("emulator-5554"))
        assertEquals(1, state.ignoredDevices.size)

        // Ignore again shouldn't duplicate
        state.ignoreDevice("emulator-5554")
        assertEquals(1, state.ignoredDevices.size)

        state.ignoreDevice("RF8M10ABCDE")
        assertEquals(2, state.ignoredDevices.size)

        state.unignoreDevice("emulator-5554")
        assertFalse(state.isDeviceIgnored("emulator-5554"))
        assertTrue(state.isDeviceIgnored("RF8M10ABCDE"))

        state.clearIgnoredDevices()
        assertTrue(state.ignoredDevices.isEmpty())
        assertFalse(state.isDeviceIgnored("RF8M10ABCDE"))
    }

    @Test
    fun testXmlSerializationRoundTrip() {
        val original = AdbSettingsState()
        original.customAdbPath = "/path/to/adb"
        original.lastSelectedPackage = "com.example.shopapp"
        original.saveDevice("192.168.1.100", 5555, "Terminal A", autoReconnect = false)
        original.saveDevice("192.168.1.200", 43210, "Terminal B", autoReconnect = true)
        original.ignoreDevice("emulator-5554")
        original.ignoreDevice("USB_DEBUG_123")

        val element = XmlSerializer.serialize(original)
        assertNotNull(element)

        val restored = XmlSerializer.deserialize(element, AdbSettingsState::class.java)
        assertNotNull(restored)

        assertEquals("/path/to/adb", restored.customAdbPath)
        assertEquals("com.example.shopapp", restored.lastSelectedPackage)

        assertEquals(2, restored.recentWirelessDevices.size)
        assertTrue(restored.recentWirelessDevices.contains("192.168.1.100:5555"))
        assertTrue(restored.recentWirelessDevices.contains("192.168.1.200:43210"))

        assertEquals(2, restored.savedDevices.size)
        val dev1 = restored.savedDevices.find { it.ip == "192.168.1.200" }
        assertNotNull(dev1)
        assertEquals(43210, dev1!!.port)
        assertEquals("Terminal B", dev1.name)
        assertTrue(dev1.autoReconnect)

        val dev2 = restored.savedDevices.find { it.ip == "192.168.1.100" }
        assertNotNull(dev2)
        assertFalse(dev2!!.autoReconnect)

        assertEquals(2, restored.ignoredDevices.size)
        assertTrue(restored.isDeviceIgnored("emulator-5554"))
        assertTrue(restored.isDeviceIgnored("USB_DEBUG_123"))
    }
}
