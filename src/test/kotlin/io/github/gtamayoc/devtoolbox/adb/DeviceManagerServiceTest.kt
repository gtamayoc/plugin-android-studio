package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.model.ConnectionType
import io.github.gtamayoc.devtoolbox.adb.model.DeviceState
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceManagerServiceTest {

    private val service = DeviceManagerService()

    @Test
    fun testParseDevicesOutputEmpty() {
        val output = """
            List of devices attached
            
        """.trimIndent()

        val devices = service.parseDevicesOutput(output)
        assertTrue(devices.isEmpty())
    }

    @Test
    fun testParseDevicesOutputStandard() {
        val output = """
            List of devices attached
            emulator-5554          device product:sdk_gphone64_arm64 model:sdk_gphone64_arm64 device:emulator64_arm64 transport_id:1
            192.168.1.150:5555     device product:raven model:Pixel_6_Pro device:raven transport_id:2
            RF8M10ABCDE            unauthorized usb:1-1 transport_id:3
            192.168.1.200:39213    offline transport_id:4
        """.trimIndent()

        val devices = service.parseDevicesOutput(output)
        assertEquals(4, devices.size)

        // Device 1
        assertEquals("emulator-5554", devices[0].serial)
        assertEquals(DeviceState.ONLINE, devices[0].state)
        assertEquals("sdk_gphone64_arm64", devices[0].model)
        assertEquals("sdk_gphone64_arm64", devices[0].product)
        assertEquals(ConnectionType.USB, devices[0].connectionType)

        // Device 2 (Wi-Fi)
        assertEquals("192.168.1.150:5555", devices[1].serial)
        assertEquals(DeviceState.ONLINE, devices[1].state)
        assertEquals("Pixel_6_Pro", devices[1].model)
        assertEquals("raven", devices[1].product)
        assertEquals(ConnectionType.WIFI, devices[1].connectionType)

        // Device 3 (Unauthorized)
        assertEquals("RF8M10ABCDE", devices[2].serial)
        assertEquals(DeviceState.UNAUTHORIZED, devices[2].state)
        assertEquals(ConnectionType.USB, devices[2].connectionType)

        // Device 4 (Offline Wi-Fi)
        assertEquals("192.168.1.200:39213", devices[3].serial)
        assertEquals(DeviceState.OFFLINE, devices[3].state)
        assertEquals(ConnectionType.WIFI, devices[3].connectionType)
    }

    @Test
    fun testParseDevicesOutputWithDaemonStartupLogs() {
        val output = """
            * daemon not running; starting now at tcp:5037
            * daemon started successfully
            List of devices attached
            R5CR30XYZ              device product:dm3q model:SM_S918B device:dm3q transport_id:5
        """.trimIndent()

        val devices = service.parseDevicesOutput(output)
        assertEquals(1, devices.size)
        assertEquals("R5CR30XYZ", devices[0].serial)
        assertEquals(DeviceState.ONLINE, devices[0].state)
        assertEquals("SM_S918B", devices[0].model)
    }

    @Test
    fun testParseWirelessDebuggingNames() {
        val devices = service.parseDevicesOutput(
            """
            List of devices attached
            adb-R58M123-vWgJpq._adb-tls-connect._tcp device product:dm3q model:SM_S918B device:dm3q transport_id:7
            adb-ABC (2)._adb-tls-connect._tcp offline transport_id:8
            """.trimIndent()
        )

        assertEquals(
            listOf("adb-R58M123-vWgJpq._adb-tls-connect._tcp", "adb-ABC (2)._adb-tls-connect._tcp"), devices.map { it.serial }
        )
        assertEquals(listOf(DeviceState.ONLINE, DeviceState.OFFLINE), devices.map { it.state })
        assertTrue(devices.all { it.isWifi })
        assertEquals("SM_S918B", devices[0].model)
    }

    @Test
    fun testParseNoPermissions() {
        val device = service.parseDevicesOutput(
            "????????????           no permissions (user in plugdev group; are your udev rules wrong?); " +
                    "see [http://developer.android.com/tools/device.html] usb:1-1 transport_id:3"
        ).single()

        assertEquals(DeviceState.NO_PERMISSIONS, device.state)
    }

    @Test
    fun testParseUnknownState() {
        val device = service.parseDevicesOutput("R58M123 somethingnew transport_id:4").single()

        assertEquals("R58M123", device.serial)
        assertEquals(DeviceState.UNKNOWN, device.state)
    }

    @Test
    fun testFilterIgnoredDevices() {
        val output = """
            List of devices attached
            emulator-5554          device product:sdk_gphone64_arm64 model:sdk_gphone64_arm64 device:emulator64_arm64 transport_id:1
            192.168.1.150:5555     device product:raven model:Pixel_6_Pro device:raven transport_id:2
            RF8M10ABCDE            device usb:1-1 transport_id:3
        """.trimIndent()

        val parsed = service.parseDevicesOutput(output)
        assertEquals(3, parsed.size)

        val testState = io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState()
        testState.ignoreDevice("emulator-5554")
        testState.ignoreDevice("RF8M10ABCDE")
        io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState.testInstance = testState

        val visible = service.filterVisibleDevices(parsed)
        assertEquals(1, visible.size)
        assertEquals("192.168.1.150:5555", visible[0].serial)

        testState.clearIgnoredDevices()
        assertEquals(parsed, service.filterVisibleDevices(parsed))

        io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState.testInstance = null
    }
}
