package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.util.Disposer
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.PortState
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import java.util.concurrent.CopyOnWriteArrayList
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

        assertEquals(1, await(manager.reconnectAutoReconnectDevices(project, searchPort = false)))
        assertTrue(notices().last(), "Phone ($WIFI_SERIAL)" in notices().last())
        assertEquals(3, commands().size)
    }

    // ----------------- Cuando no conecta -----------------

    /** Comprueba el aviso de [WirelessAdbManager.connect] y el de reconectar todos. */
    private fun assertExplained(vararg expected: String) {
        await(manager.connect("192.168.1.50", 5555, "Phone", project))
        assertEquals(NotificationType.ERROR, notifications.last().type)
        for (text in expected) assertTrue(notices().last(), text in notices().last())

        assertEquals(0, await(manager.reconnectAllSavedDevices(project)))
        assertEquals(NotificationType.WARNING, notifications.last().type)
        for (text in listOf(*expected, "Reconnected 0 / 1 devices.")) assertTrue(notices().last(), text in notices().last())
    }

    /** `adb connect` tardaría 21 s en rendirse en Windows: no se llega a ejecutar. */
    fun testDeviceOutsideTheNetworkIsExplained() {
        portState = { PortState.UNREACHABLE }
        assertExplained("192.168.1.50 does not answer", "same network")
        assertTrue(commands().isEmpty())
    }

    fun testDeviceWithoutDebuggingIsExplained() {
        portState = { PortState.CLOSED }
        assertExplained("192.168.1.50 is on the network", "Wireless debugging")
        assertFalse(commands().any { it.args.first() == "connect" })
        assertEquals(5555, state.savedDevices.single().port)
    }

    fun testRejectedConnectionIsExplained() {
        respond = { ProcessOutput(0, "failed to connect to $WIFI_SERIAL") }
        assertExplained("failed to connect to $WIFI_SERIAL", "Pair")
    }

    /** Con un límite menor que lo que tarda `adb` en rendirse, no se sabría el motivo. */
    fun testAdbHasTimeToGiveTheReason() {
        await(manager.connect("192.168.1.50", project = project))
        assertTrue(commands().single().timeoutSeconds > 21)
    }

    // ----------------- Cambio de puerto -----------------

    fun testChangedPortIsFoundAndSaved() {
        state.saveDevice("192.168.1.50", 36095, "Phone", autoReconnect = true)
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }
        debuggingPort = 40393

        assertTrue(await(manager.connect("192.168.1.50", 36095, "Phone", project)).isSuccess)

        assertEquals(listOf("connect", "192.168.1.50:40393"), commands().last().args)
        assertTrue(notices().last(), "changed from 36095 to 40393" in notices().last())
        val saved = state.savedDevices.single()
        assertEquals("Phone (192.168.1.50:40393)", saved.displayName)
        assertTrue(saved.autoReconnect)
    }

    fun testChangedPortIsFoundWhenReconnectingAll() {
        state.saveDevice("192.168.1.50", 36095, "Phone")
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }
        debuggingPort = 40393

        assertEquals(1, await(manager.reconnectAllSavedDevices(project)))

        assertEquals(40393, state.savedDevices.single().port)
        assertTrue(notices().last(), "changed from 36095 to 40393" in notices().last())
    }

    /** Las versiones anteriores guardaban otra entrada cada vez que cambiaba el puerto. */
    fun testOldEntriesOfADeviceAreMergedWithoutLosingItsData() {
        state.saveDevice("192.168.1.50", 36095, "Phone", autoReconnect = true)
        state.saveDevice("192.168.1.50", 41111)
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }
        debuggingPort = 40393

        assertEquals(2, await(manager.reconnectAllSavedDevices(project)))

        val saved = state.savedDevices.single()
        assertEquals("Phone (192.168.1.50:40393)", saved.displayName)
        assertTrue(saved.autoReconnect)
    }

    /** El puerto que anuncia el dispositivo evita la búsqueda, salvo que el anuncio sea antiguo. */
    fun testAnnouncedPortIsUsedIfItIsOpen() {
        fun announce(port: Int): (List<String>) -> ProcessOutput = { args ->
            val services = "List of discovered mdns services\n" +
                    "adb-OTHER-abc\t_adb-tls-connect._tcp\t192.168.1.51:41111\n" +
                    "adb-ABC-xyz\t_adb-tls-pairing._tcp\t192.168.1.50:42222\n" +
                    "adb-ABC-xyz\t_adb-tls-connect._tcp\t192.168.1.50:$port"
            ProcessOutput(0, if (args.first() == "mdns") services else "connected to ${args.last()}")
        }
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }

        respond = announce(40393)
        await(manager.connect("192.168.1.50", 36095, project = project, remember = false))
        assertEquals(listOf("connect", "192.168.1.50:40393"), commands().last().args)

        respond = announce(43333)
        assertFalse(await(manager.connect("192.168.1.50", 36095, project = project, remember = false)).isSuccess)
        assertTrue(state.savedDevices.isEmpty())
    }

    /** `adb` puede mostrar un anuncio antiguo antes que el actual. Al abrir un proyecto no hay búsqueda que lo compense. */
    fun testCurrentPortIsFoundBehindAnOldAnnouncement() {
        state.saveDevice("192.168.1.50", 36095, "Phone", autoReconnect = true)
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }
        val services = listOf(36095, 43333, 40393).joinToString("\n") { "adb-ABC-xyz\t_adb-tls-connect._tcp\t192.168.1.50:$it" }
        respond = { args -> ProcessOutput(0, if (args.first() == "mdns") services else "connected to ${args.last()}") }

        assertEquals(1, await(manager.reconnectAutoReconnectDevices(project, searchPort = false)))

        assertEquals(listOf("connect", "192.168.1.50:40393"), commands().last().args)
        assertEquals(40393, state.savedDevices.single().port)
    }

    fun testOnlyAFewAnnouncedPortsAreTried() {
        state.saveDevice("192.168.1.50", 36095, "Phone", autoReconnect = true)
        val tried = CopyOnWriteArrayList<Int>()
        portState = { tried += it; PortState.CLOSED }
        respond = { ProcessOutput(0, (40001..40100).joinToString("\n") { "adb-ABC-xyz\t_adb-tls-connect._tcp\t192.168.1.50:$it" }) }

        assertEquals(0, await(manager.reconnectAutoReconnectDevices(project, searchPort = false)))

        assertEquals(listOf(36095, 40001, 40002, 40003, 40004, 40005), tried.toList())
    }

    /** Al abrir un proyecto no se recorren los puertos de la dirección guardada: hoy puede ser de otro equipo. */
    fun testOpeningAProjectDoesNotSearchForThePort() {
        state.saveDevice("192.168.1.50", 36095, "Phone", autoReconnect = true)
        portState = { PortState.CLOSED }
        debuggingPort = 40393

        assertEquals(0, await(manager.reconnectAutoReconnectDevices(project, searchPort = false)))

        assertFalse(commands().any { it.args.first() == "connect" })
        assertEquals(NotificationType.WARNING, notifications.last().type)
        assertTrue(notices().last(), "Saved Connections" in notices().last())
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
