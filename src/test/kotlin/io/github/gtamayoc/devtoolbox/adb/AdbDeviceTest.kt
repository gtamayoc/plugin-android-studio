package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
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
        assertEquals(ConnectionType.WIFI, ConnectionType.fromSerial("adb-R58M123-vWgJpq._adb-tls-connect._tcp"))
        assertEquals(ConnectionType.USB, ConnectionType.fromSerial("emulator-5554"))
        assertEquals(ConnectionType.USB, ConnectionType.fromSerial("R58N1234ABC"))
    }

    @Test
    fun testOnlyAuthorizedDevicesAreOnline() {
        assertTrue(AdbDevice("emulator-5554", DeviceState.ONLINE).isOnline)
        for (state in DeviceState.values().filter { it != DeviceState.ONLINE }) assertFalse(AdbDevice("emulator-5554", state).isOnline)

        assertFalse(AdbDevice("emulator-5554").isWifi)
        assertTrue(AdbDevice("192.168.1.100:5555").isWifi)
    }

    @Test
    fun testErrorTextIsRecognized() {
        val errors = listOf(
            "Starting: Intent { cmp=com.example/.Main }\nError type 3\nError: Activity class {com.example/.Main} does not exist.",
            "java.lang.SecurityException: Permission Denial: starting Intent",
            "Exception occurred while executing 'grant':",
            "No shell command implementation.",
            "Unknown command: set-wifi-enabled",
            "/system/bin/sh: cmd: not found",
            "/system/bin/sh: cmd: inaccessible or not found"
        )
        for (text in errors) assertTrue(text, output(text).hasErrorText)

        val messages = listOf(
            "Success",
            "Starting: Intent { cmp=com.example/.ErrorActivity }\nStatus: ok",
            "Warning: Activity not started, its current task has been brought to the front"
        )
        for (text in messages) assertFalse(text, output(text).hasErrorText)
    }

    private fun output(text: String) =
        AdbCommandResult(command = emptyList(), exitCode = 0, stdout = text, stderr = "", durationMs = 0)
}
