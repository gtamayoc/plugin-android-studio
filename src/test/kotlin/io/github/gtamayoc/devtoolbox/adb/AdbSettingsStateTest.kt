package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.settings.SavedWirelessDevice
import com.intellij.openapi.util.JDOMUtil
import com.intellij.util.xmlb.XmlSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AdbSettingsStateTest {

    @Test
    fun testAddAndRetrieveSavedDevice() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.50", 5555, "Test Device")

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
    fun testUpdatedPortReplacesTheOldOne() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.75", 40393, "Added by hand")
        state.saveDevice("192.168.1.75", 36095, "Phone", autoReconnect = true)
        state.saveDevice("192.168.1.80", 36095, "Other")

        state.updatePort("192.168.1.75", 36095, 40393)
        state.updatePort("192.168.1.99", 36095, 40393)

        assertEquals(listOf("Other (192.168.1.80:36095)", "Phone (192.168.1.75:40393)"), state.savedDevices.map { it.displayName })
        assertTrue(state.savedDevices.last().autoReconnect)
    }

    /** Al escribir mal el puerto de un dispositivo guardado se crea otra entrada, que después toma el puerto correcto. */
    @Test
    fun testUpdatedPortKeepsTheNameAndAutoReconnectOfTheReplacedDevice() {
        val state = AdbSettingsState()
        state.saveDevice("192.168.1.75", 5555, "Phone", autoReconnect = true)
        state.saveDevice("192.168.1.75", 5556, autoReconnect = false)

        state.updatePort("192.168.1.75", 5556, 5555)

        val saved = state.savedDevices.single()
        assertEquals("Phone (192.168.1.75:5555)", saved.displayName)
        assertTrue(saved.autoReconnect)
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

        state.deleteSavedDevice("10.0.0.99", 5555)
        assertEquals(1, state.savedDevices.size)
        state.deleteSavedDevice("10.0.0.99", 39812)
        assertTrue(state.savedDevices.isEmpty())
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

        state.clearIgnoredDevices()
        assertTrue(state.ignoredDevices.isEmpty())
        assertFalse(state.isDeviceIgnored("RF8M10ABCDE"))
    }

    @Test
    fun testInvalidSavedPackagesAreIgnored() {
        val state = AdbSettingsState()
        state.projectPackages = mapOf("/shop" to "com.example;reboot")
        state.lastSelectedPackage = "$(reboot)"

        assertNull(state.getPackageForProject("/shop"))
        assertNull(state.getPackageForProject(""))

        state.setPackageForProject("/shop", "com.example.shop")
        state.setPackageForProject("/shop", "a|b")
        assertEquals("com.example.shop", state.getPackageForProject("/shop"))
        assertEquals("com.example.shop", state.lastSelectedPackage)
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

    @Test
    fun testOnlyTheLastSavedDevicesAreKept() {
        val state = AdbSettingsState()
        for (host in 1..35) state.saveDevice("10.0.0.$host")

        assertEquals(30, state.savedDevices.size)
        assertEquals("10.0.0.35", state.savedDevices.first().ip)

        state.clearSavedDevices()
        assertTrue(state.savedDevices.isEmpty())
    }

    /** Archivo generado por la versión 1.0.0, que además guardaba `recentWirelessDevices` y `lastConnected`. */
    @Test
    fun testSettingsFromVersion100AreKept() {
        val saved = """
            <AdbSettingsState>
              <option name="customAdbPath" value="C:\sdk\platform-tools\adb.exe" />
              <option name="ignoredDevices">
                <list>
                  <option value="emulator-5554" />
                </list>
              </option>
              <option name="lastSelectedPackage" value="com.example.shop.debug" />
              <option name="pollingIntervalSeconds" value="10" />
              <option name="projectPackages">
                <map>
                  <entry key="C:/projects/shop" value="com.example.shop.debug" />
                </map>
              </option>
              <option name="recentWirelessDevices">
                <list>
                  <option value="192.168.1.50:5555" />
                  <option value="192.168.1.60:40123" />
                </list>
              </option>
              <option name="savedDevices">
                <list>
                  <SavedWirelessDevice>
                    <option name="autoReconnect" value="true" />
                    <option name="ip" value="192.168.1.50" />
                    <option name="lastConnected" value="1766930000000" />
                    <option name="name" value="Phone" />
                  </SavedWirelessDevice>
                  <SavedWirelessDevice>
                    <option name="ip" value="192.168.1.60" />
                    <option name="lastConnected" value="1766930000000" />
                    <option name="name" value="Tablet" />
                    <option name="port" value="40123" />
                  </SavedWirelessDevice>
                </list>
              </option>
            </AdbSettingsState>
        """.trimIndent()

        val state = AdbSettingsState()
        state.loadState(XmlSerializer.deserialize(JDOMUtil.load(saved), AdbSettingsState::class.java))

        assertEquals("C:\\sdk\\platform-tools\\adb.exe", state.customAdbPath)
        assertEquals(listOf("emulator-5554"), state.ignoredDevices)
        assertEquals("com.example.shop.debug", state.lastSelectedPackage)
        assertEquals("com.example.shop.debug", state.getPackageForProject("C:/projects/shop"))
        assertEquals(10, state.pollingIntervalSeconds)
        assertEquals(
            listOf(
                SavedWirelessDevice("192.168.1.50", 5555, "Phone", autoReconnect = true),
                SavedWirelessDevice("192.168.1.60", 40123, "Tablet")
            ),
            state.savedDevices
        )

        state.saveDevice("192.168.1.70")
        assertEquals(3, state.savedDevices.size)
    }

    /** El sondeo, los avisos y el guardado del IDE usan los ajustes desde hilos distintos. */
    @Test
    fun testChangesFromSeveralThreadsAreNotLost() {
        val state = AdbSettingsState()
        val writers = (1..4).map { writer ->
            Callable {
                for (n in 1..200) {
                    state.ignoreDevice("device-$writer-$n")
                    state.setPackageForProject("/project-$writer-$n", "com.example.app")
                    state.saveDevice("10.0.$writer.$n")
                    state.deleteSavedDevice("10.0.$writer.$n", 5555)
                }
            }
        }
        val readers = (1..2).map {
            Callable {
                repeat(100) {
                    XmlSerializer.serialize(state)
                    state.savedDevices.forEach { device -> device.target }
                }
            }
        }

        val pool = Executors.newFixedThreadPool(writers.size + readers.size)
        try {
            pool.invokeAll(writers + readers).forEach { it.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }

        assertEquals(800, state.ignoredDevices.toSet().size)
        assertEquals(800, state.projectPackages.size)
        assertTrue(state.savedDevices.isEmpty())
    }
}
