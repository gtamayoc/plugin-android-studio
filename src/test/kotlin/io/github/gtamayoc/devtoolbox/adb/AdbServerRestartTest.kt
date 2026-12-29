package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.replaceService
import io.github.gtamayoc.devtoolbox.adb.actions.RestartAdbServerAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
import io.github.gtamayoc.devtoolbox.adb.service.PortState
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput

class AdbServerRestartTest : AdbPlatformTestCase() {

    private val server get() = AdbServerManager.instance

    /** Con el servidor parado, `kill-server` falla: aun así se debe arrancar. */
    fun testDevicesAreRecoveredAfterRestarting() {
        state.saveDevice("192.168.1.50", autoReconnect = true)
        state.saveDevice("192.168.1.60")
        respond = { args ->
            when (args.first()) {
                "kill-server" -> ProcessOutput(1, "", "cannot connect to daemon")
                "connect" -> ProcessOutput(0, "connected to ${args.last()}")
                else -> devicesOutput(SERIAL)
            }
        }

        assertTrue(await(server.restartServer(project)))

        waitUntil("No se reconectó el dispositivo") { notices().any { it.startsWith("Auto-Reconnect") } }
        assertEquals(listOf(listOf("kill-server"), listOf("start-server"), listOf("connect", WIFI_SERIAL)), commands().map { it.args })
        assertTrue(deviceQueries() > 0)
        assertTrue(notices().any { "restarted successfully" in it })
    }

    /** Android Studio vuelve a reiniciar el servidor por su cuenta y cierra lo que se haya conectado antes. */
    fun testDeviceIsReconnectedAfterTheIdeRestartsTheServerAgain() {
        useWirelessManager(ideRestartMs = 600)
        state.saveDevice("192.168.1.50", autoReconnect = true)
        var ideRestart = Long.MAX_VALUE
        var connection = 0L
        respond = { args ->
            if (args.first() == "start-server") ideRestart = System.nanoTime() + 300_000_000
            if (args.first() == "connect") connection = System.nanoTime()
            ProcessOutput(0, "connected to ${args.last()}")
        }

        assertTrue(await(server.restartServer(project)))

        waitUntil("No se reconectó el dispositivo") { notices().any { it.startsWith("Auto-Reconnect") } }
        assertTrue("La conexión se perdió con el segundo reinicio", connection > ideRestart)
    }

    /** Reiniciar el servidor lo pide el usuario, así que también se busca el puerto. */
    fun testChangedPortIsFoundAfterRestarting() {
        state.saveDevice("192.168.1.50", 36095, autoReconnect = true)
        portState = { if (it == 40393) PortState.OPEN else PortState.CLOSED }
        debuggingPort = 40393
        respond = { args -> ProcessOutput(0, "connected to ${args.last()}") }

        await(server.restartServer(project))

        waitUntil("No se encontró el puerto") { state.savedDevices.single().port == 40393 }
    }

    fun testFailureIsReportedAndNothingIsReconnected() {
        state.saveDevice("192.168.1.50", autoReconnect = true)
        respond = { ProcessOutput(1, "* daemon not running; starting now", "cannot bind to 127.0.0.1:5037") }

        assertFalse(await(server.restartServer(project)))

        assertEquals(NotificationType.ERROR, notifications.last().type)
        assertTrue(notices().last(), "cannot bind to 127.0.0.1:5037" in notices().last())
        assertEquals(2, commands().size)
    }

    fun testMissingAdbIsExplained() {
        val executor = AdbCommandExecutor({ null }, { _, _ -> error("adb should not run") })
        ApplicationManager.getApplication().replaceService(AdbCommandExecutor::class.java, executor, testRootDisposable)

        assertFalse(await(server.restartServer(project)))

        assertTrue(notices().last(), "Please configure the ADB path" in notices().last())
    }

    fun testMenuAction() {
        perform(RestartAdbServerAction())
        waitUntil("No se reinició el servidor") { commands().map { it.args } == listOf(listOf("kill-server"), listOf("start-server")) }
    }
}
