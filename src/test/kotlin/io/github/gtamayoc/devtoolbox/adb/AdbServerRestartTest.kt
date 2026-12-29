package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.replaceService
import io.github.gtamayoc.devtoolbox.adb.actions.RestartAdbServerAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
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
