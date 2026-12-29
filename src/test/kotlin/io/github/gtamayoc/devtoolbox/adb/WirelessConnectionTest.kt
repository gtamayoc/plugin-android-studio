package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.util.Disposer
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import java.util.concurrent.ForkJoinPool

class WirelessConnectionTest : AdbPlatformTestCase() {

    private val manager get() = WirelessAdbManager.instance

    override fun setUp() {
        super.setUp()
        respond = { args ->
            ProcessOutput(
                0, when (args.first()) {
                    "connect" -> "connected to ${args.last()}"
                    "pair" -> "Successfully paired to ${args[1]} [guid=adb-ABC]"
                    else -> ""
                }
            )
        }
    }

    // ----------------- Conectar -----------------

    fun testConnectWithoutRememberingDoesNotSaveDevice() {
        await(manager.connect("192.168.1.50", 5555, "Phone", project, remember = false))

        assertEquals(listOf("connect", "192.168.1.50:5555"), commands().single().args)
        assertTrue(state.savedDevices.isEmpty())
    }

    fun testConnectSavesDeviceByDefault() {
        await(manager.connect("192.168.1.50", 5555, "Phone", project))

        assertEquals("Phone", state.savedDevices.single().name)
    }

    fun testFailedConnectionWithCodeZeroIsReported() {
        respond = { ProcessOutput(0, "failed to connect to '192.168.1.50:5555': Connection refused") }

        await(manager.connect("192.168.1.50", project = project))

        assertEquals(NotificationType.ERROR, notifications.last().type)
        assertTrue(notices().last(), "Connection refused" in notices().last())
    }

    fun testDisconnectReportsTheResult() {
        assertTrue(await(manager.disconnect(WIFI_SERIAL, project)).isSuccess)
        assertTrue(notices().last(), "Disconnected from $WIFI_SERIAL" in notices().last())

        respond = { ProcessOutput(1, "", "error: no such device") }
        assertFalse(await(manager.disconnect(WIFI_SERIAL, project)).isSuccess)
        assertEquals(NotificationType.WARNING, notifications.last().type)
    }

    // ----------------- Emparejar -----------------

    fun testPairingSavesNothingAndExplainsTheNextStep() {
        state.saveDevice("192.168.1.50", 37123, "Phone")

        assertTrue(await(manager.pair("192.168.1.50", 37123, "482913", project)).isSuccess)
        assertTrue(notices().last(), "Wireless debugging" in notices().last())

        respond = { ProcessOutput(1, "", "Failed: Wrong password or connection was dropped.") }
        assertFalse(await(manager.pair("192.168.1.60", 40000, "482913", project)).isSuccess)
        assertEquals(NotificationType.ERROR, notifications.last().type)

        assertEquals("Phone (192.168.1.50:37123)", state.savedDevices.single().displayName)
        assertFalse(notices().toString(), notices().any { "482913" in it })
    }

    // ----------------- De USB a Wi-Fi -----------------

    fun testUsbDeviceIsSwitchedToWifiWithoutBlockingTheCommonPool() {
        respond = { args ->
            when {
                "addr" in args -> ProcessOutput(0, "    inet 192.168.1.50/24 brd 192.168.1.255 scope global wlan0")
                "tcpip" in args -> ProcessOutput(0, "restarting in TCP mode port: 5555")
                "connect" in args -> ProcessOutput(0, "connected to ${args.last()}")
                else -> ProcessOutput(0)
            }
        }
        val commonPoolThreads = ForkJoinPool.commonPool().stealCount

        assertTrue(await(manager.autoConnectUsbDevice(SERIAL, "Pixel", project)))

        assertEquals(listOf("-s", SERIAL, "tcpip", "5555"), commands()[1].args)
        assertEquals(listOf("connect", WIFI_SERIAL), commands()[2].args)
        assertEquals("Pixel ($WIFI_SERIAL)", state.savedDevices.single().displayName)
        assertEquals(commonPoolThreads, ForkJoinPool.commonPool().stealCount)
    }

    fun testWifiDeviceIsNotSwitched() {
        for (serial in listOf(WIFI_SERIAL, "adb-ABC (2)._adb-tls-connect._tcp")) {
            assertFalse(await(manager.autoConnectUsbDevice(serial, "Pixel", project)))
            assertEquals(NotificationType.WARNING, notifications.last().type)
        }
        assertTrue(commands().isEmpty())
    }

    fun testSwitchStopsWithoutIpOrTcpMode() {
        respond = { ProcessOutput(0) }
        assertFalse(await(manager.autoConnectUsbDevice(SERIAL, "Pixel", project)))
        assertFalse(commands().any { "tcpip" in it.args })

        respond = { args -> if ("tcpip" in args) ProcessOutput(1, "", "error: closed") else ProcessOutput(0, "192.168.1.50") }
        assertFalse(await(manager.autoConnectUsbDevice(SERIAL, "Pixel", project)))
        assertFalse(commands().any { "connect" in it.args })
        assertTrue(notices().last(), "error: closed" in notices().last())
        assertTrue(state.savedDevices.isEmpty())
    }

    // ----------------- Reconectar -----------------

    fun testReconnectingCountsTheDevicesThatAnswer() {
        assertEquals(0, (await(manager.reconnectAllSavedDevices(project))))
        assertTrue(commands().isEmpty())

        state.saveDevice("192.168.1.50", 5555, "Phone", autoReconnect = true)
        state.saveDevice("192.168.1.60", 5555, "Tablet")
        respond = { args ->
            if (args.last() == WIFI_SERIAL) ProcessOutput(0, "already connected to $WIFI_SERIAL") else ProcessOutput(0, "failed to connect")
        }

        assertEquals(1, await(manager.reconnectAllSavedDevices(project)))
        assertTrue(notices().last(), "Reconnected 1 / 2 devices." in notices().last())

        assertEquals(1, await(manager.reconnectAutoReconnectDevices(project)))
        assertTrue(notices().last(), "Phone ($WIFI_SERIAL)" in notices().last())
        assertEquals(3, commands().size)
    }

    fun testUsbToWifiButtonUsesTheSelectedDevice() {
        val panel = AdbToolsPanel(project)
        Disposer.register(testRootDisposable, panel)
        answerDialogs { 0 }
        clickButton(panel, "USB \u2192 Wi-Fi")
        assertEquals("Please select an online device in the table.", dialogs.single())

        respond = { args -> if (args.first() == "devices") devicesOutput(WIFI_SERIAL) else ProcessOutput(0) }
        await(DeviceManagerService.instance.refreshDevices())
        clickButton(panel, "USB \u2192 Wi-Fi")
        assertTrue(notices().last(), "already connected over Wi-Fi" in notices().last())
    }
}
