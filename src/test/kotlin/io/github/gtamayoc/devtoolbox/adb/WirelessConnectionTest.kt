package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState

class WirelessConnectionTest : AdbPlatformTestCase() {

    private val state = AdbSettingsState()

    override fun setUp() {
        super.setUp()
        AdbSettingsState.testInstance = state
        respond = { args -> ProcessOutput(0, if (args.first() == "connect") "connected to ${args.last()}" else "") }
    }

    override fun tearDown() {
        AdbSettingsState.testInstance = null
        super.tearDown()
    }

    fun testConnectWithoutRememberingDoesNotSaveDevice() {
        await(WirelessAdbManager.instance.connect("192.168.1.50", 5555, "Phone", project, remember = false))

        assertEquals(listOf("connect", "192.168.1.50:5555"), commands().single().args)
        assertTrue(state.savedDevices.isEmpty())
        assertTrue(state.recentWirelessDevices.isEmpty())
    }

    fun testConnectSavesDeviceByDefault() {
        await(WirelessAdbManager.instance.connect("192.168.1.50", 5555, "Phone", project))

        assertEquals("Phone", state.savedDevices.single().name)
    }
}
