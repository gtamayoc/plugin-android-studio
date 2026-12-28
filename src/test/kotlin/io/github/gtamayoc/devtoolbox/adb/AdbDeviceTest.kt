package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.model.ConnectionType
import io.github.gtamayoc.devtoolbox.adb.model.DeviceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbDeviceTest {

    @Test
    fun testDeviceStateParsing() {
        assertEquals(DeviceState.ONLINE, DeviceState.fromString("device"))
        assertEquals(DeviceState.OFFLINE, DeviceState.fromString("offline"))
        assertEquals(DeviceState.UNAUTHORIZED, DeviceState.fromString("unauthorized"))
        assertEquals(DeviceState.NO_PERMISSIONS, DeviceState.fromString("no permissions"))
        assertEquals(DeviceState.UNKNOWN, DeviceState.fromString("something_else"))
    }

    @Test
    fun testConnectionTypeDetection() {
        assertEquals(ConnectionType.WIFI, ConnectionType.fromSerial("192.168.1.55:5555"))
        assertEquals(ConnectionType.WIFI, ConnectionType.fromSerial("10.0.0.12:43210"))
        assertEquals(ConnectionType.USB, ConnectionType.fromSerial("emulator-5554"))
        assertEquals(ConnectionType.USB, ConnectionType.fromSerial("R58N1234ABC"))
    }

    @Test
    fun testAdbDeviceDisplayProperties() {
        val usbDevice = AdbDevice(
            serial = "emulator-5554",
            state = DeviceState.ONLINE,
            model = "Pixel_7",
            transportId = "1"
        )
        assertTrue(usbDevice.isOnline)
        assertFalse(usbDevice.isWifi)
        assertEquals("Pixel_7 [emulator-5554] (USB - device)", usbDevice.displayName)

        val wifiDevice = AdbDevice(
            serial = "192.168.1.100:5555",
            state = DeviceState.UNAUTHORIZED,
            model = "Galaxy_S21",
            transportId = "2"
        )
        assertFalse(wifiDevice.isOnline)
        assertTrue(wifiDevice.isWifi)
        assertEquals("Galaxy_S21 [192.168.1.100:5555] (Wi-Fi - unauthorized)", wifiDevice.displayName)
    }
}
